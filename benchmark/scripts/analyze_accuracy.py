"""Score labeled presentation trials against validated EdgeVisionLab benchmark exports."""

import argparse
from collections import Counter, defaultdict
import csv
import json
from pathlib import Path

from analyze import analyze


SCENARIOS = {"live": "live_face", "printed_photo": "photo_replay",
             "screen_photo": "photo_replay", "screen_video": "video_replay"}
IDENTITY_STATUSES = {"CONFIRMING", "MATCHED", "BELOW_THRESHOLD", "NO_TEMPLATES", "INVALID_EMBEDDING", "STORE_ERROR"}


def load_labels(path):
    with path.open(encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream)
        fields = {"run_id", "presentation", "identity", "observed_match"}
        if set(reader.fieldnames or []) != fields:
            raise ValueError("Labels need run_id,presentation,identity,observed_match")
        labels = {}
        for row in reader:
            if None in row or None in row.values():
                raise ValueError(f"Malformed label row {reader.line_num}")
            key, presentation, identity, observed = (row[field].strip() for field in
                                                       ("run_id", "presentation", "identity", "observed_match"))
            allowed = {"enrolled": {"none", "correct", "wrong", "correct_and_wrong"},
                       "unenrolled": {"none", "wrong"}, "na": {"na"}}
            if (not key or key in labels or presentation not in SCENARIOS or identity not in allowed
                    or observed not in allowed[identity] or (presentation != "live" and identity != "na")):
                raise ValueError(f"Invalid or duplicate label on line {reader.line_num}")
            labels[key] = (presentation, identity, observed)
    return labels


def classify(run, label):
    presentation, identity, observed = label
    config = run["configuration"]
    key = run["run_id"]
    if config.get("capture_kind") != "timed" or config.get("scenario_id") != SCENARIOS[presentation]:
        raise ValueError(f"{key}: expected a timed capture matching the labeled scenario")
    hashes = config.get("model_version", "").split("/")
    if (len(hashes) != 3 or any(len(value) != 64 or any(c not in "0123456789abcdef" for c in value)
                               for value in hashes) or not config.get("ort_runtime_version")):
        raise ValueError(f"{key}: three model SHA-256 digests and ORT runtime are required")
    if "counters" not in run:
        raise ValueError(f"{key}: finalized totals are required")

    diagnostics = run["diagnostic_counts"]
    identities = diagnostics.get("identity_status", {})
    rejects = diagnostics.get("reject_reason", {})
    missing = run["counters"]["submitted_frames"] - run["samples"]
    # The app only evaluates identity after the temporal PAD gate confirms.
    confirmed = any(identities.get(status, 0) for status in IDENTITY_STATUSES)
    pad = "confirmed" if confirmed else "rejected" if not missing and rejects.get("PAD_REJECTED") else "inconclusive"
    # The logged match is anonymous. A reviewer must supply correctness for enrolled users.
    if identity != "na" and bool(identities.get("MATCHED")) != (observed != "none"):
        raise ValueError(f"{key}: observed match conflicts with the anonymous MATCHED diagnostic")
    matched_or_rejected = bool(identities.get("MATCHED") or (not missing and identities.get("BELOW_THRESHOLD")))
    return {
        "run_id": key, "presentation": presentation, "identity": identity, "observed_match": observed,
        "pad": pad, "identity_evaluated": identity != "na" and matched_or_rejected,
        "frames": run["samples"], "missing_submitted_frames": missing,
        "failed_submissions": run["counters"]["failed_frames"],
    }


def rate(errors, trials):
    return {"errors": errors, "trials": trials, "rate": errors / trials if trials else None}


def summarize(trials):
    pad = defaultdict(Counter)
    recognition = defaultdict(Counter)
    for trial in trials:
        pad[trial["presentation"]][trial["pad"]] += 1
        if trial["identity"] != "na":
            outcome = trial["observed_match"] if trial["identity_evaluated"] else "inconclusive"
            recognition[trial["identity"]][outcome] += 1
    enrolled, unenrolled = recognition["enrolled"], recognition["unenrolled"]
    genuine_total = sum(enrolled.values()) - enrolled["inconclusive"]
    impostor_total = sum(unenrolled.values()) - unenrolled["inconclusive"]
    live = pad["live"]
    return {
        "pad_by_presentation": {name: dict(pad[name]) for name in SCENARIOS},
        "apcer_by_attack": {name: rate(pad[name]["confirmed"], pad[name]["confirmed"] + pad[name]["rejected"])
                            for name in SCENARIOS if name != "live"},
        "bpcer": rate(live["rejected"], live["confirmed"] + live["rejected"]),
        "recognition_by_identity": {"enrolled": dict(enrolled), "unenrolled": dict(unenrolled)},
        "recognition_false_accept": rate(unenrolled["wrong"], impostor_total),
        "recognition_no_correct_match": rate(enrolled["none"] + enrolled["wrong"], genuine_total),
        "recognition_wrong_identity": rate(enrolled["wrong"] + enrolled["correct_and_wrong"], genuine_total),
    }


def score(runs, labels):
    run_ids = {run["run_id"] for run in runs}
    if not run_ids or run_ids != labels.keys():
        raise ValueError(f"Label and run sets differ: unlabeled={sorted(run_ids - labels.keys())}, "
                         f"missing_exports={sorted(labels.keys() - run_ids)}")
    groups = defaultdict(list)
    for run in runs:
        config = tuple(sorted((key, value) for key, value in run["configuration"].items() if key != "scenario_id"))
        groups[config].append(classify(run, labels[run["run_id"]]))
    return {"configurations": [{"configuration": dict(config), "results": summarize(trials), "trials": trials}
                               for config, trials in groups.items()]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("exports", nargs="+", type=Path)
    parser.add_argument("--labels", type=Path, required=True)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    try:
        report = score(analyze(args.exports)["runs"], load_labels(args.labels))
        document = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
        if args.output:
            with args.output.open("x", encoding="utf-8") as output:
                output.write(document)
        else:
            print(document, end="")
    except (OSError, ValueError) as error:
        parser.exit(2, f"Invalid accuracy inputs: {error}\n")


if __name__ == "__main__":
    main()
