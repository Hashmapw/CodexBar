#!/usr/bin/env python3
"""CodexBar mobile relay: pairs phones with one-time codes and serves the Mac's quota snapshot.

Runs on the relay server behind the existing nginx TLS site; standard library only (Python 3.6+).

  codexbar-mobile pair          show an 8-character code to type on the phone (single use, 10 minutes)
  codexbar-mobile devices       list paired phones
  codexbar-mobile revoke ID     remove a phone's access ("all" removes every phone)
  codexbar-mobile status        relay and snapshot status
  codexbar-mobile serve         run the relay (started by systemd)

Phones keep only their own random token. The relay stores a SHA-256 hash of each token, so the state file never
contains a credential. Codes exist only in memory while `pair` waits, and wrong guesses void them early.
"""
import argparse
import hashlib
import hmac
import http.server
import json
import os
import secrets
import select
import shutil
import signal
import socket
import socketserver
import sys
import tempfile
import threading
import time
from datetime import datetime, timezone

# Crockford base32 without I, L, O and U, so a code read aloud or retyped cannot be ambiguous.
ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
CODE_LENGTH = 8
CODE_TTL = 600
# Wrong guesses tolerated while a code is live before every live code is voided. With 32^8 codes this bounds a
# guessing attacker to roughly 1e-11 per code, independent of how many addresses they use.
MAX_CODE_FAILURES = 10
# Per-address pairing attempts (count, seconds). Addresses come from nginx's X-Real-IP header.
IP_LIMITS = ((5, 60), (30, 3600))
SNAPSHOT_PATH = "/codexbar-mobile/v1/snapshot"
PAIR_PATH = "/codexbar-mobile/v1/pair"
MAX_SNAPSHOT_BYTES = 4 * 1024 * 1024
LAST_SEEN_FLUSH = 600

DEFAULT_SNAPSHOT = "/var/lib/codexbar-mobile/snapshot.json"
DEFAULT_STATE = "/var/lib/codexbar-mobile-relay"
DEFAULT_SOCKET = "/run/codexbar-mobile/admin.sock"
DEFAULT_PORT = 47321


def normalize_code(raw):
    """Upper-case, drop separators and map the letters people confuse with digits. None when not a code."""
    if not isinstance(raw, str):
        return None
    text = raw.upper().replace("-", "").replace(" ", "").translate(str.maketrans("OIL", "011"))
    if len(text) != CODE_LENGTH or any(ch not in ALPHABET for ch in text):
        return None
    return text


def new_code():
    return "".join(secrets.choice(ALPHABET) for _ in range(CODE_LENGTH))


def token_hash(token):
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def iso(ts):
    return datetime.fromtimestamp(ts, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def clean_name(raw):
    if not isinstance(raw, str):
        return "Android 设备"
    text = " ".join("".join(ch for ch in raw if ch.isprintable()).split())
    return text[:40] or "Android 设备"


class Pending(object):
    def __init__(self, code, expires):
        self.code = code
        self.expires = expires
        self.done = threading.Event()
        self.outcome = None
        self.device = None


class Relay(object):
    """Pairing and authorization state. All public methods are thread-safe."""

    def __init__(self, snapshot_path, state_dir, clock=time.time):
        self.snapshot_path = snapshot_path
        self.state_path = os.path.join(state_dir, "devices.json")
        self.clock = clock
        self.lock = threading.Lock()
        self.pending = {}
        self.failures = 0
        self.attempts = {}
        self.devices = self._load()
        self.flushed = clock()

    # MARK: - Persistence

    def _load(self):
        try:
            with open(self.state_path, encoding="utf-8") as handle:
                data = json.load(handle)
        except FileNotFoundError:
            return []
        except (ValueError, UnicodeDecodeError):
            # Keep the damaged file for inspection instead of crash-looping; phones must pair again.
            aside = "%s.corrupt-%d" % (self.state_path, int(self.clock()))
            os.replace(self.state_path, aside)
            sys.stderr.write("devices.json was unreadable; moved to %s\n" % aside)
            return []
        devices = data.get("devices", []) if isinstance(data, dict) else []
        return [d for d in devices if isinstance(d, dict) and isinstance(d.get("hash"), str) and d.get("id")]

    def _save(self):
        directory = os.path.dirname(self.state_path)
        fd, tmp = tempfile.mkstemp(dir=directory, prefix=".devices.")
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as handle:
                json.dump({"version": 1, "devices": self.devices}, handle, ensure_ascii=False, indent=1)
            os.chmod(tmp, 0o600)
            os.replace(tmp, self.state_path)
        except BaseException:
            try:
                os.unlink(tmp)
            except OSError:
                pass
            raise
        self.flushed = self.clock()

    @staticmethod
    def _public(device):
        return {k: device.get(k) for k in ("id", "name", "created", "lastSeen")}

    def _new_device(self, name, token):
        ids = {d["id"] for d in self.devices}
        device_id = secrets.token_hex(3)
        while device_id in ids:
            device_id = secrets.token_hex(3)
        now = iso(self.clock())
        device = {"id": device_id, "name": clean_name(name), "hash": token_hash(token), "created": now, "lastSeen": None}
        self.devices.append(device)
        self._save()
        return device

    # MARK: - Pairing

    def create_code(self, ttl=CODE_TTL):
        with self.lock:
            self._expire(self.clock())
            code = new_code()
            while code in self.pending:
                code = new_code()
            pending = Pending(code, self.clock() + ttl)
            self.pending[code] = pending
            self.failures = 0
            return pending

    def finish(self, pending, outcome, device=None):
        with self.lock:
            self._finish(pending, outcome, device)

    def _finish(self, pending, outcome, device=None):
        self.pending.pop(pending.code, None)
        if pending.outcome is None:
            pending.outcome = outcome
            pending.device = device
        pending.done.set()

    def _expire(self, now):
        for pending in [p for p in self.pending.values() if p.expires <= now]:
            self._finish(pending, "expired")

    def _limited(self, address, now):
        stamps = [t for t in self.attempts.get(address, []) if now - t < IP_LIMITS[-1][1]]
        self.attempts[address] = stamps
        for count, window in IP_LIMITS:
            recent = [t for t in stamps if now - t < window]
            if len(recent) >= count:
                return int(window - (now - recent[0])) + 1
        stamps.append(now)
        if len(self.attempts) > 4096:
            # Forget the quietest addresses so a scan cannot grow memory without bound.
            for key in sorted(self.attempts, key=lambda k: self.attempts[k][-1] if self.attempts[k] else 0)[:2048]:
                del self.attempts[key]
        return 0

    def pair(self, raw_code, name, address):
        """Returns (HTTP status, JSON body). The body carries the device token only on success."""
        now = self.clock()
        with self.lock:
            retry = self._limited(address or "unknown", now)
            if retry:
                return 429, {"error": "too_many_attempts", "retryAfter": retry}
            self._expire(now)
            code = normalize_code(raw_code)
            match = None
            for candidate in list(self.pending):
                if code is not None and hmac.compare_digest(candidate, code):
                    match = self.pending[candidate]
            if match is None:
                if self.pending:
                    self.failures += 1
                    if self.failures >= MAX_CODE_FAILURES:
                        for pending in list(self.pending.values()):
                            self._finish(pending, "voided")
                return 403, {"error": "invalid_code"}
            token = secrets.token_urlsafe(32)
            device = self._new_device(name, token)
            self._finish(match, "paired", self._public(device))
            return 200, {"token": token, "device": self._public(device), "snapshotPath": SNAPSHOT_PATH}

    # MARK: - Devices

    def authorize(self, header):
        if not isinstance(header, str) or not header.startswith("Bearer "):
            return None
        digest = token_hash(header[7:].strip())
        now = self.clock()
        with self.lock:
            for device in self.devices:
                if hmac.compare_digest(device["hash"], digest):
                    device["lastSeen"] = iso(now)
                    if now - self.flushed > LAST_SEEN_FLUSH:
                        self._save()
                    return self._public(device)
        return None

    def list_devices(self):
        with self.lock:
            return [self._public(d) for d in self.devices]

    def revoke(self, device_id):
        with self.lock:
            keep = [] if device_id == "all" else [d for d in self.devices if d["id"] != device_id]
            removed = len(self.devices) - len(keep)
            if removed:
                self.devices = keep
                self._save()
            return removed

    def import_token(self, token, name):
        """Registers a token issued before code pairing (the old pairing.json) so that phone keeps working."""
        if not isinstance(token, str) or len(token) < 32:
            return False
        digest = token_hash(token)
        with self.lock:
            if any(d["hash"] == digest for d in self.devices):
                return False
            ids = {d["id"] for d in self.devices}
            device_id = "legacy" if "legacy" not in ids else secrets.token_hex(3)
            self.devices.append({"id": device_id, "name": clean_name(name), "hash": digest,
                                 "created": iso(self.clock()), "lastSeen": None})
            self._save()
            return True

    def flush(self):
        with self.lock:
            self._save()

    # MARK: - Snapshot

    def snapshot(self):
        try:
            with open(self.snapshot_path, "rb") as handle:
                body = handle.read(MAX_SNAPSHOT_BYTES + 1)
        except FileNotFoundError:
            return None
        return body if len(body) <= MAX_SNAPSHOT_BYTES else None

    def status(self):
        with self.lock:
            self._expire(self.clock())
            info = {"devices": len(self.devices), "pending": len(self.pending)}
        body = self.snapshot()
        generated = None
        if body:
            try:
                generated = json.loads(body.decode("utf-8")).get("generatedAt")
            except (ValueError, UnicodeDecodeError, AttributeError):
                generated = None
        info["snapshot"] = {"generatedAt": generated, "bytes": len(body)} if body else None
        info["serverTime"] = iso(self.clock())
        return info


# MARK: - HTTP (behind nginx)

class HTTPHandler(http.server.BaseHTTPRequestHandler):
    server_version = "codexbar-mobile"
    sys_version = ""
    timeout = 15

    def _address(self):
        peer = self.client_address[0] if self.client_address else ""
        forwarded = self.headers.get("X-Real-IP", "")
        # Only nginx on this host may vouch for the phone's address.
        return forwarded.strip()[:64] if peer in ("127.0.0.1", "::1") and forwarded else peer

    def _send(self, status, body, content_type="application/json; charset=utf-8"):
        data = body if isinstance(body, bytes) else json.dumps(body, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "private, no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        if status == 401:
            self.send_header("WWW-Authenticate", 'Bearer realm="codexbar-mobile"')
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(data)

    def do_GET(self):
        path = self.path.split("?", 1)[0]
        relay = self.server.relay
        if path == "/healthz":
            return self._send(200, {"ok": True})
        if path != SNAPSHOT_PATH:
            return self._send(404, {"error": "not_found"})
        if relay.authorize(self.headers.get("Authorization")) is None:
            return self._send(401, {"error": "unauthorized"})
        body = relay.snapshot()
        if body is None:
            return self._send(503, {"error": "no_snapshot"})
        return self._send(200, body)

    do_HEAD = do_GET

    def do_DELETE(self):
        # A phone that disconnects revokes its own token, so the server does not keep a credential nobody holds.
        if self.path.split("?", 1)[0] != SNAPSHOT_PATH:
            return self._send(404, {"error": "not_found"})
        device = self.server.relay.authorize(self.headers.get("Authorization"))
        if device is None:
            return self._send(401, {"error": "unauthorized"})
        self.server.relay.revoke(device["id"])
        return self._send(200, {"ok": True})

    def do_POST(self):
        if self.path.split("?", 1)[0] != PAIR_PATH:
            return self._send(404, {"error": "not_found"})
        try:
            length = int(self.headers.get("Content-Length") or "0")
        except ValueError:
            length = -1
        if length <= 0 or length > 4096:
            return self._send(413 if length > 4096 else 400, {"error": "bad_request"})
        try:
            data = json.loads(self.rfile.read(length).decode("utf-8"))
            code, name = data["code"], data.get("name")
        except (ValueError, UnicodeDecodeError, KeyError, TypeError, AttributeError):
            return self._send(400, {"error": "bad_request"})
        address = self._address()
        status, body = self.server.relay.pair(code, name, address)
        sys.stderr.write("pair %s from %s\n" % ("ok" if status == 200 else body.get("error"), address))
        return self._send(status, body)

    def log_request(self, code="-", size="-"):
        if self.path.split("?", 1)[0] != PAIR_PATH:
            sys.stderr.write("%s %s %s\n" % (self.command, self.path.split("?", 1)[0][:80], code))

    def log_message(self, fmt, *args):
        sys.stderr.write("%s\n" % (fmt % args))


class HTTPServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True


# MARK: - Admin socket (local CLI)

class AdminHandler(socketserver.StreamRequestHandler):
    def _send(self, payload):
        self.wfile.write((json.dumps(payload, ensure_ascii=False) + "\n").encode("utf-8"))
        self.wfile.flush()

    def handle(self):
        relay = self.server.relay
        try:
            request = json.loads(self.rfile.readline(65536).decode("utf-8"))
            op = request.get("op")
        except (ValueError, UnicodeDecodeError, AttributeError):
            return self._send({"ok": False, "error": "bad_request"})
        if op == "pair":
            return self._pair(relay, request)
        if op == "devices":
            return self._send({"ok": True, "devices": relay.list_devices()})
        if op == "revoke":
            return self._send({"ok": True, "removed": relay.revoke(str(request.get("id", "")))})
        if op == "status":
            return self._send(dict(relay.status(), ok=True))
        if op == "import-token":
            return self._send({"ok": True, "added": relay.import_token(request.get("token"), request.get("name"))})
        return self._send({"ok": False, "error": "unknown_op"})

    def _pair(self, relay, request):
        try:
            ttl = max(60, min(1800, int(request.get("ttl", CODE_TTL))))
        except (TypeError, ValueError):
            ttl = CODE_TTL
        pending = relay.create_code(ttl)
        self._send({"ok": True, "code": pending.code, "expiresAt": iso(pending.expires), "ttl": ttl})
        # The code lives only while this command waits; closing it (Ctrl+C, lost SSH) voids the code.
        while not pending.done.wait(0.25):
            if relay.clock() >= pending.expires:
                relay.finish(pending, "expired")
                break
            readable, _, _ = select.select([self.connection], [], [], 0)
            if readable:
                try:
                    data = self.connection.recv(64)
                except OSError:
                    data = b""
                if not data:
                    relay.finish(pending, "cancelled")
                    return
        try:
            self._send({"event": pending.outcome, "device": pending.device})
        except OSError:
            pass


class AdminServer(socketserver.ThreadingMixIn, socketserver.UnixStreamServer):
    daemon_threads = True


def serve(args, ready=None, stop=None):
    relay = Relay(args.snapshot, args.state)
    http_server = HTTPServer((args.host, args.port), HTTPHandler)
    http_server.relay = relay
    try:
        os.unlink(args.socket)
    except FileNotFoundError:
        pass
    admin_server = AdminServer(args.socket, AdminHandler)
    admin_server.relay = relay
    # Members of the relay's group (the installing admin) may pair without sudo.
    os.chmod(args.socket, 0o660)
    stop = stop or threading.Event()
    for server in (http_server, admin_server):
        threading.Thread(target=server.serve_forever, kwargs={"poll_interval": 0.5}, daemon=True).start()
    if threading.current_thread() is threading.main_thread():
        signal.signal(signal.SIGTERM, lambda *_: stop.set())
        signal.signal(signal.SIGINT, lambda *_: stop.set())
    sys.stderr.write("codexbar-mobile relay on %s:%d\n" % (args.host, http_server.server_address[1]))
    if ready is not None:
        ready(http_server, admin_server, relay)
    stop.wait()
    for server in (http_server, admin_server):
        server.shutdown()
        server.server_close()
    try:
        os.unlink(args.socket)
    except FileNotFoundError:
        pass
    relay.flush()


# MARK: - CLI

class AdminConnection(object):
    """One request on the admin socket. close() releases the reader too, so the relay sees the hang-up at once."""

    def __init__(self, sock):
        self.sock = sock
        self.reader = sock.makefile("r", encoding="utf-8")

    def read(self):
        line = self.reader.readline()
        return json.loads(line) if line else None

    def close(self):
        self.reader.close()
        self.sock.close()

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        self.close()


def admin(path, payload):
    """Opens the admin socket and sends one request; re-runs the command with sudo when access is denied."""
    sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
    try:
        sock.connect(path)
    except PermissionError:
        sock.close()
        if os.geteuid() != 0 and shutil.which("sudo"):
            os.execvp("sudo", ["sudo", sys.executable, os.path.abspath(__file__)] + sys.argv[1:])
        raise SystemExit("没有权限访问 %s，请用 sudo 运行。" % path)
    except (FileNotFoundError, ConnectionRefusedError):
        sock.close()
        raise SystemExit("中转服务未运行。查看：sudo systemctl status codexbar-mobile")
    sock.sendall((json.dumps(payload) + "\n").encode("utf-8"))
    return AdminConnection(sock)


def local_time(value):
    if not value:
        return "—"
    try:
        stamp = datetime.strptime(value, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)
    except ValueError:
        return value
    return stamp.astimezone().strftime("%Y-%m-%d %H:%M")


def bold(text):
    return "\033[1m%s\033[0m" % text if sys.stdout.isatty() else text


def cmd_pair(args):
    with admin(args.socket, {"op": "pair", "ttl": args.ttl}) as conn:
        first = conn.read() or {}
        if not first.get("ok"):
            raise SystemExit("无法生成配对码：%s" % first.get("error", "relay error"))
        code = first["code"]
        print("\n  在手机 CodexBar 中输入 8 位配对码：\n")
        print("      " + bold(code[:4] + " " + code[4:]) + "\n")
        print("  %d 分钟内有效，只能使用一次。保持此窗口打开，等待手机连接…（Ctrl+C 取消）\n" % (first["ttl"] // 60))
        sys.stdout.flush()
        try:
            event = conn.read() or {"event": "cancelled"}
        except KeyboardInterrupt:
            print("\n  已取消，配对码已作废。")
            return 130
    outcome = event.get("event")
    if outcome == "paired":
        device = event.get("device") or {}
        print("  ✓ 已配对：%s（设备 ID %s）。手机会开始同步配额。" % (device.get("name"), device.get("id")))
        return 0
    if outcome == "voided":
        print("  错误尝试过多，配对码已作废。确认手机上的服务器地址后重新运行 pair。")
    elif outcome == "expired":
        print("  配对码已过期。重新运行 pair 获取新的配对码。")
    else:
        print("  配对已取消。")
    return 1


def cmd_devices(args):
    with admin(args.socket, {"op": "devices"}) as conn:
        devices = (conn.read() or {}).get("devices", [])
    if not devices:
        print("还没有配对的手机。运行 pair 添加一台。")
        return 0
    print("%-8s  %-24s  %-16s  %s" % ("ID", "名称", "配对时间", "最近同步"))
    for device in devices:
        print("%-8s  %-24s  %-16s  %s" % (device["id"], device["name"], local_time(device.get("created")),
                                          local_time(device.get("lastSeen"))))
    return 0


def cmd_revoke(args):
    with admin(args.socket, {"op": "revoke", "id": args.device}) as conn:
        removed = (conn.read() or {}).get("removed", 0)
    if removed:
        print("已移除 %d 台手机的访问权限。" % removed)
        return 0
    print("没有找到设备 %s。运行 devices 查看列表。" % args.device)
    return 1


def cmd_status(args):
    with admin(args.socket, {"op": "status"}) as conn:
        info = conn.read() or {}
    print("中转服务：运行中")
    print("已配对手机：%d" % info.get("devices", 0))
    snapshot = info.get("snapshot")
    if snapshot and snapshot.get("generatedAt"):
        print("最近快照：%s（Mac 生成时间）" % local_time(snapshot["generatedAt"].split(".")[0].rstrip("Z") + "Z"))
    else:
        print("最近快照：尚未收到 Mac 上传")
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(prog="codexbar-mobile", description="Pair phones with the CodexBar relay.")
    parser.add_argument("--socket", default=DEFAULT_SOCKET, help=argparse.SUPPRESS)
    commands = parser.add_subparsers(dest="command")
    pair = commands.add_parser("pair", help="show a one-time code for the phone")
    pair.add_argument("--ttl", type=int, default=CODE_TTL, help="seconds the code stays valid (60-1800)")
    commands.add_parser("devices", help="list paired phones")
    revoke = commands.add_parser("revoke", help="remove a phone's access")
    revoke.add_argument("device", help='device ID from "devices", or "all"')
    commands.add_parser("status", help="relay and snapshot status")
    run = commands.add_parser("serve", help="run the relay (systemd)")
    run.add_argument("--host", default="127.0.0.1")
    run.add_argument("--port", type=int, default=DEFAULT_PORT)
    run.add_argument("--snapshot", default=DEFAULT_SNAPSHOT)
    run.add_argument("--state", default=DEFAULT_STATE)
    args = parser.parse_args(argv)
    if args.command == "serve":
        serve(args)
        return 0
    handlers = {"pair": cmd_pair, "devices": cmd_devices, "revoke": cmd_revoke, "status": cmd_status}
    if args.command not in handlers:
        parser.print_help()
        return 2
    return handlers[args.command](args)


if __name__ == "__main__":
    sys.exit(main())
