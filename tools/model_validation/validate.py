"""Run real CPU ONNX inference and produce local tensor fixtures for Android parity."""
import argparse
import hashlib
import json
from pathlib import Path

import cv2
import numpy as np
import onnxruntime as ort


def tensor(image, model, size):
    if model == "scrfd":
        height, width = image.shape[:2]
        scale = size / max(height, width)
        resized = cv2.resize(image, (max(1, int(width * scale)), max(1, int(height * scale))))
        canvas = np.zeros((size, size, 3), dtype=np.uint8)
        canvas[:resized.shape[0], :resized.shape[1]] = resized
        pixels = (canvas[:, :, ::-1].astype(np.float32) - 127.5) / 128
    elif model == "edgeface":
        if image.shape != (112, 112, 3):
            raise ValueError("EdgeFace requires a pre-aligned 112x112 image")
        pixels = image[:, :, ::-1].astype(np.float32) / 127.5 - 1
    else:
        if image.shape != (80, 80, 3):
            raise ValueError("MiniFASNetV2 requires a pre-cropped 80x80 image")
        pixels = image.astype(np.float32)
    return np.ascontiguousarray(pixels.transpose(2, 0, 1)[None])


def metadata(nodes):
    return [{"name": n.name, "shape": n.shape, "type": n.type} for n in nodes]


def run(model, path, size, image, destination, fixture):
    session = ort.InferenceSession(str(path), providers=["CPUExecutionProvider"])
    inputs, outputs = session.get_inputs(), session.get_outputs()
    if len(inputs) != 1 or inputs[0].type != "tensor(float)":
        raise ValueError(f"Unexpected inputs: {metadata(inputs)}")
    data = tensor(image, model, size)
    values = session.run(None, {inputs[0].name: data})
    expected_count = 9 if model == "scrfd" else 1
    if len(values) != expected_count or any(not np.isfinite(v).all() for v in values):
        raise ValueError("Unexpected output count or non-finite output")
    if model == "scrfd":
        anchors = [2 * (size // stride) ** 2 for stride in (8, 16, 32)]
        expected = [(count, width) for width in (1, 4, 10) for count in anchors]
        if [value.shape for value in values] != expected:
            raise ValueError(f"Unexpected SCRFD output shapes: {[v.shape for v in values]}")
    elif values[0].shape != (1, 512 if model == "edgeface" else 3):
        raise ValueError(f"Unexpected output shape: {values[0].shape}")
    destination.mkdir(parents=True, exist_ok=True)
    np.save(destination / "input.npy", data, allow_pickle=False)
    np.savez(destination / "outputs.npz", **dict(zip((x.name for x in outputs), values)))
    report = {
        "model": model, "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
        "runtime": ort.__version__, "providers": session.get_providers(),
        "inputs": metadata(inputs), "outputs": metadata(outputs),
        "actual_input": list(data.shape),
        "actual_outputs": [list(value.shape) for value in values],
        "fixture": fixture,
        "status": "tensor contract smoke test passed",
    }
    (destination / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", choices=["scrfd", "edgeface", "pad"])
    parser.add_argument("weights", type=Path)
    parser.add_argument("--size", type=int, choices=[320, 640], default=640)
    parser.add_argument("--image", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    side = {"scrfd": args.size, "edgeface": 112, "pad": 80}[args.model]
    if args.image is None:
        image = np.random.default_rng(7).integers(0, 256, (side, side, 3), dtype=np.uint8)
    else:
        image = cv2.imdecode(np.fromfile(args.image, dtype=np.uint8), cv2.IMREAD_COLOR)
        if image is None:
            parser.error("Could not decode test image")
    print(json.dumps(run(args.model, args.weights, side, image, args.output, "local image" if args.image else "synthetic pixel pattern"), indent=2))
