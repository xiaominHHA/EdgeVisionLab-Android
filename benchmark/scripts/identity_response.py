"""Report anonymous first matches and interruptions. Never infer participant labels."""
import argparse
import csv
import json
from collections import Counter
from itertools import groupby
from pathlib import Path
from statistics import mean, median

from analyze import analyze


def summarize(rows):
    statuses = Counter(r["identity_status"] for r in rows)
    flags = [r["identity_status"] == "MATCHED" for r in rows]
    first = next((int(r["finished_ns"]) for r, matched in zip(rows, flags) if matched), None)
    start = int(rows[0]["accepted_ns"])
    valid = sum(statuses[k] for k in ("MATCHED", "BELOW_THRESHOLD", "CONFIRMING"))
    lengths = [sum(1 for _ in group) for matched, group in groupby(flags) if matched]
    return dict(
        run_id=rows[0]["run_id"], processed=len(rows), statuses=dict(statuses),
        multiple=sum(r["frame_outcome"] == "MULTIPLE_FACES" for r in rows),
        first_s=(first-start)/1e9 if first is not None else None,
        matched_fraction=sum(flags)/valid if valid else None,
        matched_streaks=len(lengths), longest_streak=max(lengths, default=0),
        median_decision_ms=median(int(r["end_to_end_latency_ns"]) for r in rows)/1e6,
        mean_similarity=mean(scores) if (scores := [float(r["identity_similarity"]) for r in rows
                                                   if r["identity_similarity"]]) else None,
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    paths = sorted(args.folder.glob("*-local.csv"))
    if not paths:
        parser.error("No local exports")
    runs = analyze(paths)["runs"]
    config = runs[0]["configuration"]
    if config["capture_kind"] != "timed" or any(r["configuration"] != config or
            r["samples"] != r["counters"]["submitted_frames"] for r in runs):
        parser.error("Require complete timed exports with the same configuration")
    results = []
    for path in paths:
        with path.open(encoding="utf-8-sig") as file:
            rows = sorted(csv.DictReader(file), key=lambda r: int(r["accepted_ns"]))
        if not rows:
            parser.error(f"No observations in {path.name}")
        results.append((rows[0]["timestamp"], summarize(rows)))
    ordered = [r for _, r in sorted(results, key=lambda pair: pair[0])]
    for result in ordered:
        print(result)
    args.output.write_text(json.dumps(dict(configuration=config, runs=ordered), indent=2), encoding="utf-8")
