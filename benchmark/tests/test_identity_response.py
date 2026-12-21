from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from identity_response import summarize


def rows(statuses):
    return [dict(run_id="trial", identity_status=status, accepted_ns=str(1000+i*100_000_000),
                 finished_ns=str(1000+i*100_000_000+50_000_000), frame_outcome="READY",
                 end_to_end_latency_ns="50000000", identity_similarity="")
            for i, status in enumerate(statuses)]


class ResponseTest(unittest.TestCase):
    def test_confirmation_and_interruptions(self):
        r = summarize(rows(["NOT_EVALUATED", "CONFIRMING", "MATCHED", "MATCHED",
                            "BELOW_THRESHOLD", "MATCHED"]))
        self.assertEqual(r["first_s"], .25)
        self.assertEqual(r["matched_fraction"], .6)
        self.assertEqual(r["matched_streaks"], 2)
        self.assertEqual(r["longest_streak"], 2)

    def test_no_identification(self):
        r = summarize(rows(["NOT_EVALUATED"]))
        self.assertIsNone(r["first_s"])
        self.assertIsNone(r["matched_fraction"])
        self.assertEqual(r["longest_streak"], 0)
        self.assertEqual(summarize(rows(["BELOW_THRESHOLD"]))["matched_fraction"], 0)
