"""Evaluate SCRFD and MiniFASNetV2 with local, consented or upstream-labeled images."""
import argparse
import json
from pathlib import Path

import cv2
import numpy as np
import onnxruntime as ort

from face_fixture import pad_crop
from validate import tensor


def detect(session, image):
    data = tensor(image, "scrfd", 640)
    outputs = session.run(None, {session.get_inputs()[0].name: data})
    scale = int(image.shape[0] * (640 / max(image.shape[:2]))) / image.shape[0]
    candidates = []
    for index, stride in enumerate((8, 16, 32)):
        scores, distances = outputs[index].ravel(), outputs[index + 3]
        ids = np.flatnonzero(scores >= 0.5)
        grid = 640 // stride
        x, y = ids // 2 % grid, ids // 2 // grid
        centers = np.stack([x, y, x, y], axis=1) * stride
        boxes = (centers + distances[ids] * stride * [-1, -1, 1, 1]) / scale
        candidates.extend(zip(scores[ids], boxes))
    return max(candidates, key=lambda item: item[0])[1] if candidates else None


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("models", type=Path)
    parser.add_argument("images", nargs="+", type=Path)
    parser.add_argument("--android-fixtures", type=Path)
    args = parser.parse_args()
    if args.android_fixtures:
        args.android_fixtures.mkdir(parents=True, exist_ok=True)
    providers = ["CPUExecutionProvider"]
    detector = ort.InferenceSession(str(args.models / "det_500m.onnx"), providers=providers)
    pad = ort.InferenceSession(str(args.models / "MiniFASNetV2.onnx"), providers=providers)
    for path in args.images:
        image = cv2.imdecode(np.fromfile(path, np.uint8), cv2.IMREAD_COLOR)
        if image is None:
            raise ValueError(f"Unable to read {path}")
        if args.android_fixtures and not cv2.imwrite(str(args.android_fixtures / (path.stem + ".png")), image):
            raise OSError(f"Could not write normalized image: {path.name}")
        box = detect(detector, image)
        report = {"image": path.name, "face": box.tolist() if box is not None else None}
        if box is not None:
            data = tensor(pad_crop(image, box), "pad", 80)
            logits = pad.run(None, {pad.get_inputs()[0].name: data})[0][0]
            label = int(np.argmax(logits))
            report.update(pad_class=label, live=label == 1)
        print(json.dumps(report))


if __name__ == "__main__":
    main()
