"""
Pluggable LLM CLI providers for jevBot.
Add or swap any CLI provider (gemini, claude, codex, custom shell cmd, or mock) in one place.
"""
import json
import shlex
import subprocess


def call_provider(provider: str, full_prompt: str, custom_cmd: str | None = None) -> str:
    p = provider.lower()

    if p == "mock":
        # Zero-latency offline test action (turns slightly right and steps forward)
        return json.dumps({
            "keys": ["W"],
            "dyaw": 15,
            "dpitch": 0,
            "attack": False,
            "use": False,
            "ticks": 10,
            "reason": "mock test step"
        })

    if p == "agy":
        cmd = ["agy", "-p", full_prompt, "--effort", "low", "--disable-slash-commands"]
    elif p == "gemini":
        cmd = ["gemini", "-p", full_prompt]
    elif p == "claude":
        cmd = ["claude", "-p", full_prompt]
    elif p == "codex":
        cmd = ["codex", "exec", "--skip-git-repo-check", full_prompt]
    elif p == "cmd" and custom_cmd:
        cmd = shlex.split(custom_cmd) + [full_prompt]
    else:
        raise ValueError(f"Unknown provider '{provider}'. Use: agy, gemini, claude, codex, cmd, or mock.")

    proc = subprocess.run(cmd, stdin=subprocess.DEVNULL, capture_output=True, text=True, timeout=90)
    if proc.returncode != 0:
        raise RuntimeError(f"Provider '{provider}' failed ({proc.returncode}): {proc.stderr.strip()}")
    return proc.stdout.strip()
