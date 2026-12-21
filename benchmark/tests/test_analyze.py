import csv
import importlib.util
import subprocess
import sys
from pathlib import Path
from tempfile import gettempdir
from uuid import uuid4
import unittest

spec = importlib.util.spec_from_file_location("analysis", Path(__file__).parents[1] / "scripts/analyze.py")
analysis = importlib.util.module_from_spec(spec)
spec.loader.exec_module(analysis)


class BenchmarkTests(unittest.TestCase):
    def setUp(self):
        self.csv = Path(gettempdir()) / f"edgevision-unit-{uuid4().hex}.csv"
        self.addCleanup(self.csv.unlink, missing_ok=True)

    def write(self, rows, optional=()):
        with self.csv.open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, sorted(analysis.REQUIRED | set(optional)))
            writer.writeheader()
            writer.writerows(rows)

    def frame(self, run="a", index=1, **updates):
        return dict(dict(run_id=run, timestamp="2026-01-01T00:00:00Z", device_model="Unit <fixture>",
                         android_api=36, backend_mode="local", ort_threads=2, semaphore_permits=1,
                         model_version="fixture", input_resolution="640x640", request_id=index,
                         accepted_ns=100 * index, started_ns=100 * index + 10, finished_ns=120 * index,
                         detection_latency_ns=5, pad_latency_ns="", recognition_latency_ns="", ipc_latency_ns="",
                         end_to_end_latency_ns=20 * index, processed_frames=index, dropped_frames=index-1,
                         thermal_status=""), **updates)

    def test_two_runs_and_nearest_rank(self):
        self.write([self.frame(), self.frame(index=2), self.frame(run="b")])
        report = analysis.analyze([self.csv])
        first, second = report["runs"]
        self.assertEqual(first["end_to_end"], {"mean_ns": 30, "p50_ns": 20, "p95_ns": 40, "p99_ns": 40})
        self.assertAlmostEqual(first["fps"], 2e9 / 140)
        self.assertAlmostEqual(first["drop_rate"], 1/3)
        self.assertEqual(second["samples"], 1)
        group, = report["configurations"]
        self.assertEqual(group["mean_of_run_p95_ns"], 30)
        self.assertIn("Unit &lt;fixture&gt;", analysis.chart([group]))

    def write_totals(self, path, run, **counts):
        row = self.frame(run, backend_mode="remote")
        fields = ("run_id", "timestamp", *analysis.CONFIG, "ort_runtime_version", *analysis.COUNTERS)
        row.update(ort_runtime_version="1.24.3", **dict.fromkeys(analysis.COUNTERS, 0))
        row.update(counts)
        self.addCleanup(path.unlink, missing_ok=True)
        with path.open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, fields, extrasaction="ignore")
            writer.writeheader()
            writer.writerow(row)

    def test_session_totals_include_drops_outside_measured_window(self):
        self.write([self.frame(backend_mode="remote", ort_runtime_version="1.24.3", frame_outcome="TIMEOUT")],
                   ("ort_runtime_version", "frame_outcome"))
        self.write_totals(self.csv.with_suffix(".totals.csv"), "a", camera_callbacks=9,
                          submitted_frames=1, failed_frames=1, dropped_frames=8)
        run, = analysis.analyze([self.csv])["runs"]
        self.assertEqual(run["drop_rate"], 0)
        self.assertAlmostEqual(run["session_drop_rate"], 8/9)
        self.assertEqual(run["sample_outcomes"], {"TIMEOUT": 1})
        self.assertEqual(run["success_rate"], 0)

    def test_resource_sidecar_and_optional_io_stages(self):
        self.write([self.frame(camera_copy_ns=7, worker_queue_ns=2)], analysis.IO_STAGES)
        sidecar = self.csv.with_suffix(".resources.csv")
        self.addCleanup(sidecar.unlink, missing_ok=True)
        with sidecar.open("w", newline="", encoding="utf-8") as stream:
            writer = csv.writer(stream)
            writer.writerow(analysis.RESOURCE_FIELDS)
            writer.writerow(["a", 110, "main", 15, "", 36.5, 11])
        run, = analysis.analyze([self.csv])["runs"]
        self.assertEqual(run["stages"]["camera_copy_ns"]["p50_ns"], 7)
        self.assertEqual(run["stages"]["worker_queue_ns"]["p95_ns"], 2)
        self.assertEqual(run["resources"], [
            dict(sampled_ns=110, role="main", pid=15, cpu_percent=None, pss_mb=36.5, thread_count=11)])
        with sidecar.open("a", newline="", encoding="utf-8") as stream:
            csv.writer(stream).writerow(["a", 121, "main", 15, "", "", ""])
        with self.assertRaisesRegex(ValueError, "resource samples disagree"):
            analysis.analyze([self.csv, sidecar])

    def test_zero_sample_run_is_retained_without_fake_latency(self):
        self.write_totals(self.csv, "a", camera_callbacks=10, skipped_frames=10)
        report = analysis.analyze([self.csv])
        run, = report["runs"]
        self.assertEqual(run["samples"], 0)
        self.assertEqual(run["counters"]["skipped_frames"], 10)
        self.assertIsNone(run["end_to_end"]["p95_ns"])
        self.assertIn("No measured data", analysis.chart(report["configurations"]))

    def test_profiles_with_identical_legacy_fields_are_grouped_separately(self):
        self.write([self.frame(profile="baseline"), self.frame(run="b", profile="alternate")], ("profile",))
        groups = analysis.analyze([self.csv])["configurations"]
        self.assertEqual([g["configuration"]["profile"] for g in groups], ["baseline", "alternate"])

    def test_manifest_matches_run_and_separates_scenarios(self):
        self.write([self.frame(), self.frame(run="b")])
        manifest = self.csv.with_suffix(".manifest.csv")
        self.addCleanup(manifest.unlink, missing_ok=True)
        with manifest.open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, analysis.MANIFEST_FIELDS)
            writer.writeheader()
            for run, scenario in (("a", "live_face"), ("b", "photo_replay")):
                writer.writerow(dict(run_id=run, csv_filename=self.csv.name, backend_mode="local",
                                     scenario=scenario))
        report = analysis.analyze([self.csv], manifest=manifest)
        self.assertEqual(len(report["configurations"]), 2)
        self.assertEqual(report["runs"][0]["experiment"]["scenario"], "live_face")
        self.assertNotIn("illuminance_lux", report["runs"][0]["experiment"])
        self.assertIsNone(report["runs"][0]["success_rate"])
        self.assertEqual(analysis.distribution(range(1, 101))["p99_ns"], 99)
        self.assertEqual(analysis.distribution(range(1, 101))["p95_ns"], 95)

    def test_diagnostic_counts_exclude_blanks_and_pool_within_configuration(self):
        self.write([
            self.frame(pad_label="1", identity_status="MATCHED", reject_reason=""),
            self.frame(index=2, pad_label="0", identity_status="", reject_reason="PAD_REJECTED"),
            self.frame(run="b", pad_label="1", identity_status="NOT_EVALUATED", reject_reason="PAD_PENDING"),
        ], analysis.DIAGNOSTICS)
        report = analysis.analyze([self.csv])
        first = report["runs"][0]["diagnostic_counts"]
        self.assertEqual(first, {"pad_label": {"1": 1, "0": 1}, "identity_status": {"MATCHED": 1},
                                 "reject_reason": {"PAD_REJECTED": 1}})
        group, = report["configurations"]
        self.assertEqual(group["diagnostic_counts"]["pad_label"], {"1": 2, "0": 1})
        self.assertEqual(group["diagnostic_counts"]["reject_reason"], {"PAD_REJECTED": 1, "PAD_PENDING": 1})

    def test_manifest_checks_csv_scenario_only_when_present(self):
        manifest = self.csv.with_suffix(".manifest.csv")
        self.addCleanup(manifest.unlink, missing_ok=True)
        with manifest.open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, analysis.MANIFEST_FIELDS)
            writer.writeheader()
            writer.writerow(dict(run_id="a", csv_filename=self.csv.name, backend_mode="local", scenario="live_face"))
        for scenario in ("live_face", ""):
            self.write([self.frame(scenario_id=scenario)], ("scenario_id",))
            run, = analysis.analyze([self.csv], manifest=manifest)["runs"]
            self.assertEqual(run["experiment"]["scenario"], "live_face")
            self.assertEqual(run["diagnostic_counts"], {})
        self.write([self.frame(scenario_id="video_replay")], ("scenario_id",))
        with self.assertRaisesRegex(ValueError, "CSV scenario_id conflicts with manifest scenario"):
            analysis.analyze([self.csv], manifest=manifest)

    def test_report_output_cannot_overwrite_input(self):
        self.write([self.frame()])
        original = self.csv.read_bytes()
        result = subprocess.run([sys.executable, spec.origin, str(self.csv), "--output", str(self.csv)],
                                capture_output=True)
        self.assertEqual(result.returncode, 2)
        self.assertEqual(self.csv.read_bytes(), original)

    def test_optional_scrfd_timings_are_reported_without_requiring_them(self):
        self.write([self.frame()])
        run, = analysis.analyze([self.csv])["runs"]
        self.assertIsNone(run["stages"]["scrfd_ort_ns"]["p50_ns"])

        with self.csv.open("w", newline="", encoding="utf-8") as stream:
            writer = csv.DictWriter(stream, sorted(analysis.REQUIRED | set(analysis.SCRFD_STAGES)))
            writer.writeheader()
            writer.writerow(self.frame(scrfd_preprocess_ns=7, scrfd_ort_ns=19,
                                       scrfd_output_copy_ns=3, scrfd_postprocess_ns=2))
        run, = analysis.analyze([self.csv])["runs"]
        self.assertEqual(run["stages"]["scrfd_ort_ns"]["p50_ns"], 19)
        self.assertEqual(run["stages"]["scrfd_output_copy_ns"]["p95_ns"], 3)

    def test_empty_input(self):
        self.write([])
        self.assertEqual(analysis.analyze([self.csv]), {"runs": [], "configurations": []})
        self.assertIn("No measured data", analysis.chart([]))

    def test_rejects_bad_timing(self):
        self.write([self.frame(end_to_end_latency_ns=90)])
        with self.assertRaisesRegex(ValueError, "Inconsistent frame timing"):
            analysis.analyze([self.csv])

    def test_rejects_mixed_configurations(self):
        self.write([self.frame(), self.frame(index=2, ort_threads=4)])
        with self.assertRaisesRegex(ValueError, "Configuration changed"):
            analysis.analyze([self.csv])

    def test_rejects_incomplete_csv_schema(self):
        self.csv.write_text("run_id,timestamp\na,now\n")
        with self.assertRaisesRegex(ValueError, "missing"):
            analysis.analyze([self.csv])

    def test_legacy_csv_retains_explicit_observation_window(self):
        self.csv.write_text("request_id,accepted_ns,started_ns,finished_ns,ipc_round_trip_ns\n1,10,20,30,2\n")
        metrics = analysis.analyze(self.csv, 100_000_000, 1)
        self.assertEqual(metrics["p50_ns"], 20)
        self.assertEqual(metrics["ipc_p95_ns"], 2)
        self.assertEqual(metrics["fps"], 10)
        self.assertEqual(metrics["drop_rate"], 0.5)
