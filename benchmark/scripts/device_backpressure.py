"""Run or analyze an opt-in, nine-window Android front-camera study."""
import argparse
from concurrent.futures import ThreadPoolExecutor, TimeoutError
import json
from math import ceil
from pathlib import Path
import re
from statistics import mean
import subprocess
from datetime import datetime


def stats(xs):
    ordered = sorted(xs)
    return {k: round(v, 3) for k, v in (
        ("mean", mean(xs)), ("p50", ordered[ceil(len(xs)*.5)-1]), ("p95", ordered[ceil(len(xs)*.95)-1]))}


def summarize(r, window):
    frames = r["frames"]
    n = r["callbacks"]
    mode = r["mode"]
    if (not frames or n != len(frames) + r["busy"] + r["skipped"] or
            min(r["busy"], r["skipped"]) < 0 or mode != "ADAPTIVE" and r["skipped"] or
            mode == "FIFO" and n != len(frames)):
        raise ValueError("Inconsistent admission counts")
    events, waits, latency = [], [], []
    previous = -1
    for a, q, start, end, faces, embedded in frames:
        if not (0 <= a <= q <= start < end and a < window and start >= previous):
            raise ValueError("Invalid frame timing")
        if mode != "FIFO" and a < previous:
            raise ValueError("One-permit admission violated")
        if embedded and faces != 1:
            raise ValueError("Invalid face route")
        previous = end
        events.extend([(q, 1), (start, -1)])
        waits.append((start-q)/1e6)
        latency.append((end-a)/1e6)
    depth = peak = 0
    for _, step in sorted(events):
        depth += step
        peak = max(peak, depth)
    samples = [s for s in r["resources"] if 0 <= s["at"] < window]
    pss = [s["pssKiB"]/1024 for s in samples]
    cpu = [s["cpu"] for s in samples if s["cpu"] is not None]
    if len(pss) < 2 or min(pss) <= 0 or not cpu:
        raise ValueError("Missing resource samples")
    arrivals = [0, *(frame[0] for frame in frames), window]
    max_gap = max(b-a for a, b in zip(arrivals, arrivals[1:]))
    return dict(max_admission_gap_ms=max_gap/1e6, mode=mode, callbacks=n, processed=len(frames), busy=r["busy"], skipped=r["skipped"],
                omitted_pct=100*(n-len(frames))/n, queue_peak=peak, wait_ms=stats(waits),
                response_ms=stats(latency), drain_ms=max(0, previous-window)/1e6,
                fps=sum(f[3] <= window for f in frames)*1e9/window, pss_mib=mean(pss),
                peak_pss_mib=max(pss), cpu_pct=mean(cpu), pad=sum(f[4] == 1 for f in frames),
                edgeface=sum(f[5] for f in frames), thermal=list(dict.fromkeys(s["thermal"] for s in samples)))


def analyze(raw):
    rounds = raw["rounds"]
    if (len(rounds) != 9 or len({(r["source"], r["resolution"]) for r in rounds}) != 1 or
            raw["windowNs"] != 3_000_000_000 or not raw["ort"] or len(raw["sha256"]) != 3 or
            not all(re.fullmatch("[a-f0-9]{64}", h) for h in raw["sha256"].values())):
        raise ValueError("Missing or inconsistent study metadata")
    rows = [summarize(r, raw["windowNs"]) for r in rounds]
    gaps = [i for i, row in enumerate(rows, 1) if row["max_admission_gap_ms"] > 750]
    groups = {}
    for mode in ("FIFO", "FIXED", "ADAPTIVE"):
        trials = [r for r in rows if r["mode"] == mode]
        if len(trials) != 3:
            raise ValueError("Expected three trials per policy")
        groups[mode] = {key: stats([r[key] for r in trials]) for key in
                        ("fps", "pss_mib", "cpu_pct", "omitted_pct", "drain_ms", "queue_peak")}
        for key in ("wait_ms", "response_ms"):
            groups[mode][key] = {k: mean(r[key][k] for r in trials) for k in ("mean", "p50", "p95")}
    return {**{k:v for k,v in raw.items() if k != "rounds"}, "source": rounds[0]["source"], "resolution": rounds[0]["resolution"],
            "trials": rows, "groups": groups, "review_windows": gaps}


def collect(tool, serial):
    package = "pro.edgevision.lab"

    def adb(*args):
        return subprocess.check_output([tool, "-s", serial, *args], timeout=210)

    print("Front camera study: hold position through all 9 windows.", flush=True)
    with ThreadPoolExecutor(max_workers=1) as pool:
        job = pool.submit(adb, "shell", "am", "instrument", "-r", "-w", "-e", "backpressureStudy",
                          "true", package+".test/"+package+".ModelParityInstrumentation")
        try:
            log = job.result(timeout=4).decode()
        except TimeoutError:
            # Some Xiaomi builds restrict background activity starts by instrumentation.
            resumed = adb("shell", "dumpsys activity activities | grep mResumedActivity || true")
            if not job.done() and package.encode() not in resumed and b"permissioncontroller" not in resumed:
                adb("shell", "am", "start", "-f", "0x10008000", "-n", package+"/.MainActivity")
            log = job.result().decode()
    print(log)
    name = re.search(r"PASS backpressure (backpressure-[0-9]+\.json)", log)
    if not name or "INSTRUMENTATION_CODE: -1" not in log:
        raise RuntimeError("No complete device run")
    data = adb("exec-out", "run-as", package, "cat", "files/"+name[1])
    folder = Path(".local/device-runs/controlled") / datetime.now().strftime("load-%Y%m%d-%H%M%S")
    folder.mkdir(parents=True)
    path = folder / "raw.json"
    path.write_bytes(data)
    return path


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--serial")
    source.add_argument("--raw", type=Path)
    parser.add_argument("--adb", default="adb")
    args = parser.parse_args()
    source_path = args.raw or collect(args.adb, args.serial)
    print(source_path)
    result = analyze(json.loads(source_path.read_bytes()))
    destination = source_path.with_suffix(".summary.json")
    destination.write_text(json.dumps(result, indent=2), encoding="utf-8")
    if result["review_windows"]:
        print("Review admission gaps >750 ms before comparison:", result["review_windows"])
    for row in result["trials"]:
        print(row["mode"], row["callbacks"], row["processed"], row["edgeface"],
              round(row["fps"], 2), round(row["response_ms"]["p95"], 1), round(row["pss_mib"], 1))
