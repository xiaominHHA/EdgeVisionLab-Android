"""Score single-identity, labeled, timed Android trials. No biometric vectors required."""
import argparse
import csv
import json
import math
from collections import Counter
from pathlib import Path

from analyze import analyze
from analyze_accuracy import load_labels, score


def trial_score(rows):
    """Best adjacent pair minimum, with invalid frames breaking the streak."""
    last = best = None
    for row in sorted(rows, key=lambda r: int(r["accepted_ns"])):
        status = row["identity_status"]
        if status not in {"MATCHED", "BELOW_THRESHOLD", "CONFIRMING"} or not row["identity_similarity"]:
            last = None
            continue
        value = float(row["identity_similarity"])
        if not math.isfinite(value) or abs(value) > 1:
            raise ValueError("Invalid similarity")
        at = int(row["accepted_ns"])
        if last and 0 < at - last[0] <= 750_000_000:
            pair = min(value, last[1])
            best = pair if best is None else max(best, pair)
        last = at, value
    return best


def curve(genuine, impostor):
    if not genuine or not impostor:
        return None
    positives, negatives = Counter(genuine), Counter(impostor)
    points = [dict(threshold=None, far=0., tpr=0., frr=1.)]
    tp = fp = 0
    auc = 0.
    for threshold in sorted(positives.keys() | negatives.keys(), reverse=True):
        tp += positives[threshold]
        fp += negatives[threshold]
        far, tpr = fp / len(impostor), tp / len(genuine)
        previous = points[-1]
        auc += (far - previous["far"]) * (tpr + previous["tpr"]) / 2
        points.append(dict(threshold=threshold, far=far, tpr=tpr, frr=1-tpr))
    return dict(auc=auc, points=points)


def build(paths, labels):
    groups = score(analyze(paths)["runs"], labels)["configurations"]
    if len(groups) != 1:
        raise ValueError("Do not mix device or model configurations")
    group, = groups
    samples = {"enrolled": [], "unenrolled": []}
    excluded = []
    seen = set()
    for path in paths:
        with path.open(encoding="utf-8-sig") as stream:
            rows = list(csv.DictReader(stream))
        if not rows or len({r["run_id"] for r in rows}) != 1:
            raise ValueError("One nonempty frame table required per trial")
        key = rows[0]["run_id"]
        presentation, identity, observed = labels[key]
        if key in seen or presentation != "live" or identity not in samples:
            raise ValueError("Need distinct live trials with known enrollment")
        seen.add(key)
        if identity == "enrolled" and observed in {"wrong", "correct_and_wrong"}:
            raise ValueError("Single-identity verification requires one fixed enrolled label")
        if any(r["frame_outcome"] == "MULTIPLE_FACES" for r in rows):
            raise ValueError("Isolate the participant before scoring")
        value = trial_score(rows)
        if value is None:
            excluded.append(key)
        else:
            samples[identity].append(value)
    if seen != set(labels) or any(t["missing_submitted_frames"] or t["failed_submissions"]
                                  for t in group["trials"]):
        raise ValueError("Incomplete trials")
    group["paired_score_counts"] = {k: len(v) for k, v in samples.items()}
    group["no_pair"] = excluded
    group["roc"] = curve(samples["enrolled"], samples["unenrolled"])
    group["method"] = "Single-identity adjacent score proxy. Actual app outcomes are in results."
    return group


def plot(roc):
    points = " ".join(f"{60+400*p['far']:.3f},{450-400*p['tpr']:.3f}" for p in roc["points"])
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="520" height="510">
<rect width="100%" height="100%" fill="white"/>
<g font-family="sans-serif" font-size="15" fill="#183244">
<text x="60" y="28">Trial score ROC · AUC {roc['auc']:.4f}</text>
<path d="M60 50 V450 H460" stroke="#183244" fill="none"/>
<path d="M60 450 L460 50" stroke="#8797a6" stroke-dasharray="5 5"/>
<polyline stroke="#007766" stroke-width="3" fill="none" points="{points}"/>
<text x="48" y="470">0</text><text x="455" y="470">1</text><text x="40" y="55">1</text>
<text x="200" y="492">False accept rate</text>
<text transform="translate(25,310) rotate(-90)">True positive rate</text></g></svg>"""


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("frames", nargs="+", type=Path)
    parser.add_argument("--labels", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--single-identity", action="store_true", required=True,
                        help="Confirm one unchanged enrollment and identical trial durations")
    args = parser.parse_args()
    try:
        report = build(args.frames, load_labels(args.labels))
        args.out.mkdir(parents=True, exist_ok=False)
        (args.out/"report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
        if report["roc"]:
            (args.out/"roc.svg").write_text(plot(report["roc"]), encoding="utf-8")
        else:
            print("ROC unavailable: need evaluable enrolled and unenrolled trials.")
    except (ValueError, OSError, KeyError) as error:
        parser.error(str(error))
