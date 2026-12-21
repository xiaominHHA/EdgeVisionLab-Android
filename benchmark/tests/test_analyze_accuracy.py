from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
from analyze_accuracy import classify, score


def run(key, scenario, identity=None, reject=None, backend="local"):
    return {
        "run_id": key,
        "configuration": {
            "scenario_id": scenario, "capture_kind": "timed", "backend_mode": backend,
            "model_version": "/".join(["a" * 64, "b" * 64, "c" * 64]), "ort_runtime_version": "1.24.3",
        },
        "samples": 20, "counters": {"failed_frames": 0, "submitted_frames": 20},
        "diagnostic_counts": {
            "identity_status": {identity: 1} if identity else {},
            "reject_reason": {reject: 1} if reject else {},
        },
    }


class AccuracyTests(unittest.TestCase):
    def test_scores_presentation_types_and_keeps_inconclusive_trials(self):
        runs = [
            run("print1", "photo_replay", identity="MATCHED", reject="PAD_REJECTED"),
            run("print2", "photo_replay", reject="PAD_REJECTED"),
            run("screen", "photo_replay", reject="NO_FACE"),
            run("live", "live_face", reject="PAD_REJECTED"),
        ]
        labels = {key: (kind, "na", "na") for key, kind in [
            ("print1", "printed_photo"), ("print2", "printed_photo"),
            ("screen", "screen_photo"), ("live", "live")]}
        result = score(runs, labels)["configurations"][0]["results"]
        self.assertEqual(result["apcer_by_attack"]["printed_photo"], {"errors": 1, "trials": 2, "rate": .5})
        self.assertEqual(result["pad_by_presentation"]["screen_photo"], {"inconclusive": 1})
        self.assertIsNone(result["apcer_by_attack"]["screen_photo"]["rate"])
        self.assertEqual(result["bpcer"]["rate"], 1)

    def test_recognition_separates_wrong_acceptance_and_missing_evidence(self):
        runs = [
            run("genuine", "live_face", identity="MATCHED"),
            run("impostor", "live_face", identity="MATCHED"),
            run("missing", "live_face", identity="STORE_ERROR"),
        ]
        labels = {"genuine": ("live", "enrolled", "correct_and_wrong"),
                  "impostor": ("live", "unenrolled", "wrong"),
                  "missing": ("live", "unenrolled", "none")}
        result = score(runs, labels)["configurations"][0]["results"]
        self.assertEqual(result["recognition_wrong_identity"]["rate"], 1)
        self.assertEqual(result["recognition_no_correct_match"]["rate"], 0)
        self.assertEqual(result["recognition_false_accept"], {"errors": 1, "trials": 1, "rate": 1})
        self.assertEqual(result["recognition_by_identity"]["unenrolled"]["inconclusive"], 1)

    def test_rejects_mismatched_labels_and_unfinalized_data(self):
        row = run("a", "live_face", identity="MATCHED")
        with self.assertRaisesRegex(ValueError, "scenario"):
            classify(row, ("printed_photo", "na", "na"))
        with self.assertRaisesRegex(ValueError, "anonymous MATCHED"):
            classify(row, ("live", "enrolled", "none"))
        with self.assertRaisesRegex(ValueError, "sets differ"):
            score([row], {})
        row.pop("counters")
        with self.assertRaisesRegex(ValueError, "finalized totals"):
            classify(row, ("live", "enrolled", "correct"))

    def test_does_not_pool_backends(self):
        runs = [run("a", "live_face", reject="PAD_REJECTED"),
                run("b", "live_face", identity="BELOW_THRESHOLD", backend="remote")]
        labels = {key: ("live", "na", "na") for key in ("a", "b")}
        report = score(runs, labels)
        self.assertEqual([group["results"]["bpcer"]["rate"] for group in report["configurations"]], [1, 0])

    def test_incomplete_capture_does_not_count_as_rejection(self):
        row = run("a", "photo_replay", reject="PAD_REJECTED")
        row["counters"]["submitted_frames"] = 21
        result = classify(row, ("printed_photo", "na", "na"))
        self.assertEqual(result["missing_submitted_frames"], 1)
        self.assertEqual(result["pad"], "inconclusive")
