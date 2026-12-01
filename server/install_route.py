"""Executed remotely by install.py with CONFIG on stdin and sudo privileges."""
import grp
import os
from pathlib import Path
import pwd
import re
import subprocess
import tempfile

config = CONFIG
token = config["token"]
if not re.fullmatch(r"[A-Za-z0-9_-]{32,128}", token):
    raise ValueError("Invalid relay token")
site = Path(config["vhost"]).resolve(strict=True)
before = site.read_text()
if len(re.findall(r"(?m)^\s*server\s*\{", before)) != 1 or not re.search(r"listen\s+[^;]*\bssl\b", before):
    raise ValueError("Select one HTTPS server block")
data = Path("/var/lib/codexbar-mobile")
data.mkdir(mode=0o750, exist_ok=True)
os.chown(data, pwd.getpwnam(os.environ["SUDO_USER"]).pw_uid, grp.getgrnam(config["group"]).gr_gid)
os.chmod(data, 0o2750)
directory = Path("/etc/codexbar-mobile")
directory.mkdir(mode=0o700, exist_ok=True)
route = directory / "snapshot.conf"
include = "include /etc/codexbar-mobile/snapshot.conf;"
location = "/codexbar-mobile/v1/snapshot"
if location in before:
    raise ValueError("Route already specified in vhost")
snippet = f'''location = {location} {{
    if ($https != on) {{ return 404; }}
    if ($http_authorization != "Bearer {token}") {{ return 401; }}
    limit_except GET {{ deny all; }}
    default_type application/json;
    add_header Cache-Control "private, no-store" always;
    alias /var/lib/codexbar-mobile/snapshot.json;
}}
'''


def replace(path, text, mode):
    with tempfile.NamedTemporaryFile(mode="w", dir=path.parent, delete=False) as out:
        out.write(text)
        os.fchmod(out.fileno(), mode)
    os.replace(out.name, path)


old_route = route.read_text() if route.exists() else None
mode = site.stat().st_mode & 0o777
if include not in before or old_route != snippet:
    if include not in before and not (directory / "original-vhost.conf").exists():
        replace(directory / "original-vhost.conf", before, 0o600)
    replace(route, snippet, 0o600)
    if include not in before:
        i = before.rindex("}")
        replace(site, before[:i] + "    " + include + "\n" + before[i:], mode)
    try:
        subprocess.run(["nginx", "-t"], check=True)
        subprocess.run(["nginx", "-s", "reload"], check=True)
    except Exception:
        replace(site, before, mode)
        if old_route is None:
            route.unlink()
        else:
            replace(route, old_route, 0o600)
        raise
