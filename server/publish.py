#!/usr/bin/env python3
"""Upload the Mac dashboard's configured, display-only quota windows over SSH."""
import argparse
import json
import os
from pathlib import Path
import subprocess


def active_claude_usage(provider):
    active = [account for account in (provider.get("accounts") or [])
              if account.get("active") is True and account.get("id", "").startswith("claude-swap:")
              and account.get("label") == "ReClaude"]
    if len(active) == 1 and not active[0].get("error") and active[0].get("updatedAt") and active[0].get("windows"):
        return active[0]
    return {"windows": [], "error": "Usage unavailable"}


def snapshot(source, *, reclaude=False):
    """Project the versioned dashboard contract onto the mobile display fields."""
    if source.get("schemaVersion") != 1:
        raise ValueError("Unsupported dashboard schema")
    providers = []
    for p in source["providers"]:
        if not p.get("enabled", True):
            continue
        usage = active_claude_usage(p) if reclaude and p["id"] == "claude" else p
        provider = {"id": p["id"], "name": p["name"], "enabled": True,
                    "updatedAt": usage.get("updatedAt"), "windows": []}
        for w in usage["windows"]:
            # Antigravity marks an unused model family idle even though its quotas are known.
            if w.get("idle") and p["id"] != "antigravity":
                continue
            remaining = w.get("remainingPercent")
            if remaining is None:
                continue
            reset = w.get("resetAt")
            provider["windows"].append({"kind": w["kind"], "label": w["label"], "remainingPercent": remaining,
                                        "resetAt": reset if reset and not reset.startswith("1970-") else None})
        if usage.get("credits"):
            provider["credits"] = {k: usage["credits"][k] for k in ("remaining", "unit")}
        if usage.get("error"):
            provider["error"] = "Usage unavailable"
        providers.append(provider)
    return {"schemaVersion": 1, "generatedAt": source["generatedAt"], "staleAfterSeconds": 900,
            "providers": providers}


# Only the final filename is served by HTTPS. mktemp and rename keep interrupted uploads invisible.
PUBLISH = """set -eu
cd /var/lib/codexbar-mobile
umask 027
exec 9>.publish.lock
flock -x -w 12 9
tmp=$(mktemp .upload.XXXXXXXX)
trap 'unlink "$tmp" 2>/dev/null || true' EXIT
cat > "$tmp"
if test -s snapshot.json; then
    python3 -c 'import json, sys; a, b = (json.load(open(f))["generatedAt"] for f in sys.argv[1:]); sys.exit(0 if a >= b else 1)' "$tmp" snapshot.json || exit 0
fi
chmod 640 "$tmp"
mv -f "$tmp" snapshot.json
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("host", help="Existing trusted SSH host, e.g. ubuntu@your-host")
    parser.add_argument("--cli", required=True, type=Path, help="Path to CodexBarCLI")
    parser.add_argument("--reclaude", action="store_true", help="Use the active ReClaude adapter account for Claude")
    args = parser.parse_args()
    # Prevent the publisher from starting the real Claude CLI if the GUI source changes.
    env = {**os.environ, "CLAUDE_CLI_PATH": "/usr/bin/false"} if args.reclaude else None
    result = subprocess.run([str(args.cli), "dashboard", "--no-cost", "--identity", "redacted", "--timeout", "45"],
                            env=env, stdout=subprocess.PIPE, check=True, timeout=65)
    data = json.dumps(snapshot(json.loads(result.stdout), reclaude=args.reclaude), ensure_ascii=False, allow_nan=False)
    subprocess.run(["/usr/bin/ssh", "-T", "-oBatchMode=yes", "-oStrictHostKeyChecking=yes",
                    "-oConnectTimeout=8", "-oForwardAgent=no", "--", args.host, PUBLISH],
                   input=data.encode(), check=True, timeout=30)


if __name__ == "__main__":
    main()
