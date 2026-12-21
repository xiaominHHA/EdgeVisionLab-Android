"""Prepare independent OpenCV reference geometry and CPU tensors for PAD and recognition."""
import argparse
from pathlib import Path

import cv2
import numpy as np
import onnxruntime as ort

from validate import tensor

TEMPLATE = np.array([[38.2946, 51.6963], [73.5318, 51.5014], [56.0252, 71.7366],
                     [41.5493, 92.3655], [70.7299, 92.2041]])


def aligned(image, points):
    equations = np.array([row for x, y in points for row in ((x, -y, 1, 0), (y, x, 0, 1))])
    a, b, tx, ty = np.linalg.lstsq(equations, TEMPLATE.ravel(), rcond=None)[0]
    return cv2.warpAffine(image, np.array([[a, -b, tx], [b, a, ty]]), (112, 112))


def pad_crop(image, box):
    x1, y1, x2, y2 = box
    x, y, width, height = int(x1), int(y1), int(x2 - x1), int(y2 - y1)
    rows, cols = image.shape[:2]
    factor = min((rows - 1) / height, (cols - 1) / width, 2.7)
    cx, cy = x + width / 2, y + height / 2
    half_w, half_h = width * factor / 2, height * factor / 2
    # Move the full context window inside the image before rounding its bounds.
    left_f = np.clip(cx - half_w, 0, cols - 1 - 2 * half_w)
    top_f = np.clip(cy - half_h, 0, rows - 1 - 2 * half_h)
    left, top = int(left_f), int(top_f)
    right = min(cols - 1, int(left_f + 2 * half_w))
    bottom = min(rows - 1, int(top_f + 2 * half_h))
    return cv2.resize(image[top:bottom + 1, left:right + 1], (80, 80))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("models", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=True)
    yy, xx = np.indices((160, 160))
    image = np.stack((xx, yy, (xx + yy) // 2), axis=-1).astype(np.uint8)
    landmarks = TEMPLATE + [20, 15]
    box = [50, 55, 105, 115]
    pad = pad_crop(image, box)
    edge = aligned(image, landmarks)
    for name, model_file, crop, size in (
        ("pad", "MiniFASNetV2.onnx", pad, 80), ("edgeface", "edgeface_xxs.onnx", edge, 112),
    ):
        data = tensor(crop, name, size)
        session = ort.InferenceSession(str(args.models / model_file), providers=["CPUExecutionProvider"])
        actual = session.run(None, {session.get_inputs()[0].name: data})[0]
        if not np.isfinite(actual).all():
            raise ValueError(f"Nonfinite output: {name}")
        data.astype(">f4").tofile(args.output / f"{name}-input.f32")
        actual.astype(">f4").tofile(args.output / f"{name}-output.f32")
        cv2.imwrite(str(args.output / f"{name}.png"), crop)
        print(f"{name}: {list(data.shape)} -> {list(actual.shape)}")
    cv2.imwrite(str(args.output / "geometry.png"), image)


if __name__ == "__main__":
    main()
