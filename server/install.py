#!/usr/bin/env python3
"""Install the read-only relay route in an existing HTTPS nginx server block and start the Mac publisher."""
import argparse
import json
import os
from pathlib import Path
import plistlib
import secrets
import shutil
import subprocess
from urllib.parse import urlsplit

ROOT = Path.home() / "Library/Application Support/CodexBar Mobile"
LABEL = "com.codexbar.mobile.publish"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("ssh_host")
    parser.add_argument("https_origin")
    parser.add_argument("vhost", help="nginx config file containing a single TLS server block")
    parser.add_argument("--nginx-group", default="www-data")
    parser.add_argument("--cli", required=True, type=Path)
    parser.add_argument("--reclaude", action="store_true", help="Use the configured ReClaude quota adapter")
    args = parser.parse_args()
    cli = args.cli.resolve(strict=True)
    origin = urlsplit(args.https_origin)
    if origin.scheme != "https" or not origin.hostname or origin.path not in ("", "/") or origin.query or origin.fragment or origin.username:
        parser.error("provide an HTTPS origin")
    os.umask(0o077)
    ROOT.mkdir(parents=True, exist_ok=True)
    pairing = ROOT / "pairing.json"
    endpoint = args.https_origin.rstrip("/") + "/codexbar-mobile/v1/snapshot"
    config = json.loads(pairing.read_text()) if pairing.exists() else {"endpoint": endpoint, "token": secrets.token_urlsafe(32)}
    if config["endpoint"] != endpoint:
        parser.error("existing pairing points to another server")
    ssh = ["ssh", "-T", "-oBatchMode=yes", "-oStrictHostKeyChecking=yes", "--", args.ssh_host]
    remote = Path(__file__).with_name("install_route.py").read_text()
    # Transfer config and code over stdin; the token never enters the remote process arguments.
    route_config = {**config, "vhost": args.vhost, "group": args.nginx_group}
    script = "CONFIG = " + repr(route_config) + "\n" + remote
    subprocess.run(ssh + ["sudo -n python3 -"], input=script.encode(), check=True)
    if not pairing.exists():
        with pairing.open("x") as out:
            json.dump(config, out)
    publisher = ROOT / "publish.py"
    shutil.copyfile(Path(__file__).with_name("publish.py"), publisher)
    python = shutil.which("python3")
    command = [python, str(publisher), args.ssh_host, "--cli", str(cli)]
    if args.reclaude:
        command.append("--reclaude")
    subprocess.run(command, check=True)
    agent = Path.home() / "Library/LaunchAgents" / (LABEL + ".plist")
    agent.parent.mkdir(parents=True, exist_ok=True)
    # Finder and launchd do not inherit the selected terminal profile or executable search path.
    env = {k: os.environ[k] for k in ("PATH", "CLAUDE_CLI_PATH", "CLAUDE_CONFIG_DIR", "CODEX_HOME",
                                        "ANTIGRAVITY_CLI_PATH") if os.environ.get(k)}
    with agent.open("wb") as out:
        plistlib.dump({"Label": LABEL, "ProgramArguments": command, "RunAtLoad": True,
                       "StartInterval": 120, "EnvironmentVariables": env, "StandardErrorPath": str(ROOT / "publisher.log")}, out)
    domain = "gui/" + str(os.getuid())
    subprocess.run(["launchctl", "bootout", domain + "/" + LABEL], stderr=subprocess.DEVNULL)
    subprocess.run(["launchctl", "bootstrap", domain, str(agent)], check=True)
    print("Pairing file:", pairing)


if __name__ == "__main__":
    main()
