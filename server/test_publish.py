import unittest
from publish import snapshot


class ProjectionTests(unittest.TestCase):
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
