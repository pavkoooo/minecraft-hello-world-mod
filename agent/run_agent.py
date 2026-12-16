#!/usr/bin/env python3
"""
Standalone jevBot LLM Agent Loop.
Reads live world_state.json -> sends prompt + state to pluggable LLM provider -> sends action JSON to Minecraft.
"""
import argparse
import json
import pathlib
import re
import time
import urllib.request

from providers import call_provider

ROOT = pathlib.Path(__file__).resolve().parent.parent
PROMPT_FILE = ROOT / "agent" / "prompt.md"
STATE_FILE = ROOT / "run" / "world_state.json"
TRACE_FILE = ROOT / "run" / "llm_trace.json"
ACTION_URL = "http://127.0.0.1:8766/action"


def append_trace(entry: dict) -> None:
    traces = []
    if TRACE_FILE.exists():
        try:
            traces = json.loads(TRACE_FILE.read_text(encoding="utf-8"))
        except Exception:
            traces = []
    traces.append(entry)
    traces = traces[-30:]  # Keep latest 30 LLM turns
    TRACE_FILE.write_text(json.dumps(traces, indent=2), encoding="utf-8")


def extract_json(text: str) -> dict:
    # Strip optional markdown code fences and grab the first JSON object
    cleaned = re.sub(r"```(?:json)?", "", text).replace("```", "").strip()
    start = cleaned.find("{")
    end = cleaned.rfind("}")
    if start == -1 or end == -1:
        raise ValueError(f"No JSON object found in model output:\n{text}")
    return json.loads(cleaned[start:end + 1])


def post_action(action: dict) -> dict:
    req = urllib.request.Request(
        ACTION_URL,
        data=json.dumps(action).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=3) as resp:
        return json.loads(resp.read().decode("utf-8"))


def step(provider: str, goal: str, custom_cmd: str | None, dry_run: bool, history: list[dict]) -> None:
    system_prompt = PROMPT_FILE.read_text(encoding="utf-8")
    state_text = STATE_FILE.read_text(encoding="utf-8")
    state_obj = json.loads(state_text)

    history_block = json.dumps(history[-5:], indent=2) if history else "[]"
    full_prompt = (
        f"{system_prompt}\n\n"
        f"## Current Goal\n{goal}\n\n"
        f"## Recent Action History (last 5 steps — if pos/target didn't change, DO NOT repeat the same action!)\n{history_block}\n\n"
        f"## Current World State (world_state.json)\n{state_text}\n\n"
        f"Respond with ONLY the next action JSON object."
    )

    raw_output = call_provider(provider, full_prompt, custom_cmd=custom_cmd)
    action = extract_json(raw_output)
    print(f"[{provider}] -> {json.dumps(action)}")

    outcome = "dry_run"
    if not dry_run:
        res = post_action(action)
        print(f"[minecraft] <- {json.dumps(res)}")
        ticks = int(action.get("ticks", 12))
        time.sleep(max(0.6, ticks / 20.0 + 0.3))
        new_state = json.loads(STATE_FILE.read_text(encoding="utf-8"))
        tick_delta = new_state.get("tick", 0) - state_obj.get("tick", 0)
        outcome = (
            f"tick+{tick_delta}, pos:{state_obj.get('pos')}->{new_state.get('pos')}, "
            f"hp:{state_obj.get('health')}->{new_state.get('health')}, "
            f"target:{state_obj.get('crosshair',{}).get('targetId')}->{new_state.get('crosshair',{}).get('targetId')}"
        )
        if tick_delta == 0:
            outcome += " [WARNING: GAME TICK FROZEN/PAUSED]"
        print(f"[outcome] {outcome}")

    history.append({"action": action, "outcome": outcome})
    append_trace({
        "step": len(history),
        "timestamp": time.strftime("%H:%M:%S"),
        "provider": provider,
        "goal": goal,
        "promptSent": full_prompt,
        "rawResponse": raw_output,
        "parsedAction": action,
        "outcome": outcome,
    })


def main():
    parser = argparse.ArgumentParser(description="Standalone jevBot LLM Agent")
    parser.add_argument("--provider", default="agy", choices=["agy", "gemini", "claude", "codex", "cmd", "mock"])
    parser.add_argument("--cmd", default=None, help="Custom CLI command when --provider cmd")
    parser.add_argument("--goal", default="Explore safely, gather wood/food, and avoid danger.")
    parser.add_argument("--steps", type=int, default=1, help="Number of loop steps (0 = infinite)")
    parser.add_argument("--interval", type=float, default=1.0, help="Seconds between steps")
    parser.add_argument("--dry-run", action="store_true", help="Print action without sending to Minecraft")
    args = parser.parse_args()

    i = 0
    history: list[dict] = []
    while args.steps == 0 or i < args.steps:
        i += 1
        try:
            step(args.provider, args.goal, args.cmd, args.dry_run, history)
        except Exception as e:
            print(f"[error] step {i}: {e}")
        if args.steps == 0 or i < args.steps:
            time.sleep(args.interval)


if __name__ == "__main__":
    main()
