"""Analyze measured EdgeVisionLab CSV files and optionally render a comparison SVG."""
import argparse
from collections import Counter
import csv
from datetime import datetime
import html
import json
import math
from pathlib import Path
from statistics import mean

CONFIG = ("device_model", "android_api", "backend_mode", "ort_threads",
          "semaphore_permits", "model_version", "input_resolution")
OPTIONAL_CONFIG = ("ort_runtime_version", "profile", "ort_inter_op_threads", "binder_timeout_ms", "service_queue_capacity",
                   "scenario_id", "camera_backpressure", "capture_kind")
COUNTERS = ("camera_callbacks", "submitted_frames", "successful_frames", "failed_frames",
            "dropped_frames", "skipped_frames", "conversion_failed_frames")
MANIFEST_FIELDS = ("run_id", "csv_filename", "backend_mode", "scenario", "repetition",
                   "lighting_condition", "illuminance_lux", "subject_distance_cm",
                   "screen_distance_cm", "screen_brightness_percent", "start_time",
                   "duration_seconds", "ort_threads", "model_version", "notes")
EXPERIMENT_CONTROLS = ("scenario", "lighting_condition", "illuminance_lux", "subject_distance_cm",
                       "screen_distance_cm", "screen_brightness_percent")
MANIFEST_OPTIONAL_FIELDS = ("device_model", "ort_runtime_version")
SCENARIOS = {"live_face", "photo_replay", "video_replay", "multi_face"}
STAGES = ("detection_latency_ns", "pad_latency_ns", "recognition_latency_ns", "ipc_latency_ns")
SCRFD_STAGES = ("scrfd_preprocess_ns", "scrfd_ort_ns", "scrfd_output_copy_ns", "scrfd_postprocess_ns")
IO_STAGES = ("camera_copy_ns", "worker_queue_ns", "camera_callback_age_ns")
RESOURCE_FIELDS = ("run_id", "sampled_ns", "role", "pid", "cpu_percent", "pss_mb", "thread_count")
DIAGNOSTICS = ("pad_label", "identity_status", "reject_reason")
TIMES = ("accepted_ns", "started_ns", "finished_ns")
REQUIRED = set(CONFIG + STAGES + TIMES + ("run_id", "timestamp", "request_id",
    "end_to_end_latency_ns", "processed_frames", "dropped_frames", "thermal_status"))


def percentile(values, quantile):
    return sorted(values)[math.ceil(len(values) * quantile) - 1] if values else None


def distribution(values):
    return {"mean_ns": mean(values) if values else None,
            "p50_ns": percentile(values, 0.5), "p95_ns": percentile(values, 0.95),
            "p99_ns": percentile(values, 0.99)}


def integer(row, key, optional=False):
    value = row[key]
    if value is None:
        raise ValueError(f"Missing {key}")
    if value == "" and optional:
        return None
    number = int(value)
    if number < 0:
        raise ValueError(f"{key} must be nonnegative")
    return number


def configuration(row):
    return tuple(row[field] for field in CONFIG) + tuple(row.get(field) or "" for field in OPTIONAL_CONFIG)


def config_record(config):
    return {field: value for field, value in zip(CONFIG + OPTIONAL_CONFIG, config) if value != ""}


def read_runs(paths):
    runs = {}
    totals = {}
    resources = {}
    paths = list(dict.fromkeys(Path(path).resolve() for path in paths))
    for path in tuple(paths):
        basename = path.name.removesuffix(".csv").removesuffix(".totals").removesuffix(".resources")
        for suffix in (".totals.csv", ".resources.csv"):
            companion = path.with_name(basename + suffix)
            if companion not in paths and companion.is_file():
                paths.append(companion)
    for path in paths:
        with path.open(newline="", encoding="utf-8-sig") as source:
            reader = csv.DictReader(source)
            fields = set(reader.fieldnames or ())
            if path.name.endswith(".resources.csv"):
                read_resources(reader, path, resources)
                continue
            is_totals = "camera_callbacks" in fields
            required = set(CONFIG + COUNTERS + ("run_id", "timestamp", "ort_runtime_version")) if is_totals else REQUIRED
            missing = required - fields
            if missing:
                raise ValueError(f"{path.name}: missing {', '.join(sorted(missing))}")
            for line, row in enumerate(reader, 2):
                try:
                    if None in row or any(value is None for value in row.values()):
                        raise ValueError("Wrong number of CSV fields")
                    key = row["run_id"].strip()
                    if not key or any(not row[field].strip() for field in CONFIG):
                        raise ValueError("Missing run ID or configuration")
                    stamp = datetime.fromisoformat(row["timestamp"])
                    if stamp.tzinfo is None:
                        raise ValueError("Timestamp needs a timezone")
                    if any(integer(row, field) == 0 for field in ("android_api", "ort_threads", "semaphore_permits")):
                        raise ValueError("Android API, thread count and permits must be positive")
                    for field in ("ort_inter_op_threads", "binder_timeout_ms", "service_queue_capacity"):
                        if row.get(field):
                            value = integer(row, field)
                            if value == 0 and field != "ort_inter_op_threads":
                                raise ValueError(f"{field} must be positive")
                    config = configuration(row)
                    if is_totals:
                        if key in totals:
                            raise ValueError("Duplicate run totals")
                        counts = {field: integer(row, field) for field in COUNTERS}
                        if (counts["camera_callbacks"] != sum(counts[field] for field in
                                ("submitted_frames", "dropped_frames", "skipped_frames", "conversion_failed_frames"))
                                or counts["submitted_frames"] != counts["successful_frames"] + counts["failed_frames"]):
                            raise ValueError("Inconsistent run counters")
                        totals[key] = (config, counts, path.name)
                        continue
                    accepted, started, finished = (integer(row, field) for field in TIMES)
                    latency = integer(row, "end_to_end_latency_ns")
                    if not accepted <= started <= finished or latency != finished - accepted:
                        raise ValueError("Inconsistent frame timing")
                    samples = runs.setdefault(key, [])
                    processed = integer(row, "processed_frames")
                    dropped = integer(row, "dropped_frames")
                    request = integer(row, "request_id")
                    thermal = integer(row, "thermal_status", optional=True)
                    if thermal is not None and thermal > 6:
                        raise ValueError("Thermal status outside Android enum")
                    if processed != len(samples) + 1:
                        raise ValueError("Unexpected processed frame sequence")
                    if samples and (samples[-1]["config"] != config or samples[-1]["dropped"] > dropped
                                    or samples[-1]["request"] >= request or samples[-1]["finished"] > finished):
                        raise ValueError("Configuration changed or frame counters regressed")
                    samples.append(dict(config=config, filename=path.name, accepted=accepted, finished=finished, latency=latency,
                                        dropped=dropped, request=request, thermal=thermal, outcome=row.get("frame_outcome"),
                                        diagnostics={field: row[field] for field in DIAGNOSTICS if row.get(field)},
                                        stages={field: integer(row, field, optional=True) if field in row else None
                                                for field in STAGES + SCRFD_STAGES + IO_STAGES}))
                except (KeyError, TypeError, ValueError) as error:
                    raise ValueError(f"{path.name}:{line}: {error}") from error
    return runs, totals, resources


def read_resources(reader, path, resources):
    if not set(RESOURCE_FIELDS).issubset(reader.fieldnames or ()):
        raise ValueError(f"{path.name}: missing resource fields")
    for line, row in enumerate(reader, 2):
        try:
            if None in row or any(value is None for value in row.values()):
                raise ValueError("Wrong number of resource fields")
            run_id = row["run_id"].strip()
            role = row["role"]
            pid = integer(row, "pid")
            if not run_id or role not in {"main", "worker"} or pid == 0:
                raise ValueError("Invalid resource run ID, role or PID")
            point = {"sampled_ns": integer(row, "sampled_ns"), "role": role, "pid": pid,
                     "thread_count": integer(row, "thread_count", optional=True)}
            for field in ("cpu_percent", "pss_mb"):
                value = float(row[field]) if row[field] else None
                if value is not None and (not math.isfinite(value) or value < 0):
                    raise ValueError(f"Invalid {field}")
                point[field] = value
            entry = resources.setdefault(run_id, {})
            key = point["sampled_ns"], role
            if key in entry:
                raise ValueError("Duplicate resource sample")
            entry[key] = point
        except (TypeError, ValueError) as error:
            raise ValueError(f"{path.name}:{line}: {error}") from error


def analyze_legacy(path, elapsed_ns, dropped):
    """Support first-stage CSVs with their externally recorded run window and drop count."""
    if elapsed_ns < 0 or dropped < 0:
        raise ValueError("Elapsed time and drop count must be nonnegative")
    latencies, ipc = [], []
    with path.open(newline="", encoding="utf-8-sig") as source:
        reader = csv.DictReader(source)
        if not set((*TIMES, "ipc_round_trip_ns")).issubset(reader.fieldnames or ()):
            raise ValueError(f"{path.name}: missing legacy frame fields")
        for row in reader:
            accepted, started, finished = (integer(row, field) for field in TIMES)
            if not accepted <= started <= finished:
                raise ValueError("Inconsistent frame timing")
            latencies.append(finished - accepted)
            value = integer(row, "ipc_round_trip_ns", optional=True)
            if value is not None:
                ipc.append(value)
    count = len(latencies)
    return dict(samples=count, **distribution(latencies), fps=count * 1e9 / elapsed_ns if elapsed_ns else None,
                drop_rate=dropped / (count + dropped) if count + dropped else None, ipc_p95_ns=percentile(ipc, 0.95), ipc_p99_ns=percentile(ipc, 0.99))


def read_manifest(path):
    entries = {}
    with path.open(newline="", encoding="utf-8-sig") as source:
        reader = csv.DictReader(source)
        missing = set(MANIFEST_FIELDS) - set(reader.fieldnames or ())
        if missing:
            raise ValueError(f"{path.name}: missing {', '.join(sorted(missing))}")
        for line, row in enumerate(reader, 2):
            if None in row or any(value is None for value in row.values()):
                raise ValueError(f"{path.name}:{line}: wrong number of fields")
            row = {key: row[key].strip() for key in MANIFEST_FIELDS + MANIFEST_OPTIONAL_FIELDS
                   if row.get(key) and row[key].strip()}
            run_id = row.get("run_id")
            if (not run_id or run_id in entries or not row.get("csv_filename")
                    or row.get("backend_mode") not in {"local", "remote"}
                    or row.get("scenario") not in SCENARIOS):
                raise ValueError(f"{path.name}:{line}: invalid or duplicate run identity, mode or scenario")
            entries[run_id] = row
    return entries


def analyze(paths, elapsed_ns=None, dropped=None, manifest=None):
    if elapsed_ns is not None or dropped is not None:
        if elapsed_ns is None or dropped is None:
            raise ValueError("Legacy mode requires both elapsed time and drop count")
        if manifest is not None:
            raise ValueError("Frame-only legacy CSVs have no run ID for manifest matching")
        return analyze_legacy(paths, elapsed_ns, dropped)
    results = []
    groups = {}
    runs, totals, resources = read_runs(paths)
    if resources.keys() - runs.keys():
        raise ValueError("Resource samples require their matching frame CSV")
    metadata = read_manifest(manifest) if manifest is not None else {}
    for run_id in dict.fromkeys([*runs, *totals]):
        rows = runs.get(run_id, [])
        config, counts, totals_filename = totals[run_id] if run_id in totals else (rows[0]["config"], None, None)
        filenames = {row["filename"] for row in rows}
        if totals_filename:
            filenames.add(totals_filename)
        elapsed = rows[-1]["finished"] - rows[0]["accepted"] if rows else None
        dropped = rows[-1]["dropped"] if rows else 0
        if counts is not None and rows and (config != rows[0]["config"]
                or counts["submitted_frames"] < len(rows) or counts["dropped_frames"] < dropped):
            raise ValueError(f"{run_id}: Run totals disagree with frame data")
        config_values = config_record(config)
        experiment = metadata.get(run_id)
        if experiment is not None:
            if experiment["csv_filename"] not in filenames:
                raise ValueError(f"{run_id}: Manifest filename does not match source CSV")
            if config_values.get("scenario_id") and config_values["scenario_id"] != experiment["scenario"]:
                raise ValueError(f"{run_id}: CSV scenario_id conflicts with manifest scenario")
            for field in ("backend_mode", "ort_threads", "model_version", "device_model", "ort_runtime_version"):
                value = experiment.get(field)
                if value and field in config_values and value != config_values[field]:
                    raise ValueError(f"{run_id}: Manifest conflicts with CSV field {field}")
                if value:
                    config_values.setdefault(field, value)
        controls = {field: experiment[field] for field in EXPERIMENT_CONTROLS
                    if experiment is not None and field in experiment}
        outcomes = {}
        for row in rows:
            if row["outcome"]:
                outcomes[row["outcome"]] = outcomes.get(row["outcome"], 0) + 1
        result = dict(run_id=run_id, configuration=config_values, csv_filenames=sorted(filenames), samples=len(rows),
                      dropped=dropped, elapsed_ns=elapsed, fps=len(rows) * 1e9 / elapsed if elapsed else None,
                      drop_rate=dropped / (len(rows) + dropped) if rows else None,
                      max_thermal_status=max((r["thermal"] for r in rows if r["thermal"] is not None), default=None),
                      end_to_end=distribution([r["latency"] for r in rows]),
                      stages={stage: distribution([r["stages"][stage] for r in rows if r["stages"][stage] is not None])
                                        for stage in STAGES + SCRFD_STAGES + IO_STAGES})
        if run_id in resources:
            points = [point for _, point in sorted(resources[run_id].items())]
            if any(not rows[0]["accepted"] <= point["sampled_ns"] <= rows[-1]["finished"]
                   or (config_values["backend_mode"] == "local" and point["role"] == "worker")
                   for point in points):
                raise ValueError(f"{run_id}: resource samples disagree with the frame window or backend")
            result["resources"] = points
        if experiment is not None:
            result["experiment"] = experiment
        result["success_rate"] = None
        if outcomes:
            result["sample_outcomes"] = outcomes
        counts_by_field = {field: Counter(row["diagnostics"][field] for row in rows if field in row["diagnostics"])
                           for field in DIAGNOSTICS}
        result["diagnostic_counts"] = {field: dict(counts) for field, counts in counts_by_field.items() if counts}
        if counts is not None:
            result["counters"] = counts
            submitted = counts["submitted_frames"]
            result["success_rate"] = counts["successful_frames"] / submitted if submitted else None
            callbacks = counts["camera_callbacks"]
            result["session_drop_rate"] = counts["dropped_frames"] / callbacks if callbacks else None
        results.append(result)
        groups.setdefault((tuple(sorted(config_values.items())), tuple(controls.items())), []).append(result)

    def average(values):
        available = [value for value in values if value is not None]
        return mean(available) if available else None

    summaries = []
    for (config, controls), trials in groups.items():
        diagnostics = {}
        for field in DIAGNOSTICS:
            combined = Counter()
            for trial in trials:
                combined.update(trial["diagnostic_counts"].get(field, {}))
            if combined:
                diagnostics[field] = dict(combined)
        summaries.append(dict(diagnostic_counts=diagnostics, configuration=dict(config), experiment_controls=dict(controls), runs=len(trials),
                              mean_of_run_mean_ns=average(r["end_to_end"]["mean_ns"] for r in trials),
                              mean_of_run_p50_ns=average(r["end_to_end"]["p50_ns"] for r in trials),
                              mean_of_run_p95_ns=average(r["end_to_end"]["p95_ns"] for r in trials),
                              mean_of_run_p99_ns=average(r["end_to_end"]["p99_ns"] for r in trials),
                              mean_success_rate=average(r["success_rate"] for r in trials),
                              mean_fps=average(r["fps"] for r in trials),
                              mean_drop_rate=average(r["drop_rate"] for r in trials),
                              mean_session_drop_rate=average(r.get("session_drop_rate") for r in trials)))
    return {"runs": results, "configurations": summaries}


def chart(groups):
    groups = [group for group in groups if group["mean_of_run_p95_ns"] is not None]
    height = 42 + 36 * max(1, len(groups))
    maximum = max((g["mean_of_run_p95_ns"] for g in groups), default=1) or 1
    rows = [f'<svg xmlns="http://www.w3.org/2000/svg" width="920" height="{height}" viewBox="0 0 920 {height}">',
            '<rect width="100%" height="100%" fill="white"/>',
            '<text x="12" y="23" font-family="sans-serif">Mean of run P95 end-to-end latency (ms)</text>']
    if not groups:
        rows.append('<text x="12" y="53" font-family="sans-serif">No measured data</text>')
    for number, group in enumerate(groups, 1):
        config = group["configuration"]
        scenario = group.get("experiment_controls", {}).get("scenario")
        context = f"{scenario}, " if scenario else ""
        label = html.escape(f'{number}. {config["device_model"]}, API {config["android_api"]}, '
                            f'{config["backend_mode"]}, {context}{config.get("profile", "")} {config["ort_threads"]}T/'
                            f'{config["semaphore_permits"]}P, {config["input_resolution"]} (n={group["runs"]})')
        y = 35 + (number - 1) * 36
        value = group["mean_of_run_p95_ns"]
        rows.extend([f'<text x="12" y="{y+15}" font-family="sans-serif" font-size="12">{label}</text>',
                     f'<rect x="445" y="{y}" width="{value/maximum*390:.2f}" height="20" fill="#267076"/>',
                     f'<text x="845" y="{y+15}" font-family="sans-serif" font-size="12">{value/1e6:.2f}</text>'])
    return "\n".join([*rows, "</svg>"])


def interactive_report(result, path):
    try:
        from plotly import graph_objects as go
        from plotly.subplots import make_subplots
    except ImportError as error:
        raise ValueError("--html requires the optional Plotly package") from error

    figure = make_subplots(rows=4, cols=1, vertical_spacing=.08, subplot_titles=(
        "Decision latency by run", "Process CPU", "Process PSS", "Process threads"))
    measured = [run for run in result["runs"] if run["end_to_end"]["p95_ns"] is not None]
    labels = [f'{html.escape(run["configuration"]["backend_mode"])} · {html.escape(run["run_id"])}'
              for run in measured]
    for quantile in ("p50", "p95"):
        figure.add_bar(x=labels, y=[run["end_to_end"][f"{quantile}_ns"] / 1e6 for run in measured],
                       name=quantile.upper(), row=1, col=1)
    metrics = (("cpu_percent", "% of one core"), ("pss_mb", "MiB"), ("thread_count", "Threads"))
    for run in result["runs"]:
        points = run.get("resources", [])
        if not points:
            continue
        origin = points[0]["sampled_ns"]
        for role, pid in sorted({(point["role"], point["pid"]) for point in points}):
            series = [point for point in points if (point["role"], point["pid"]) == (role, pid)]
            name = f'{html.escape(run["run_id"])} · {role} · PID {pid}'
            elapsed = [(point["sampled_ns"] - origin) / 1e9 for point in series]
            for row, (field, _) in enumerate(metrics, 2):
                figure.add_scatter(x=elapsed, y=[point[field] for point in series], mode="lines+markers",
                                   name=name, legendgroup=name, showlegend=row == 2, row=row, col=1)
    figure.update_yaxes(title_text="ms", row=1, col=1)
    for row, (_, unit) in enumerate(metrics, 2):
        figure.update_yaxes(title_text=unit, row=row, col=1)
        figure.update_xaxes(title_text="Seconds since first resource sample of the run", row=row, col=1)
    figure.update_layout(height=1200, barmode="group", title="EdgeVisionLab benchmark")
    license_text = Path(__file__).with_name("PLOTLY_JS_LICENSE.txt").read_text(encoding="utf-8")
    document = figure.to_html(full_html=True, include_plotlyjs=True)
    with path.open("x", encoding="utf-8") as output:
        output.write(document.replace("<head>", f"<head>\n<!-- Plotly.js\n{license_text}\n-->\n", 1))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", nargs="+", type=Path)
    parser.add_argument("--chart", type=Path)
    parser.add_argument("--html", type=Path, help="New standalone interactive report (requires Plotly)")
    parser.add_argument("--manifest", type=Path, help="Experiment metadata keyed by run_id")
    parser.add_argument("--output", type=Path, help="New JSON report file (defaults to stdout)")
    parser.add_argument("--elapsed-ns", type=int, help="Legacy CSV observation window")
    parser.add_argument("--dropped", type=int, help="Legacy CSV application drop count")
    args = parser.parse_args()
    try:
        if args.elapsed_ns is not None or args.dropped is not None:
            if len(args.csv) != 1 or args.elapsed_ns is None or args.dropped is None or args.chart or args.manifest or args.html:
                parser.error("Legacy mode requires one CSV, --elapsed-ns and --dropped")
            result = analyze(args.csv[0], args.elapsed_ns, args.dropped)
        else:
            result = analyze(args.csv, manifest=args.manifest)
            if args.html:
                interactive_report(result, args.html)
            if args.chart:
                with args.chart.open("x", encoding="utf-8") as output:
                    output.write(chart(result["configurations"]))
        report = json.dumps(result, indent=2, ensure_ascii=False)
        if args.output:
            with args.output.open("x", encoding="utf-8") as output:
                output.write(report + "\n")
        else:
            print(report)
    except (OSError, ValueError) as error:
        parser.exit(2, f"Invalid benchmark input: {error}\n")
