import json
import unittest
from unittest.mock import patch

from publish import main, snapshot


class ProjectionTests(unittest.TestCase):
    def test_antigravity_keeps_both_periods_of_each_reported_family(self):
        for idle_family in ("gemini", "3p"):
            with self.subTest(idle_family=idle_family):
                windows = []
                expected = []
                for family, name in (("gemini", "Gemini"), ("3p", "Claude/GPT")):
                    for period, label in (("5h", "5-hour"), ("weekly", "weekly")):
                        idle = family == idle_family
                        row = {"kind": f"antigravity-quota-summary-{family}-{period}", "label": f"{name} {label}",
                               "remainingPercent": 100 if idle else 67,
                               "resetAt": "1970-01-01T00:00:00Z" if idle else "2026-12-12T12:00:00Z"}
                        windows.append({**row, "idle": idle})
                        expected.append({**row, "resetAt": None} if idle else row)
                provider = {"id": "antigravity", "name": "Antigravity", "windows": windows}
                source = {"schemaVersion": 1, "generatedAt": "2026-12-07T12:00:00Z", "providers": [provider]}
                self.assertEqual(snapshot(source)["providers"][0]["windows"], expected)
                # A partial upstream report should not synthesize the missing family's quotas.
                provider["windows"] = windows[:2]
                self.assertEqual(snapshot(source)["providers"][0]["windows"], expected[:2])

    def test_publisher_disables_real_claude_cli_only_in_reclaude_mode(self):
        for args in ([], ["--reclaude"]):
            with self.subTest(args=args), patch("sys.argv", ["publish.py", "host", "--cli", "/cli", *args]), \
                    patch("publish.subprocess.run") as run:
                run.return_value.stdout = json.dumps({"schemaVersion": 1, "generatedAt": "t", "providers": []})
                main()
                env = run.call_args_list[0].kwargs["env"]
                if args:
                    self.assertEqual(env["CLAUDE_CLI_PATH"], "/usr/bin/false")
                else:
                    self.assertIsNone(env)

    def test_reclaude_uses_only_the_active_adapters_fresh_measurement(self):
        win = {"kind": "session", "label": "Session", "remainingPercent": 56}
        account = {"id": "claude-swap:2", "active": True, "identity": "private", "label": "ReClaude",
                   "updatedAt": "2026-10-01T11:59:00Z", "windows": [win]}
        ambient = {"id": "claude", "name": "Claude", "updatedAt": "2026-10-01T12:00:00Z",
                   "windows": [{**win, "remainingPercent": 99}], "credits": {"remaining": 999, "unit": "USD"}}
        source = {"schemaVersion": 1, "generatedAt": ambient["updatedAt"], "providers": [ambient]}
        ambient["accounts"] = [{**account, "active": False}, account]
        self.assertEqual(snapshot(source)["providers"][0]["windows"][0]["remainingPercent"], 99)
        row, = snapshot(source, reclaude=True)["providers"]
        self.assertEqual(row["windows"], [{**win, "resetAt": None}])
        self.assertEqual(row["updatedAt"], account["updatedAt"])
        self.assertNotIn("credits", row)
        self.assertNotIn("private", str(row))
        for accounts in (None, [], [account, account], [{**account, "active": False}],
                         [{**account, "error": "last known"}], [{**account, "label": "Another adapter"}]):
            with self.subTest(accounts=accounts):
                ambient["accounts"] = accounts
                row, = snapshot(source, reclaude=True)["providers"]
                self.assertEqual(row["windows"], [])
                self.assertIsNone(row["updatedAt"])
                self.assertEqual(row["error"], "Usage unavailable")

    def test_config_order_visibility_reset_and_privacy(self):
        win = {"kind": "session", "label": "5h", "remainingPercent": 0, "resetAt": "1970-01-01T00:00:00Z"}
        base = {"id": "claude", "name": "Claude", "identity": {"accountEmail": "private@example.invalid"},
                "accounts": [{"label": "private"}], "windows": [win, {**win, "idle": True}]}
        data = {"schemaVersion": 1, "generatedAt": "2026-01-01T00:00:00Z", "providers": [
            {**base, "enabled": False}, {**base, "error": "private diagnostic"},
            {**base, "id": "future", "name": "Future", "windows": [],
             "credits": {"remaining": 12, "unit": "USD", "extra": "private"}}]}
        result = snapshot(data)
        self.assertEqual([r["id"] for r in result["providers"]], ["claude", "future"])
        self.assertEqual(result["providers"][0]["windows"], [{**win, "resetAt": None}])
        self.assertEqual(result["providers"][1]["credits"], {"remaining": 12, "unit": "USD"})
        self.assertNotIn("private", str(result))
        self.assertEqual(result["generatedAt"], data["generatedAt"])


if __name__ == "__main__":
    unittest.main()
