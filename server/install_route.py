"""Executed on the relay server by install.py (`sudo python3 -`, with CONFIG and the relay source on stdin).

Installs the pairing relay as a systemd service and points two exact nginx locations at it. Every step that the phone
depends on is checked before nginx switches over, and a failed nginx test restores the previous site and route.
"""
import grp
import json
import os
from pathlib import Path
import pwd
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import urllib.request

SERVICE = "codexbar-mobile"
LIB = Path("/usr/local/lib/codexbar-mobile")
DATA = Path("/var/lib/codexbar-mobile")
STATE = Path("/var/lib/codexbar-mobile-relay")
ETC = Path("/etc/codexbar-mobile")
ROUTE = ETC / "snapshot.conf"
INCLUDE = "include /etc/codexbar-mobile/snapshot.conf;"
UNIT = Path("/etc/systemd/system/codexbar-mobile.service")
SOCKET = "/run/codexbar-mobile/admin.sock"
WRAPPER = Path("/usr/local/bin/codexbar-mobile")
ALIAS = Path("/usr/local/bin/codexbar")
MARKER = "# codexbar-mobile wrapper"
LOCATIONS = ("/codexbar-mobile/v1/snapshot", "/codexbar-mobile/v1/pair")


def nginx_snippet(port):
    proxy = f'''    proxy_pass http://127.0.0.1:{port};
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;
    proxy_connect_timeout 5s;
    proxy_read_timeout 20s;'''
    return f'''# Managed by CodexBar server/install.py: phones pair with a one-time code and read snapshots via the local relay.
location = /codexbar-mobile/v1/snapshot {{
    if ($https != "on") {{ return 404; }}
    limit_except GET DELETE {{ deny all; }}
{proxy}
}}
location = /codexbar-mobile/v1/pair {{
    if ($https != "on") {{ return 404; }}
    limit_except POST {{ deny all; }}
    client_max_body_size 4k;
{proxy}
}}
'''


def unit_file(python, port):
    return f'''[Unit]
Description=CodexBar mobile relay (phone pairing and quota snapshots)
After=network.target

[Service]
Type=simple
User={SERVICE}
Group={SERVICE}
ExecStart={python} {LIB}/relay.py serve --port {port}
RuntimeDirectory={SERVICE}
RuntimeDirectoryMode=0750
StateDirectory={STATE.name}
StateDirectoryMode=0700
UMask=0077
Restart=on-failure
RestartSec=3
NoNewPrivileges=yes
PrivateTmp=yes
PrivateDevices=yes
ProtectSystem=strict
ProtectHome=yes
ProtectKernelTunables=yes
ProtectKernelModules=yes
ProtectControlGroups=yes
RestrictAddressFamilies=AF_UNIX AF_INET AF_INET6
LockPersonality=yes

[Install]
WantedBy=multi-user.target
'''


def wrapper(python):
    return f'#!/bin/sh\n{MARKER}\nexec {python} {LIB}/relay.py "$@"\n'


def legacy_token(route_text):
    """Token of the static route written by earlier installs, so phones paired with pairing.json keep working."""
    match = re.search(r'"Bearer ([A-Za-z0-9_-]{32,128})"', route_text or "")
    return match.group(1) if match else None


def replace(path, text, mode):
    with tempfile.NamedTemporaryFile(mode="w", dir=path.parent, delete=False) as out:
        out.write(text)
        os.fchmod(out.fileno(), mode)
    os.replace(out.name, path)


def foreign_codexbar(home):
    """Another `codexbar` (such as the CodexBar CLI) keeps its name; the relay then answers to codexbar-mobile."""
    candidates = [shutil.which("codexbar"), str(ALIAS), "/usr/bin/codexbar",
                  os.path.join(home, ".local/bin/codexbar"), os.path.join(home, "bin/codexbar")]
    for path in filter(None, candidates):
        if os.path.lexists(path):
            try:
                with open(path, errors="ignore") as handle:
                    head = handle.read(512)
            except OSError:
                head = ""
            if MARKER not in head:
                return path
    return None


def set_group(directory, uid, gid):
    os.chown(directory, uid, gid)
    for entry in directory.iterdir():
        if entry.is_file() and not entry.is_symlink():
            os.chown(entry, -1, gid)


def wait_healthy(port, seconds=12):
    deadline = time.time() + seconds
    while time.time() < deadline:
        try:
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/healthz", timeout=2) as response:
                if response.status == 200:
                    return True
        except OSError:
            time.sleep(0.4)
    return False


def admin(payload):
    with socket.socket(socket.AF_UNIX, socket.SOCK_STREAM) as sock:
        sock.settimeout(10)
        sock.connect(SOCKET)
        sock.sendall((json.dumps(payload) + "\n").encode())
        return json.loads(sock.makefile("r").readline() or "{}")


def ensure_account():
    try:
        pwd.getpwnam(SERVICE)
    except KeyError:
        subprocess.run(["useradd", "--system", "--user-group", "--no-create-home", "--home-dir", "/nonexistent",
                        "--shell", "/usr/sbin/nologin", SERVICE], check=True)


def main(config):
    port = int(config.get("port", 47321))
    if not 1024 < port < 65536:
        raise ValueError("Relay port must be between 1025 and 65535")
    site = Path(config["vhost"]).resolve(strict=True)
    before = site.read_text()
    if len(re.findall(r"(?m)^\s*server\s*\{", before)) != 1 or not re.search(r"listen\s+[^;]*\bssl\b", before):
        raise ValueError("Select one HTTPS server block")
    if any(location in before for location in LOCATIONS):
        raise ValueError("Route already specified in vhost")
    if not shutil.which("systemctl"):
        raise SystemExit("The relay needs systemd")
    uploader = os.environ["SUDO_USER"]
    owner = pwd.getpwnam(uploader)
    python = sys.executable

    ensure_account()
    service = pwd.getpwnam(SERVICE)
    # The installing admin can then run `pair` without sudo from the next login on.
    subprocess.run(["usermod", "-aG", SERVICE, uploader], check=True)
    LIB.mkdir(parents=True, exist_ok=True)
    os.chmod(LIB, 0o755)
    replace(LIB / "relay.py", config["relay"], 0o755)
    replace(WRAPPER, wrapper(python), 0o755)
    other = foreign_codexbar(owner.pw_dir)
    if other is None:
        replace(ALIAS, wrapper(python), 0o755)

    # The Mac uploads as the admin; the relay reads through its group. nginx no longer touches the file.
    DATA.mkdir(mode=0o750, exist_ok=True)
    previous_gid = DATA.stat().st_gid
    set_group(DATA, owner.pw_uid, service.pw_gid)
    os.chmod(DATA, 0o2750)
    STATE.mkdir(mode=0o700, exist_ok=True)
    os.chown(STATE, service.pw_uid, service.pw_gid)
    replace(UNIT, unit_file(python, port), 0o644)

    def restore_group():
        set_group(DATA, owner.pw_uid, previous_gid)

    subprocess.run(["systemctl", "daemon-reload"], check=True)
    subprocess.run(["systemctl", "enable", SERVICE], check=True)
    subprocess.run(["systemctl", "restart", SERVICE], check=True)
    if not wait_healthy(port):
        restore_group()
        subprocess.run(["journalctl", "-u", SERVICE, "-n", "30", "--no-pager"])
        raise SystemExit("The relay did not start; nginx was left unchanged")

    old_route = ROUTE.read_text() if ROUTE.exists() else None
    token = config.get("legacy_token") or legacy_token(old_route)
    if token and admin({"op": "import-token", "token": token, "name": "旧配对文件 (pairing.json)"}).get("added"):
        print("Kept the existing pairing.json phone as device 'legacy' (revoke with: codexbar-mobile revoke legacy)")

    snippet = nginx_snippet(port)
    ETC.mkdir(mode=0o700, exist_ok=True)
    mode = site.stat().st_mode & 0o777
    if INCLUDE not in before or old_route != snippet:
        if INCLUDE not in before and not (ETC / "original-vhost.conf").exists():
            replace(ETC / "original-vhost.conf", before, 0o600)
        replace(ROUTE, snippet, 0o600)
        if INCLUDE not in before:
            i = before.rindex("}")
            replace(site, before[:i] + "    " + INCLUDE + "\n" + before[i:], mode)
        try:
            subprocess.run(["nginx", "-t"], check=True)
            subprocess.run(["nginx", "-s", "reload"], check=True)
        except Exception:
            replace(site, before, mode)
            if old_route is None:
                ROUTE.unlink()
            else:
                replace(ROUTE, old_route, 0o600)
            restore_group()
            raise
    command = "codexbar pair" if other is None else "codexbar-mobile pair"
    if other is not None:
        print(f"{other} already exists, so the relay command is codexbar-mobile")
    print("CODEXBAR_PAIR_COMMAND=" + command)


if "CONFIG" in globals():
    main(CONFIG)  # noqa: F821 - prepended by install.py
