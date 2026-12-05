#!/usr/bin/env python3
"""Install the pairing relay behind an existing HTTPS nginx server block and start the Mac publisher.

Phones pair by entering the server address and an 8-character code from `codexbar pair` on the server; no pairing
file leaves the Mac. Re-running the script updates the relay and keeps paired phones.
"""
import argparse
import json
import os
from pathlib import Path
import plistlib
import shutil
import subprocess
import sys
from urllib.parse import urlsplit

ROOT = Path.home() / "Library/Application Support/CodexBar Mobile"
LABEL = "com.codexbar.mobile.publish"
HERE = Path(__file__).resolve().parent


def legacy_token(pairing, origin):
    """Token from a pairing.json written by earlier installs, if it belongs to this server."""
    if not pairing.exists():
        return None
    try:
        old = json.loads(pairing.read_text())
    except ValueError:
        return None
    endpoint = old.get("endpoint", "")
    if not isinstance(endpoint, str) or not endpoint.startswith(origin + "/"):
        print("Ignoring", pairing, "because it points to another server", file=sys.stderr)
        return None
    token = old.get("token")
    return token if isinstance(token, str) else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("ssh_host")
    parser.add_argument("https_origin")
    parser.add_argument("vhost", help="nginx config file containing a single TLS server block")
    parser.add_argument("--cli", required=True, type=Path)
    parser.add_argument("--reclaude", action="store_true", help="Use the configured ReClaude quota adapter")
    parser.add_argument("--relay-port", type=int, default=47321, help="local port of the relay on the server")
    parser.add_argument("--pair", action="store_true", help="show a pairing code right after installing")
    parser.add_argument("--nginx-group", help=argparse.SUPPRESS)  # accepted for older commands; no longer used
    args = parser.parse_args()
    cli = args.cli.resolve(strict=True)
    origin = urlsplit(args.https_origin)
    if origin.scheme != "https" or not origin.hostname or origin.path not in ("", "/") or origin.query or origin.fragment or origin.username:
        parser.error("provide an HTTPS origin")
    base = args.https_origin.rstrip("/")
    os.umask(0o077)
    ROOT.mkdir(parents=True, exist_ok=True)
    pairing = ROOT / "pairing.json"
    token = legacy_token(pairing, base)
    ssh = ["ssh", "-T", "-oBatchMode=yes", "-oStrictHostKeyChecking=yes", "--", args.ssh_host]
    # Config, relay and installer travel over stdin; the legacy token never enters remote process arguments.
    config = {"vhost": args.vhost, "port": args.relay_port, "relay": (HERE / "relay.py").read_text(),
              "legacy_token": token}
    script = "CONFIG = " + repr(config) + "\n" + (HERE / "install_route.py").read_text()
    result = subprocess.run(ssh + ["sudo -n python3 -"], input=script.encode(), stdout=subprocess.PIPE, check=True)
    command = "codexbar pair"
    for line in result.stdout.decode(errors="replace").splitlines():
        if line.startswith("CODEXBAR_PAIR_COMMAND="):
            command = line.split("=", 1)[1].strip()
        else:
            print(line)
    if token:
        # The token now lives on the server as a revocable device, so the file is only a liability.
        pairing.unlink()
        print("Removed", pairing, "- that phone keeps working as device 'legacy'")

    publisher = ROOT / "publish.py"
    shutil.copyfile(HERE / "publish.py", publisher)
    python = shutil.which("python3")
    publish = [python, str(publisher), args.ssh_host, "--cli", str(cli)]
    if args.reclaude:
        publish.append("--reclaude")
    subprocess.run(publish, check=True)
    agent = Path.home() / "Library/LaunchAgents" / (LABEL + ".plist")
    agent.parent.mkdir(parents=True, exist_ok=True)
    # Finder and launchd do not inherit the selected terminal profile or executable search path.
    env = {k: os.environ[k] for k in ("PATH", "CLAUDE_CLI_PATH", "CLAUDE_CONFIG_DIR", "CODEX_HOME",
                                        "ANTIGRAVITY_CLI_PATH") if os.environ.get(k)}
    with agent.open("wb") as out:
        plistlib.dump({"Label": LABEL, "ProgramArguments": publish, "RunAtLoad": True,
                       "StartInterval": 120, "EnvironmentVariables": env, "StandardErrorPath": str(ROOT / "publisher.log")}, out)
    domain = "gui/" + str(os.getuid())
    subprocess.run(["launchctl", "bootout", domain + "/" + LABEL], stderr=subprocess.DEVNULL)
    subprocess.run(["launchctl", "bootstrap", domain, str(agent)], check=True)

    pair = ["ssh", "-t", args.ssh_host, command]
    print()
    print("Pair a phone:")
    print("  1. In CodexBar on the phone, enter", base)
    print("  2. Run", " ".join(pair), "and type the 8-character code on the phone")
    if args.pair:
        subprocess.run(pair)


if __name__ == "__main__":
    main()
