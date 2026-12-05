import contextlib
import http.client
import io
import json
import os
from pathlib import Path
import shutil
import tempfile
import threading
import types
import unittest

import install
import install_route
import relay


class Clock:
    def __init__(self):
        self.now = 1_800_000_000.0

    def __call__(self):
        return self.now


class RelayStateTests(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.dir)
        self.snapshot = os.path.join(self.dir, "snapshot.json")
        self.clock = Clock()
        self.relay = relay.Relay(self.snapshot, self.dir, clock=self.clock)

    def test_codes_are_eight_unambiguous_upper_case_characters(self):
        for _ in range(200):
            code = relay.new_code()
            self.assertEqual(len(code), 8)
            self.assertTrue(set(code) <= set(relay.ALPHABET))
        self.assertFalse(set("ILOU") & set(relay.ALPHABET))

    def test_normalization_accepts_what_people_type(self):
        self.assertEqual(relay.normalize_code("k7qf-2mxd"), "K7QF2MXD")
        self.assertEqual(relay.normalize_code(" K7QF 2MXD "), "K7QF2MXD")
        self.assertEqual(relay.normalize_code("oil0abcd"), "0110ABCD")
        for bad in ("K7QF2MX", "K7QF2MXDE", "K7QF2MXU", "K7QF2MX!", None, 12345678):
            self.assertIsNone(relay.normalize_code(bad), bad)

    def test_pairing_issues_a_token_once_and_stores_only_its_hash(self):
        pending = self.relay.create_code()
        status, body = self.relay.pair(pending.code.lower(), "OPPO Find X8\n", "203.0.113.5")
        self.assertEqual(status, 200)
        self.assertEqual(body["snapshotPath"], "/codexbar-mobile/v1/snapshot")
        self.assertEqual(body["device"]["name"], "OPPO Find X8")
        self.assertTrue(pending.done.is_set())
        self.assertEqual(pending.outcome, "paired")
        saved = Path(self.dir, "devices.json").read_text()
        self.assertNotIn(body["token"], saved)
        self.assertIn(relay.token_hash(body["token"]), saved)
        self.assertEqual(oct(os.stat(os.path.join(self.dir, "devices.json")).st_mode & 0o777), "0o600")
        again = self.relay.pair(pending.code, "Another", "203.0.113.5")
        self.assertEqual(again, (403, {"error": "invalid_code"}))
        # A fresh relay process reads the same devices.
        reloaded = relay.Relay(self.snapshot, self.dir, clock=self.clock)
        self.assertIsNotNone(reloaded.authorize("Bearer " + body["token"]))

    def test_codes_expire(self):
        pending = self.relay.create_code(ttl=60)
        self.clock.now += 61
        self.assertEqual(self.relay.pair(pending.code, None, "a")[0], 403)
        self.assertEqual(pending.outcome, "expired")

    def test_wrong_guesses_void_live_codes(self):
        pending = self.relay.create_code()
        for i in range(relay.MAX_CODE_FAILURES):
            self.assertEqual(self.relay.pair("ZZZZZZZZ", None, "198.51.100.%d" % i)[0], 403)
        self.assertEqual(pending.outcome, "voided")
        self.assertEqual(self.relay.pair(pending.code, None, "203.0.113.9")[0], 403)

    def test_guesses_without_a_live_code_do_not_void_the_next_one(self):
        for i in range(relay.MAX_CODE_FAILURES + 2):
            self.relay.pair("ZZZZZZZZ", None, "198.51.100.%d" % i)
        pending = self.relay.create_code()
        self.assertEqual(self.relay.pair(pending.code, None, "203.0.113.9")[0], 200)

    def test_each_address_is_rate_limited(self):
        for _ in range(5):
            self.assertEqual(self.relay.pair("ZZZZZZZZ", None, "198.51.100.1")[0], 403)
        status, body = self.relay.pair("ZZZZZZZZ", None, "198.51.100.1")
        self.assertEqual(status, 429)
        self.assertGreater(body["retryAfter"], 0)
        self.assertEqual(self.relay.pair("ZZZZZZZZ", None, "198.51.100.2")[0], 403)
        self.clock.now += 61
        self.assertEqual(self.relay.pair("ZZZZZZZZ", None, "198.51.100.1")[0], 403)

    def test_authorization_and_revocation(self):
        tokens = []
        for name in ("A", "B"):
            pending = self.relay.create_code()
            tokens.append(self.relay.pair(pending.code, name, name)[1])
        self.assertIsNone(self.relay.authorize(None))
        self.assertIsNone(self.relay.authorize("Bearer nope"))
        self.assertIsNone(self.relay.authorize(tokens[0]["token"]))
        self.assertEqual(self.relay.authorize("Bearer " + tokens[0]["token"])["name"], "A")
        self.assertEqual(self.relay.revoke(tokens[0]["device"]["id"]), 1)
        self.assertIsNone(self.relay.authorize("Bearer " + tokens[0]["token"]))
        self.assertEqual(self.relay.revoke("missing"), 0)
        self.assertEqual(self.relay.revoke("all"), 1)
        self.assertIsNone(self.relay.authorize("Bearer " + tokens[1]["token"]))

    def test_legacy_token_import_is_idempotent(self):
        token = "x" * 43
        self.assertTrue(self.relay.import_token(token, "旧配对文件"))
        self.assertFalse(self.relay.import_token(token, "旧配对文件"))
        self.assertFalse(self.relay.import_token("short", "x"))
        self.assertEqual(self.relay.authorize("Bearer " + token)["id"], "legacy")

    def test_unreadable_state_is_set_aside(self):
        Path(self.dir, "devices.json").write_text("{not json")
        fresh = relay.Relay(self.snapshot, self.dir, clock=self.clock)
        self.assertEqual(fresh.list_devices(), [])
        self.assertTrue(any(name.startswith("devices.json.corrupt-") for name in os.listdir(self.dir)))


class RelayServerTests(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="cbm", dir="/tmp")
        self.addCleanup(shutil.rmtree, self.dir)
        self.socket = os.path.join(self.dir, "a.sock")
        self.snapshot = os.path.join(self.dir, "snapshot.json")
        args = types.SimpleNamespace(host="127.0.0.1", port=0, snapshot=self.snapshot, state=self.dir,
                                     socket=self.socket)
        started = threading.Event()
        self.stop = threading.Event()

        def ready(http_server, admin_server, state):
            self.port = http_server.server_address[1]
            self.relay = state
            started.set()

        self.thread = threading.Thread(target=relay.serve, args=(args, ready, self.stop), daemon=True)
        self.thread.start()
        self.assertTrue(started.wait(5))
        self.addCleanup(self.thread.join, 5)
        self.addCleanup(self.stop.set)

    def request(self, method, path, body=None, headers=None):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        conn.request(method, path, body=body, headers=headers or {})
        response = conn.getresponse()
        data = response.read()
        conn.close()
        return response.status, response, data

    def post_pair(self, code, name="Pixel"):
        body = json.dumps({"code": code, "name": name})
        status, _, data = self.request("POST", relay.PAIR_PATH, body,
                                       {"Content-Type": "application/json", "X-Real-IP": "203.0.113.7"})
        return status, json.loads(data)

    def test_cli_pairing_round_trip_and_snapshot(self):
        conn = relay.admin(self.socket, {"op": "pair", "ttl": 120})
        first = conn.read()
        self.assertTrue(first["ok"])
        status, body = self.post_pair(first["code"][:4] + "-" + first["code"][4:].lower(), "OPPO PJZ110")
        self.assertEqual(status, 200)
        event = conn.read()
        conn.close()
        self.assertEqual(event["event"], "paired")
        self.assertEqual(event["device"]["name"], "OPPO PJZ110")

        auth = {"Authorization": "Bearer " + body["token"]}
        status, _, data = self.request("GET", relay.SNAPSHOT_PATH, headers=auth)
        self.assertEqual((status, json.loads(data)), (503, {"error": "no_snapshot"}))
        Path(self.snapshot).write_text('{"schemaVersion": 1, "generatedAt": "2026-12-05T07:00:00Z", "providers": []}')
        status, response, data = self.request("GET", relay.SNAPSHOT_PATH, headers=auth)
        self.assertEqual(status, 200)
        self.assertEqual(json.loads(data)["generatedAt"], "2026-12-05T07:00:00Z")
        self.assertEqual(response.getheader("Cache-Control"), "private, no-store")
        self.assertIsNotNone(response.getheader("Date"))
        self.assertEqual(self.request("HEAD", relay.SNAPSHOT_PATH, headers=auth)[0], 200)
        self.assertEqual(self.request("GET", relay.SNAPSHOT_PATH)[0], 401)
        self.assertEqual(self.request("GET", relay.SNAPSHOT_PATH, headers={"Authorization": "Bearer x"})[0], 401)

        # A second phone disconnects itself; only its own token goes away.
        conn = relay.admin(self.socket, {"op": "pair"})
        other = self.post_pair(conn.read()["code"], "Second phone")[1]
        conn.close()
        mine = {"Authorization": "Bearer " + other["token"]}
        self.assertEqual(self.request("DELETE", relay.SNAPSHOT_PATH, headers=mine)[0], 200)
        self.assertEqual(self.request("GET", relay.SNAPSHOT_PATH, headers=mine)[0], 401)
        self.assertEqual(self.request("DELETE", relay.SNAPSHOT_PATH, headers=mine)[0], 401)
        self.assertEqual(self.request("GET", relay.SNAPSHOT_PATH, headers=auth)[0], 200)

        with relay.admin(self.socket, {"op": "devices"}) as conn:
            devices = conn.read()["devices"]
        self.assertEqual([d["name"] for d in devices], ["OPPO PJZ110"])
        self.assertNotIn("hash", devices[0])
        self.assertIsNotNone(devices[0]["lastSeen"])
        with relay.admin(self.socket, {"op": "revoke", "id": devices[0]["id"]}) as conn:
            self.assertEqual(conn.read()["removed"], 1)
        self.assertEqual(self.request("GET", relay.SNAPSHOT_PATH, headers=auth)[0], 401)

    def test_closing_the_pair_command_voids_its_code(self):
        conn = relay.admin(self.socket, {"op": "pair"})
        code = conn.read()["code"]
        conn.close()
        for _ in range(40):
            if not self.relay.pending:
                break
            threading.Event().wait(0.05)
        self.assertEqual(self.post_pair(code)[0], 403)

    def test_pair_command_output(self):
        out = io.StringIO()
        result = {}

        def run():
            with contextlib.redirect_stdout(out):
                result["code"] = relay.cmd_pair(types.SimpleNamespace(socket=self.socket, ttl=600))

        worker = threading.Thread(target=run)
        worker.start()
        for _ in range(100):
            if self.relay.pending:
                break
            threading.Event().wait(0.02)
        code = next(iter(self.relay.pending))
        self.assertEqual(self.post_pair(code)[0], 200)
        worker.join(5)
        self.assertEqual(result["code"], 0)
        text = out.getvalue()
        self.assertIn(code[:4] + " " + code[4:], text)
        self.assertIn("10 分钟内有效", text)
        self.assertIn("已配对：Pixel", text)

    def test_malformed_requests(self):
        self.assertEqual(self.request("POST", relay.PAIR_PATH, "{}", {"Content-Type": "application/json"})[0], 400)
        self.assertEqual(self.request("POST", relay.PAIR_PATH, "not json")[0], 400)
        self.assertEqual(self.request("POST", relay.PAIR_PATH, "x" * 5000)[0], 413)
        self.assertEqual(self.request("GET", "/codexbar-mobile/v1/other")[0], 404)
        self.assertEqual(self.request("POST", relay.SNAPSHOT_PATH, "{}")[0], 404)
        self.assertEqual(self.request("GET", "/healthz")[0], 200)
        with relay.admin(self.socket, {"op": "nope"}) as conn:
            self.assertEqual(conn.read(), {"ok": False, "error": "unknown_op"})

    def test_import_and_status_ops(self):
        with relay.admin(self.socket, {"op": "import-token", "token": "t" * 43, "name": "旧配对文件"}) as conn:
            self.assertTrue(conn.read()["added"])
        Path(self.snapshot).write_text('{"generatedAt": "2026-12-05T07:00:00Z"}')
        with relay.admin(self.socket, {"op": "status"}) as conn:
            info = conn.read()
        self.assertEqual(info["devices"], 1)
        self.assertEqual(info["snapshot"]["generatedAt"], "2026-12-05T07:00:00Z")

    def test_missing_relay_is_reported(self):
        with self.assertRaises(SystemExit) as raised:
            relay.admin(os.path.join(self.dir, "missing.sock"), {"op": "status"})
        self.assertIn("systemctl status codexbar-mobile", str(raised.exception))


class InstallerTests(unittest.TestCase):
    def test_nginx_route_proxies_exact_locations_without_secrets(self):
        snippet = install_route.nginx_snippet(47321)
        self.assertIn("location = /codexbar-mobile/v1/snapshot {", snippet)
        self.assertIn("location = /codexbar-mobile/v1/pair {", snippet)
        self.assertEqual(snippet.count("proxy_pass http://127.0.0.1:47321;"), 2)
        self.assertIn("limit_except POST", snippet)
        self.assertIn("limit_except GET DELETE", snippet)
        self.assertNotIn("Bearer", snippet)
        self.assertEqual(snippet.count("{"), snippet.count("}"))

    def test_unit_runs_unprivileged_with_its_own_state(self):
        unit = install_route.unit_file("/usr/bin/python3", 47321)
        self.assertIn("User=codexbar-mobile", unit)
        self.assertIn("ExecStart=/usr/bin/python3 /usr/local/lib/codexbar-mobile/relay.py serve --port 47321", unit)
        self.assertIn("StateDirectory=codexbar-mobile-relay", unit)
        self.assertIn("RuntimeDirectory=codexbar-mobile", unit)
        self.assertIn(install_route.MARKER, install_route.wrapper("/usr/bin/python3"))

    def test_legacy_route_token_is_recovered(self):
        old = 'location = /codexbar-mobile/v1/snapshot {\n    if ($http_authorization != "Bearer %s") { return 401; }\n}' % ("a" * 43)
        self.assertEqual(install_route.legacy_token(old), "a" * 43)
        self.assertIsNone(install_route.legacy_token(install_route.nginx_snippet(47321)))
        self.assertIsNone(install_route.legacy_token(None))

    def test_mac_pairing_file_is_migrated_only_for_the_same_server(self):
        with tempfile.TemporaryDirectory() as directory:
            pairing = Path(directory, "pairing.json")
            self.assertIsNone(install.legacy_token(pairing, "https://quota.example.com"))
            pairing.write_text(json.dumps({"endpoint": "https://quota.example.com/codexbar-mobile/v1/snapshot",
                                           "token": "b" * 43}))
            self.assertEqual(install.legacy_token(pairing, "https://quota.example.com"), "b" * 43)
            with contextlib.redirect_stderr(io.StringIO()):
                self.assertIsNone(install.legacy_token(pairing, "https://other.example.com"))
            pairing.write_text("{broken")
            self.assertIsNone(install.legacy_token(pairing, "https://quota.example.com"))


if __name__ == "__main__":
    unittest.main()
