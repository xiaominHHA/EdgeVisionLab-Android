"""Export the official EdgeFace-XXS checkpoint and check ONNX against PyTorch."""
import argparse
from pathlib import Path
import sys

import numpy as np
import onnx
import onnxruntime as ort
import torch


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="Local official EdgeFace source directory")
    parser.add_argument("checkpoint", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    sys.path.insert(0, str(args.source.resolve()))
    from backbones import get_model

    torch.set_num_threads(1)
    model = get_model("edgeface_xxs").eval()
    model.load_state_dict(torch.load(args.checkpoint, map_location="cpu", weights_only=True))
    values = np.linspace(-1, 1, 3 * 112 * 112, dtype=np.float32).reshape(1, 3, 112, 112)
    image = torch.from_numpy(values)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with torch.inference_mode():
        expected = model(image).numpy()
        torch.onnx.export(
            model, image, str(args.output), input_names=["face"], output_names=["embedding"],
            opset_version=17, dynamo=False,
        )
    onnx.checker.check_model(str(args.output))
    session = ort.InferenceSession(str(args.output), providers=["CPUExecutionProvider"])
    actual = session.run(["embedding"], {"face": values})[0]
    np.testing.assert_allclose(actual, expected, atol=1e-4, rtol=1e-4)
    print(f"PyTorch/ONNX parity passed; shape={actual.shape}, max_abs_error={np.max(np.abs(actual - expected))}")


if __name__ == "__main__":
    main()
