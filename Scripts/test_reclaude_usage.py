import json
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path
from unittest.mock import patch

from reclaude_usage import account_list


class ReClaudeUsageTests(unittest.TestCase):
    now = datetime(2026, 10, 1, 12, tzinfo=timezone.utc)
    measured = int(now.timestamp() * 1000) - 60000

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.current = self.root / "current"
        self.current.write_text("7\n")
        self.cache = self.root / "accounts/7/usage.json"
        self.cache.parent.mkdir(parents=True)
        self.data = {"available": True, "version": 1, "device_id": 7, "usage_updated_at_ms": self.measured,
                     "fetched_at_ms": self.measured + 30000, "account_uuid": "private",
                     "usage": {"limits": [
                         {"kind": "session", "percent": 0, "resets_at": "2026-10-01T15:00:00Z"},
                         {"kind": "weekly_scoped", "percent": 100, "scope": {"model": {"display_name": "Example"}}}],
                         "five_hour": {"utilization": 90}, "seven_day": {"utilization": 21}}}

    def read(self):
        self.cache.write_text(json.dumps(self.data))
        return account_list(self.root, self.now)

    def test_active_account_windows_and_original_measurement_time(self):
        result = self.read()
        self.assertFalse(result["supportsAccountSwitching"])
        self.assertEqual(result["activeAccountNumber"], 7)
        row, = result["accounts"]
        self.assertEqual(row["usageStatus"], "ok")
        self.assertEqual(row["usageFetchedAt"], "2026-10-01T11:59:00+00:00")
        self.assertEqual(row["usage"], {"fiveHour": {"pct": 0, "resetsAt": "2026-10-01T15:00:00+00:00"},
                                        "sevenDay": {"pct": 21}, "scoped": [{"name": "Example", "pct": 100}]})
        self.assertNotIn("private", str(result))

    def test_stale_measurement_with_recent_fetch_is_last_known(self):
        self.data["usage_updated_at_ms"] -= 900000
        row, = self.read()["accounts"]
        self.assertEqual(row["usageStatus"], "unavailable")
        self.assertNotIn("usage", row)
        self.assertEqual(row["lastGoodFetchedAt"], "2026-10-01T11:44:00+00:00")

    def test_missing_invalid_or_future_data_is_unavailable(self):
        for replacements in ({"available": False}, {"version": 9}, {"device_id": 8}, {"usage": []},
                             {"usage_updated_at_ms": self.measured + 61000}, {"usage_updated_at_ms": None},
                             {"usage": {"limits": [{"kind": "session", "percent": True}],
                                        "seven_day": {"utilization": -3}}}):
            with self.subTest(replacements=replacements), patch.dict(self.data, replacements):
                row, = self.read()["accounts"]
                self.assertEqual(row["usageStatus"], "unavailable")
                self.assertNotIn("usage", row)
        self.cache.write_text("{")
        self.assertEqual(account_list(self.root, self.now)["accounts"][0]["usageStatus"], "unavailable")
        self.cache.unlink()
        self.assertEqual(account_list(self.root, self.now)["accounts"][0]["usageStatus"], "unavailable")

    def test_switch_during_read_never_publishes_previous_account(self):
        with patch("reclaude_usage.current_account", side_effect=["7", "8", "8", "8"]):
            result = self.read()
        self.assertEqual(result["activeAccountNumber"], 8)
        row, = result["accounts"]
        self.assertEqual(row["number"], 8)
        self.assertNotIn("usage", row)
        self.current.write_text("../other")
        self.assertEqual(self.read()["accounts"], [])


if __name__ == "__main__":
    unittest.main()
