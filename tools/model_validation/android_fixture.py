"""Generate non-personal Python/ORT fixtures for Android model parity."""
import argparse
from pathlib import Path

import cv2
import numpy as np
import onnxruntime as ort

from validate import tensor


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    y, x = np.indices((640, 640))
    image = np.stack((x % 256, y % 256, (x + 2 * y) % 256), axis=-1).astype(np.uint8)
    if not cv2.imwrite(str(args.output / "parity.png"), image):
        raise OSError("Failed to write fixture")
    data = tensor(image, "scrfd", 640)
    data.astype(">f4").tofile(args.output / "input.f32")
    session = ort.InferenceSession(str(args.model), providers=["CPUExecutionProvider"])
    for node, output in zip(session.get_outputs(), session.run(None, {session.get_inputs()[0].name: data})):
        output.astype(">f4").tofile(args.output / f"scrfd-{node.name}.f32")


if __name__ == "__main__":
    main()
