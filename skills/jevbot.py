#!/usr/bin/env python3
"""
jevBot Skill CLI — Observe live Minecraft world_state.json and execute simple actions via BotController.
Zero external dependencies (Python stdlib only).
"""
import argparse
import json
import pathlib
import sys
import urllib.request
import urllib.error

STATE_FILE = pathlib.Path("/Users/jilizhe/ai/jevBot/hello-world-mod/run/world_state.json")
ACTION_URL = "http://127.0.0.1:8766/action"


def observe() -> dict:
    if not STATE_FILE.exists():
        print(json.dumps({"error": f"State file not found: {STATE_FILE}"}))
        sys.exit(1)
    data = json.loads(STATE_FILE.read_text(encoding="utf-8"))
    print(json.dumps(data, indent=2))
    return data


def send_action(payload: dict) -> dict:
    body = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        ACTION_URL,
        data=body,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=3) as resp:
            out = json.loads(resp.read().decode("utf-8"))
            print(json.dumps(out))
            return out
    except urllib.error.URLError as e:
        print(json.dumps({"error": f"BotController unreachable at {ACTION_URL}: {e}"}))
        sys.exit(1)


def main():
    parser = argparse.ArgumentParser(description="jevBot Minecraft AI Skill CLI")
    sub = parser.add_subparsers(dest="cmd", required=True)

    sub.add_parser("observe", help="Print the latest live world_state.json")

    p_move = sub.add_parser("move", help="Move in a direction for N ticks")
    p_move.add_argument("dir", choices=["forward", "back", "left", "right", "jump"])
    p_move.add_argument("ticks", type=int, nargs="?", default=15)
    p_move.add_argument("--jump", action="store_true")
    p_move.add_argument("--sprint", action="store_true")

    p_look = sub.add_parser("look", help="Set or adjust camera yaw/pitch")
    p_look.add_argument("--yaw", type=float)
    p_look.add_argument("--pitch", type=float)
    p_look.add_argument("--dyaw", type=float)
    p_look.add_argument("--dpitch", type=float)

    p_atk = sub.add_parser("attack", help="Attack / mine for N ticks")
    p_atk.add_argument("ticks", type=int, nargs="?", default=5)

    p_use = sub.add_parser("use", help="Right-click / use item for N ticks")
    p_use.add_argument("ticks", type=int, nargs="?", default=5)

    p_slot = sub.add_parser("slot", help="Select hotbar slot 0-8")
    p_slot.add_argument("index", type=int)

    sub.add_parser("stop", help="Stop all movement and actions")

    args = parser.parse_args()

    if args.cmd == "observe":
        observe()
    elif args.cmd == "move":
        send_action({
            "action": "move",
            "dir": args.dir,
            "ticks": args.ticks,
            "jump": args.jump,
            "sprint": args.sprint,
        })
    elif args.cmd == "look":
        payload = {"action": "look"}
        for k in ("yaw", "pitch", "dyaw", "dpitch"):
            v = getattr(args, k)
            if v is not None:
                payload[k] = v
        send_action(payload)
    elif args.cmd == "attack":
        send_action({"action": "attack", "ticks": args.ticks})
    elif args.cmd == "use":
        send_action({"action": "use", "ticks": args.ticks})
    elif args.cmd == "slot":
        send_action({"action": "selectslot", "slot": args.index})
    elif args.cmd == "stop":
        send_action({"action": "stop"})


if __name__ == "__main__":
    main()
