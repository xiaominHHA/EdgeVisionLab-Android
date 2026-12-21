from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from analyze_display_trace import match_draws, summarize_timeline


class TraceTests(unittest.TestCase):
    def test_draws_require_consistent_request_time_and_optional_capture_clock(self):
        frames = {7: (100, 150, 10), 8: (200, 230, None)}
        marker = dict(request_id="7", callback_ns="60", finish_ns="10", capture_ns="70", ts="159", dur="3")
        stale = dict(request_id="8", callback_ns="40", finish_ns="10", capture_ns="[NULL]", ts="300", dur="3")
        self.assertEqual(match_draws(frames, [marker, stale]), {
            7: dict(drawn_at_ns=160, callback_ns=60, finish_ns=10, capture_ns=70),
        })
        self.assertEqual(match_draws(frames, [dict(marker, capture_ns="69")]), {})
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            match_draws(frames, [marker, marker])

    def test_timeline_deduplicates_surface_tokens_and_preserves_multiple_reasons(self):
        rows = [
            dict(upid="1", token="2", jank_type="App Deadline Missed", present_type="Late Present"),
            dict(upid="1", token="2", jank_type="App Deadline Missed, Buffer Stuffing", present_type="Late Present"),
            dict(upid="1", token="3", jank_type="None", present_type="On-time Present"),
        ]
        self.assertEqual(summarize_timeline(rows), {
            "surface_frames": 2, "frames_with_jank_reason": 1,
            "jank_reasons": {"App Deadline Missed": 1, "Buffer Stuffing": 1},
            "present_types": {"Late Present": 1, "On-time Present": 1},
        })
