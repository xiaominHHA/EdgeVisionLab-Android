"""Run the timed Benchmark UI using openatx/uiautomator2 and collect its debug CSVs."""

import argparse
import csv
import io
import json
from pathlib import Path
import re
import subprocess
import time

from analyze import analyze


PACKAGE = "pro.edgevision.lab"
BENCHMARK_DIR = "files/benchmark"
TOTALS_NAME = re.compile(r"[0-9a-f-]{36}-(?:local|remote)\.totals\.csv")
START_LABEL = r"^(Start (15|30|60)s Experiment|开始 (15|30|60) 秒实验)$"


def capture(device, adb, target):
    def read(name):
        return subprocess.check_output([*adb, "exec-out", "run-as", PACKAGE, "cat", f"{BENCHMARK_DIR}/{name}"],
                                       timeout=30)

    def files():
        result = device.shell(["run-as", PACKAGE, "ls", BENCHMARK_DIR])
        if "No such file or directory" in result.output:
            return set()
        if result.exit_code:
            raise RuntimeError(f"Could not list debug benchmark files: {result.output.strip()}")
        return set(result.output.splitlines())

    device.app_start(PACKAGE)
    device(descriptionMatches="^(Performance benchmark metrics|性能实验指标页面)$").click(timeout=15)
    start = device(textMatches=START_LABEL)
    before = files()
    start.click(timeout=15)
    if not start.wait_gone(timeout=10) or not start.wait(timeout=75):
        raise RuntimeError("Benchmark UI did not complete a timed experiment")
    deadline = time.monotonic() + 85
    checked = set()
    timed = {}
    while not timed and time.monotonic() < deadline:
        candidates = {name for name in files() - before - checked if TOTALS_NAME.fullmatch(name)}
        for name in sorted(candidates):
            data = read(name)
            rows = list(csv.DictReader(io.StringIO(data.decode("utf-8-sig"))))
            if len(rows) != 1 or rows[0].get("capture_kind") not in {"preview", "timed"}:
                raise RuntimeError("The app must export a valid capture_kind. Install the matching debug APK.")
            if rows[0]["capture_kind"] == "timed":
                timed[name] = data
        checked.update(candidates)
        if not timed:
            time.sleep(1)
    if len(timed) != 1:
        raise RuntimeError(f"Expected one completed timed run, found {sorted(timed)}")
    total_name, = timed
    basename = total_name.removesuffix(".totals.csv")
    filenames = files()
    target.mkdir(parents=True, exist_ok=False)
    for suffix in (".csv", ".resources.csv"):
        name = basename + suffix
        if name in filenames:
            (target / name).write_bytes(read(name))
    (target / total_name).write_bytes(timed[total_name])
    frame = target / (basename + ".csv")
    report = analyze([frame if frame.is_file() else target / total_name])
    (target / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    run, = report["runs"]
    if not run["samples"]:
        raise RuntimeError(f"Run {run['run_id']} produced no samples. Check models and camera permission.")
    return run["run_id"]


def check_benchmark_resume(device):
    device.press("home")
    deadline = time.monotonic() + 10
    while device.app_current().get("package") == PACKAGE:
        if time.monotonic() >= deadline:
            raise RuntimeError("EdgeVisionLab did not leave the foreground")
        time.sleep(.25)
    device.app_start(PACKAGE)
    if not device(textMatches=START_LABEL).wait(timeout=15) or device.app_current().get("package") != PACKAGE:
        raise RuntimeError("Benchmark controls did not return after resuming EdgeVisionLab")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--check-resume", action="store_true",
                        help="Check foreground recovery after the timed capture")
    parser.add_argument("output", type=Path, help="New local archive directory")
    args = parser.parse_args()
    if args.output.exists():
        parser.error("output directory already exists")
    try:
        import uiautomator2

        adb = [args.adb, "-s", args.serial]
        subprocess.run([*adb, "get-state"], timeout=10, check=True, capture_output=True)
        device = uiautomator2.connect(args.serial)
        print(capture(device, adb, args.output))
        if args.check_resume:
            check_benchmark_resume(device)
            print("Benchmark controls recovered after backgrounding")
    except (ImportError, OSError, RuntimeError, ValueError, subprocess.SubprocessError) as error:
        parser.exit(2, f"Device capture failed: {error}\n")


if __name__ == "__main__":
    main()
