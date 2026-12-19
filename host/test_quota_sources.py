import json
import tempfile
import time
import unittest
from pathlib import Path
from quota_sources import QuotaSource


class UsageTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.t3 = Path(folder.name) / "t3.json"
        self.tokei = Path(folder.name) / "usage.json"
        self.tokei.write_text('{"antigravity":{}}')
        self.source = QuotaSource(dict(kind="antigravity_auto", name="Antigravity",
            t3_path=str(self.t3), path=str(self.tokei), stale_after_seconds=300))
        self.limit([], True)

    def limit(self, windows, access=False):
        self.t3.write_text(json.dumps(dict(enabled=True, usageLimits=dict(
            checkedAt=time.time(), windows=windows, needsUsageAccess=access))))

    def test_access_and_recovery(self):
        self.assertEqual(self.source.snapshot()[4]["reason"], "usage_access")
        self.limit([dict(label="Weekly", usedPercent=24)])
        self.assertEqual(self.source.snapshot()[2], [["Weekly", 76]])

    def test_missing_and_stale(self):
        self.t3.unlink()
        self.assertEqual(self.source.snapshot()[3], "暂不可用")
        self.tokei.write_text(json.dumps(dict(antigravity=dict(available=True,
            updated=time.time()-900, windows=[dict(title="Gemini", used_pct=22)]))))
        self.assertEqual(self.source.snapshot()[3], "数据过期")
        self.limit([dict(label="Weekly", usedPercent=0)])
        self.assertEqual(self.source.snapshot()[2], [["Weekly", 100]])

    def test_actionable_problems(self):
        for message, reason in [("Update Antigravity to 1.5.22", "update_antigravity"),
                                ("Sign in with Google", "google_login"),
                                ("private error", "retry_provider")]:
            self.t3.write_text(json.dumps(dict(enabled=True, usageLimits=dict(
                unavailable=dict(reason="probeFailed", message=message)))))
            result = self.source.snapshot()
            self.assertEqual(result[4]["reason"], reason)
            self.assertNotIn(message, str(result))

    def test_weekly_label(self):
        self.limit([dict(label="Gemini Models · Weekly", usedPercent=30.3)])
        self.assertEqual(self.source.snapshot()[2], [["Gemini 周", 70]])
