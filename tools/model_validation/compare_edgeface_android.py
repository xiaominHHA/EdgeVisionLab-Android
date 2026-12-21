"""Provision a private EdgeFace A/B session on a chosen debug device and write its JSON report."""

import argparse
import json
from pathlib import Path
import hashlib
import re
import subprocess
from uuid import uuid4


PACKAGE = "pro.edgevision.lab"
RUNNER = f"{PACKAGE}.test/{PACKAGE}.ModelParityInstrumentation"
INPUT_NAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.-]*\.rgb")


def run_comparison(adb, baseline, candidate, inputs, pairs, rounds):
    names = [sample.name for sample in inputs]
    if len(names) != len(set(names)) or any(not INPUT_NAME.fullmatch(name) for name in names):
        raise ValueError("RGB inputs require unique ASCII basenames ending in .rgb")
    if not 2 * len(inputs) <= rounds <= 10_000:
        raise ValueError("Rounds must be at least twice the number of inputs and at most 10000")
    for sample in inputs:
        if sample.stat().st_size != 112 * 112 * 3:
            raise ValueError(f"Expected 37,632 RGB bytes in {sample}")
    session = f"edgeface-ab-{uuid4().hex}"
    directory = f"cache/{session}"
    files = [(baseline, "baseline.onnx"), (candidate, "candidate.onnx")]
    files.extend((sample, f"inputs/{sample.name}") for sample in inputs)
    if pairs:
        files.append((pairs, "pairs.tsv"))

    def shell(*args, **options):
        return subprocess.run([*adb, "shell", "-T", *args], check=True, capture_output=True,
                              timeout=options.pop("timeout", 45), **options)

    shell("run-as", PACKAGE, "mkdir", "-p", f"{directory}/inputs")
    try:
        for source, destination in files:
            # Every remote path component above is fixed or restricted to ASCII safe characters.
            command = f"run-as {PACKAGE} sh -c 'cat > {directory}/{destination}'"
            with source.open("rb") as stream:
                subprocess.run([*adb, "exec-in", command], stdin=stream, check=True,
                               capture_output=True, timeout=45)
        output = shell("am", "instrument", "-r", "-w", "-e", "edgeFaceComparison", "true",
                       "-e", "edgeFaceSession", session, "-e", "rounds", str(rounds), RUNNER,
                       timeout=300).stdout.decode("utf-8")
        lines = output.splitlines()
        if "INSTRUMENTATION_CODE: -1" not in lines:
            raise ValueError(f"Android instrumentation failed:\n{output.strip()}")
        report = json.loads(next(line for line in lines if line.startswith("{")))
        for label, source in (("baseline", baseline), ("candidate", candidate)):
            with source.open("rb") as stream:
                digest = hashlib.file_digest(stream, "sha256").hexdigest()
            if report[label]["sha256"] != digest:
                raise ValueError(f"Device reported a different {label} model hash")
        return report
    finally:
        # Delete only the generated cache files and directories for this experiment.
        for _, destination in files:
            shell("run-as", PACKAGE, "rm", "-f", f"{directory}/{destination}")
        shell("run-as", PACKAGE, "rmdir", f"{directory}/inputs")
        shell("run-as", PACKAGE, "rmdir", directory)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--pairs", type=Path)
    parser.add_argument("--rounds", type=int, default=40)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("inputs", nargs="+", type=Path)
    args = parser.parse_args()
    if args.output.exists():
        parser.error("output file already exists")
    try:
        report = run_comparison([args.adb, "-s", args.serial], args.baseline, args.candidate,
                                args.inputs, args.pairs, args.rounds)
        with args.output.open("x", encoding="utf-8") as stream:
            json.dump(report, stream, indent=2)
            stream.write("\n")
    except subprocess.CalledProcessError as error:
        parser.exit(2, f"ADB error: {(error.stderr or b'').decode(errors='replace')}\n")
    except (OSError, subprocess.TimeoutExpired, StopIteration, ValueError, KeyError) as error:
        parser.exit(2, f"Android model comparison failed: {error}\n")


if __name__ == "__main__":
    main()
