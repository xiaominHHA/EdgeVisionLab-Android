from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'scripts'))
from replay_backpressure import replay


class ReplayTest(unittest.TestCase):
    def test_completion_at_arrival_reuses_slot(self):
        for drop in (False, True):
            result = replay(4, 40, [10], drop)
            self.assertEqual(result['completed_in_window'], 4)
            self.assertEqual(result['peak_waiting'], 0)

    def test_overload_and_drain(self):
        fifo = replay(4, 40_000_000, [20_000_000], False)
        self.assertEqual(fifo['peak_waiting'], 2)
        self.assertEqual(fifo['wait_ms']['mean'], 15)
        self.assertEqual(fifo['response_ms']['p95'], 50)
        self.assertEqual(fifo['drain_ms'], 40)
        self.assertEqual(fifo['completed_in_window'], 2)
        limited = replay(4, 40_000_000, [20_000_000], True)
        self.assertEqual(limited['dropped'], 2)
        self.assertEqual(limited['drain_ms'], 0)
        self.assertEqual(limited['response_ms']['p95'], 20)
