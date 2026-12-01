#!/usr/bin/env python3
"""Upload the Mac dashboard's configured, display-only quota windows over SSH."""
import argparse
import json
from pathlib import Path
import subprocess

def snapshot(source):
    """Project the versioned dashboard contract onto the mobile display fields."""
    if source.get("schemaVersion") != 1:
        raise ValueError("Unsupported dashboard schema")
    providers = []
    for p in source["providers"]:
        if not p.get("enabled", True):
            continue
        provider = {"id": p["id"], "name": p["name"], "enabled": True,
                    "updatedAt": p.get("updatedAt"), "windows": []}
        for w in p["windows"]:
            if w.get("idle"):
                continue
            remaining = w.get("remainingPercent")
            if remaining is None:
                continue
            reset = w.get("resetAt")
            provider["windows"].append({"kind": w["kind"], "label": w["label"], "remainingPercent": remaining,
                                        "resetAt": reset if reset and not reset.startswith("1970-") else None})
        if p.get("credits"):
            provider["credits"] = {k: p["credits"][k] for k in ("remaining", "unit")}
        if p.get("error"):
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
    args = parser.parse_args()
    result = subprocess.run([str(args.cli), "dashboard", "--no-cost", "--identity", "redacted", "--timeout", "45"],
                            stdout=subprocess.PIPE, check=True, timeout=65)
    data = json.dumps(snapshot(json.loads(result.stdout)), ensure_ascii=False, allow_nan=False)
    subprocess.run(["/usr/bin/ssh", "-T", "-oBatchMode=yes", "-oStrictHostKeyChecking=yes",
                    "-oConnectTimeout=8", "-oForwardAgent=no", "--", args.host, PUBLISH],
                   input=data.encode(), check=True, timeout=30)


if __name__ == "__main__":
    main()
