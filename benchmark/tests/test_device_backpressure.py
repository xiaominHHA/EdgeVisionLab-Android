import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from device_backpressure import summarize, stats


class BackpressureTest(unittest.TestCase):
    def setUp(self):
        self.data = dict(mode="FIFO", callbacks=3, busy=0, skipped=0,
                         resources=[dict(at=i, pssKiB=4096, cpu=110, thermal=0) for i in (0, 10)],
                         frames=[[0, 10, 10, 80, 1, True], [20, 25, 80, 150, 1, False],
                                 [45, 50, 150, 230, 0, False]])

    def test_backlog_and_drain(self):
        result = summarize(self.data, 100)
        self.assertEqual(result["queue_peak"], 2)
        self.assertEqual(result["drain_ms"], 130/1e6)
        self.assertEqual(result["fps"], 1e7)
        self.assertEqual(result["edgeface"], 1)
        self.assertEqual(result["pad"], 2)
        self.assertEqual(stats([2, 1, 8])["p95"], 8)

    def test_reject_broken_counters_and_overlap(self):
        with self.assertRaises(ValueError):
            summarize(dict(self.data, callbacks=4), 100)
        with self.assertRaises(ValueError):
            summarize(dict(self.data, mode="FIXED"), 100)
        with self.assertRaises(ValueError):
            summarize(dict(self.data, busy=1, callbacks=4), 100)

    def test_adaptive_distinguishes_skip_from_busy(self):
        data = dict(self.data, frames=self.data["frames"][:1], mode="ADAPTIVE", skipped=1, busy=1)
        result = summarize(data, 100)
        self.assertEqual(result["busy"], 1)
        self.assertEqual(result["skipped"], 1)
        self.assertAlmostEqual(result["omitted_pct"], 200/3)
