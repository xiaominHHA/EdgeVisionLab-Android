"""Join one benchmark frame CSV with its Perfetto overlay and FrameTimeline trace."""

import argparse
from collections import Counter, defaultdict
import csv
import io
import json
from pathlib import Path
import subprocess

from analyze import analyze, distribution


OVERLAY = """
WITH draws AS (
  SELECT s.id, s.ts, s.dur, p.upid
  FROM slice s
  JOIN thread_track tt ON tt.id = s.track_id
  JOIN thread th USING (utid)
  JOIN process p USING (upid)
  WHERE s.name = 'ui_render' AND s.dur > 0 AND p.pid = {pid}
)
SELECT d.ts, d.dur,
  CAST(MAX(CASE WHEN t.name = 'overlay_request_id' THEN c.value END) AS INT) AS request_id,
  CAST(MAX(CASE WHEN t.name = 'overlay_callback_to_draw_ns' THEN c.value END) AS INT) AS callback_ns,
  CAST(MAX(CASE WHEN t.name = 'overlay_finish_to_draw_ns' THEN c.value END) AS INT) AS finish_ns,
  CAST(MAX(CASE WHEN t.name = 'overlay_capture_to_draw_ns' THEN c.value END) AS INT) AS capture_ns
FROM draws d
JOIN counter c ON c.ts BETWEEN d.ts AND d.ts + d.dur
JOIN track t ON t.id = c.track_id AND t.type = 'atrace_counter'
WHERE EXTRACT_ARG(t.dimension_arg_set_id, 'upid') = d.upid
  AND t.name IN ('overlay_request_id', 'overlay_callback_to_draw_ns',
                 'overlay_finish_to_draw_ns', 'overlay_capture_to_draw_ns')
GROUP BY d.id
HAVING COUNT(CASE WHEN t.name = 'overlay_request_id' THEN 1 END) = 1
   AND COUNT(CASE WHEN t.name = 'overlay_callback_to_draw_ns' THEN 1 END) = 1
   AND COUNT(CASE WHEN t.name = 'overlay_finish_to_draw_ns' THEN 1 END) = 1
   AND COUNT(CASE WHEN t.name = 'overlay_capture_to_draw_ns' THEN 1 END) <= 1
ORDER BY d.ts
"""

TIMELINE = """
SELECT f.upid, f.surface_frame_token AS token, f.jank_type, f.present_type
FROM actual_frame_timeline_slice f JOIN process p USING (upid)
WHERE p.pid = {pid} AND f.surface_frame_token >= 0 AND f.dur > 0
  AND f.ts >= {start} AND f.ts + f.dur <= {end}
"""


def query(processor, trace, sql):
    result = subprocess.run([processor, "-Q", sql, str(trace)], check=True, timeout=120,
                            capture_output=True, encoding="utf-8")
    return list(csv.DictReader(io.StringIO(result.stdout)))


def match_draws(frames, events):
    matched = {}
    for event in events:
        request = int(event["request_id"])
        if request not in frames:
            continue
        accepted, finished, camera_age = frames[request]
        callback = int(event["callback_ns"])
        finish = int(event["finish_ns"])
        ts, duration = int(event["ts"]), int(event["dur"])
        drawn_at = accepted + callback
        if callback < 0 or finish < 0 or drawn_at != finished + finish or not ts <= drawn_at <= ts + duration:
            continue
        capture = event["capture_ns"]
        capture = None if capture in {"", "[NULL]"} else int(capture)
        if capture is not None and (camera_age is None or capture != callback + camera_age):
            continue
        if request in matched:
            raise ValueError(f"Duplicate trace draw for request {request}")
        matched[request] = dict(drawn_at_ns=drawn_at, callback_ns=callback, finish_ns=finish, capture_ns=capture)
    return matched


def summarize_timeline(rows):
    frames = defaultdict(lambda: (set(), set()))
    for row in rows:
        jank, present = frames[row["upid"], row["token"]]
        jank.update(value.strip() for value in row["jank_type"].split(",")
                    if value.strip() not in {"", "[NULL]", "None"})
        if row["present_type"] not in {"", "[NULL]"}:
            present.add(row["present_type"])
    return {"surface_frames": len(frames), "frames_with_jank_reason": sum(bool(jank) for jank, _ in frames.values()),
            "jank_reasons": dict(Counter(reason for jank, _ in frames.values() for reason in jank)),
            "present_types": dict(Counter(kind for _, present in frames.values() for kind in present))}


def make_report(frame_csv, trace, processor, pid):
    runs = analyze([frame_csv])["runs"]
    if len(runs) != 1 or not runs[0]["samples"]:
        raise ValueError("Expected one nonempty benchmark frame CSV")
    run = runs[0]
    main_pids = {row["pid"] for row in run.get("resources", []) if row["role"] == "main"}
    if pid is None and len(main_pids) == 1:
        pid, = main_pids
    if pid is None or pid <= 0 or (main_pids and main_pids != {pid}):
        raise ValueError("Provide the positive main-process PID for this run via --pid")
    if not all(run["configuration"].get(key) for key in ("model_version", "ort_runtime_version")):
        raise ValueError("Frame CSV must record model hashes and ORT runtime version")
    with frame_csv.open(encoding="utf-8-sig", newline="") as stream:
        frames = {int(row["request_id"]): (int(row["accepted_ns"]), int(row["finished_ns"]),
                  int(row["camera_callback_age_ns"]) if row.get("camera_callback_age_ns") else None)
                  for row in csv.DictReader(stream)}
    events = query(processor, trace, OVERLAY.format(pid=pid))
    matched = match_draws(frames, events)
    if not matched:
        raise ValueError("No matching overlay markers. Check PID, trace, frame CSV and trace clock.")
    start = min(accepted for accepted, _, _ in frames.values())
    end = max(max(finished for _, finished, _ in frames.values()), max(e["drawn_at_ns"] for e in matched.values()))
    timeline = summarize_timeline(query(processor, trace, TIMELINE.format(pid=pid, start=start, end=end)))
    fields = ("callback_ns", "finish_ns", "capture_ns")
    return {"run_id": run["run_id"], "configuration": run["configuration"], "main_pid": pid,
            "benchmark_frames": len(frames), "trace_overlay_events": len(events),
            "matched_draws": len(matched), "draw_latency": {
                field: distribution([row[field] for row in matched.values() if row[field] is not None])
                for field in fields}, "draws_by_request_id": matched,
            "frame_timeline": timeline if timeline["surface_frames"] else None}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("frames", type=Path)
    parser.add_argument("trace", type=Path)
    parser.add_argument("--trace-processor", default="trace_processor")
    parser.add_argument("--pid", type=int, help="Main PID, needed if the resource sidecar lacks it")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    try:
        report = make_report(args.frames, args.trace, args.trace_processor, args.pid)
        document = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
        if args.output:
            with args.output.open("x", encoding="utf-8") as stream:
                stream.write(document)
        else:
            print(document, end="")
    except subprocess.CalledProcessError as error:
        parser.exit(2, f"Trace Processor failed: {error.stderr}\n")
    except (OSError, ValueError, KeyError, subprocess.TimeoutExpired) as error:
        parser.exit(2, f"Display analysis failed: {error}\n")


if __name__ == "__main__":
    main()
