"""Run the installed debug instrumentation and collect only new timed sessions."""
import csv
from collections import Counter
from concurrent.futures import ThreadPoolExecutor, TimeoutError
from datetime import datetime
import hashlib
import io
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys

from analyze import analyze

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "pro.edgevision.lab"


def find_adb():
    local = ROOT / "local.properties"
    if local.exists():
        for line in local.read_text(encoding="utf-8").splitlines():
            if line.startswith("sdk.dir="):
                sdk = line.split("=", 1)[1].replace(r"\:", ":").replace("\\\\", "\\")
                path = Path(sdk) / "platform-tools" / "adb.exe"
                if path.exists():
                    return str(path)
    return shutil.which("adb") or "adb"


def collect(adb, output):
    before = set((output / "before.txt").read_text().split())
    names = set(adb("shell", "run-as", PACKAGE, "ls", "files/benchmark").decode().split()) - before
    paths = []
    for name in sorted(names):
        if not re.fullmatch(r"[a-f0-9-]{36}-(local|remote)\.totals\.csv", name):
            continue
        def read(filename):
            return adb("exec-out", "run-as", PACKAGE, "cat", "files/benchmark/" + filename)
        data = read(name)
        row, = csv.DictReader(io.StringIO(data.decode("utf-8-sig")))
        if row.get("capture_kind") != "timed":
            continue
        (output / name).write_bytes(data)
        base = name.removesuffix(".totals.csv")
        for suffix in (".csv", ".resources.csv"):
            if base + suffix in names:
                (output / (base + suffix)).write_bytes(read(base + suffix))
        frame = output / (base + ".csv")
        paths.append(frame if frame.exists() else output / name)
    if not paths:
        raise RuntimeError("没有采集到计时数据，请检查手机相机权限和测试包。")
    report = analyze(paths)
    (output / "report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    rows = ["模式 | 样本数 | 有效 FPS | 回调到决策 P50 / P95 (ms) | 帧状态"]
    modes = Counter()
    for run in report["runs"]:
        mode = run["configuration"]["backend_mode"]
        if not run["samples"]:
            rows.append(f"{mode} 无有效样本")
            continue
        outcomes = run.get("sample_outcomes", {})
        if outcomes.get("READY"):
            modes[mode] += 1
        latency = run["end_to_end"]
        rows.append(f"{mode} | {run['samples']} | {run['fps']:.2f} | "
                    f"{latency['p50_ns']/1e6:.1f} / {latency['p95_ns']/1e6:.1f} | {dict(outcomes)}")
    rows.append("仅统计本次应用处理的帧。READY 不代表身份匹配或活体通过。")
    print("\n".join(rows))
    (output / "结果.txt").write_text("\n".join(rows), encoding="utf-8-sig")
    if len(paths) != 6 or modes != {"local": 3, "remote": 3}:
        raise RuntimeError("对比不完整，请检查每种模式是否各有三轮且均有 READY 帧。")


def main():
    tool = find_adb()
    serial = subprocess.check_output([tool, "-d", "get-serialno"], text=True).strip()

    def adb(*args):
        return subprocess.check_output([tool, "-s", serial, *args], timeout=255)

    test = ROOT / "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
    if test.is_file():
        paths = adb("shell", "pm", "path", PACKAGE + ".test").decode().splitlines()
        installed = paths[0].removeprefix("package:") if paths else None
        digest = hashlib.sha256(test.read_bytes()).hexdigest()
        if not installed or not adb("shell", "sha256sum", installed).decode().startswith(digest):
            print("正在更新配套测试包，如手机询问请允许安装。", flush=True)
            adb("install", "-r", str(test))
    output = ROOT / ".local/device-runs/exploratory" / datetime.now().strftime("%Y%m%d-%H%M%S")
    output.mkdir(parents=True)
    print("本次结果保存到", output, flush=True)
    adb("shell", "run-as", PACKAGE, "mkdir", "-p", "files/benchmark")
    (output / "before.txt").write_bytes(adb("shell", "run-as", PACKAGE, "ls", "files/benchmark"))
    print("请允许相机权限，正对前摄约 100 秒，不要切换应用。", flush=True)
    with ThreadPoolExecutor(max_workers=1) as pool:
        job = pool.submit(adb, "shell", "am", "instrument", "-r", "-w", "-e", "liveComparison",
                          "true", PACKAGE + ".test/" + PACKAGE + ".ModelParityInstrumentation")
        try:
            log = job.result(timeout=4)
        except TimeoutError:
            # Some Xiaomi builds prevent a background instrumentation activity launch.
            active = adb("shell", "dumpsys activity activities | grep mResumedActivity || true")
            if PACKAGE.encode() not in active and b"permissioncontroller" not in active:
                adb("shell", "am", "start", "-f", "0x10008000", "-n", PACKAGE + "/.MainActivity")
            log = job.result()
    (output / "run.txt").write_bytes(log)
    if b"INSTRUMENTATION_CODE: -1" not in log or b"Completed 6 timed windows" not in log:
        sys.exit("测试中断，请查看 run.txt。")
    collect(adb, output)


if __name__ == "__main__":
    main()
