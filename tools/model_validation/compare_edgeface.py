"""Build and compare an offline EdgeFace ONNX graph using aligned float32 CHW inputs."""

import argparse
import csv
import hashlib
import json
import math
from pathlib import Path
from time import perf_counter_ns

import numpy as np
import onnxruntime as ort


def options(threads):
    config = ort.SessionOptions()
    config.intra_op_num_threads = threads
    return config


def session(path, config):
    return ort.InferenceSession(str(path), sess_options=config, providers=["CPUExecutionProvider"])


def describe(path):
    return {"sha256": hashlib.sha256(path.read_bytes()).hexdigest(), "bytes": path.stat().st_size}


def embedding(model, name, sample):
    result, = model.run(None, {name: sample})
    vector = result.astype(np.float64)
    norm = np.linalg.norm(vector)
    if result.shape != (1, 512) or not np.isfinite(norm) or norm == 0:
        raise ValueError("EdgeFace returned an invalid embedding")
    return vector.ravel() / norm


def evaluate_pairs(path, baseline, candidate, threshold):
    counts = dict(genuine=0, impostor=0, baseline_false_accepts=0, candidate_false_accepts=0,
                  baseline_false_rejects=0, candidate_false_rejects=0, decision_flips=0)
    with path.open(encoding="utf-8-sig", newline="") as stream:
        for row in csv.DictReader(stream):
            left, right, kind = row["left"], row["right"], row["kind"]
            if left == right or kind not in {"genuine", "impostor"}:
                raise ValueError("Pairs must contain distinct samples and genuine/impostor labels")
            counts[kind] += 1
            decisions = {}
            for label, vectors in (("baseline", baseline), ("candidate", candidate)):
                accepted = np.dot(vectors[left], vectors[right]) >= threshold
                decisions[label] = accepted
                counts[f"{label}_false_accepts"] += int(accepted and kind == "impostor")
                counts[f"{label}_false_rejects"] += int(not accepted and kind == "genuine")
            counts["decision_flips"] += int(decisions["baseline"] != decisions["candidate"])
    for label in ("baseline", "candidate"):
        counts[f"{label}_far"] = counts[f"{label}_false_accepts"] / counts["impostor"] if counts["impostor"] else None
        counts[f"{label}_frr"] = counts[f"{label}_false_rejects"] / counts["genuine"] if counts["genuine"] else None
    return counts


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("candidate", type=Path, help="new local ONNX file")
    parser.add_argument("inputs", nargs="+", type=Path, help="big-endian normalized 1x3x112x112 float32 fixture files")
    parser.add_argument("--pairs", type=Path, help="local CSV with left,right,kind; use input basenames")
    parser.add_argument("--threshold", type=float, default=0.55)
    parser.add_argument("--threads", type=int, default=2)
    parser.add_argument("--warmup", type=int, default=20)
    parser.add_argument("--rounds", type=int, default=100)
    args = parser.parse_args()
    if args.threads < 1 or args.warmup < 0 or args.rounds < 1 or not -1 <= args.threshold <= 1:
        parser.error("invalid thread, warmup, round or threshold setting")
    if args.candidate.suffix != ".onnx" or args.candidate.exists() or args.candidate.is_symlink():
        parser.error("candidate must be a new .onnx file")

    samples = {}
    for path in args.inputs:
        if path.name in samples:
            parser.error("input filenames must be unique")
        data = np.frombuffer(path.read_bytes(), dtype=">f4").astype(np.float32).reshape(1, 3, 112, 112)
        if not np.isfinite(data).all() or np.max(np.abs(data)) > 1:
            parser.error(f"non-normalized input {path.name}")
        samples[path.name] = data

    config = options(args.threads)
    config.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    config.optimized_model_filepath = str(args.candidate)
    session(args.baseline, config)
    models = {label: session(path, options(args.threads))
              for label, path in (("baseline", args.baseline), ("candidate", args.candidate))}
    names = {label: model.get_inputs()[0].name for label, model in models.items()}
    vectors = {label: {key: embedding(model, names[label], data) for key, data in samples.items()}
               for label, model in models.items()}
    durations = {label: [] for label in models}
    inputs = list(samples.values())
    for index in range(args.warmup + args.rounds):
        sample = inputs[index % len(inputs)]
        order = ("baseline", "candidate") if index % 2 == 0 else ("candidate", "baseline")
        for label in order:
            start = perf_counter_ns()
            models[label].run(None, {names[label]: sample})
            elapsed = perf_counter_ns() - start
            if index >= args.warmup:
                durations[label].append(elapsed)

    vector_pairs = [(vectors["baseline"][key], vectors["candidate"][key]) for key in samples]
    result = {"ort_runtime_version": ort.__version__, "provider": "CPUExecutionProvider",
              "graph_passes": "ORT_ENABLE_BASIC", "threads": args.threads, "inputs": len(samples),
              "warmup": args.warmup, "rounds": args.rounds, "threshold": args.threshold,
              "min_embedding_cosine": min(float(np.clip(np.dot(left, right), -1, 1)) for left, right in vector_pairs),
              "max_normalized_component_delta": max(float(np.max(np.abs(left - right)))
                                                    for left, right in vector_pairs)}
    for label, path in (("baseline", args.baseline), ("candidate", args.candidate)):
        values = sorted(durations[label])
        result[label] = {**describe(path), "p50_ns": values[math.ceil(len(values) * .50) - 1],
                         "p95_ns": values[math.ceil(len(values) * .95) - 1]}
    if args.pairs:
        result["pairs"] = evaluate_pairs(args.pairs, vectors["baseline"], vectors["candidate"], args.threshold)
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
