"""Inventory ONNX graph metadata for review without exporting weights."""

import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path


def tensor(value):
    info = value.type.tensor_type
    shape = None
    if info.HasField("shape"):
        shape = [dim.dim_value if dim.HasField("dim_value") else dim.dim_param or None for dim in info.shape.dim]
    return {"name": value.name, "element_type_id": info.elem_type, "shape": shape}


def inspect(path, onnx):
    model = onnx.load(path, load_external_data=False)
    with path.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    graph = model.graph
    return {"file": path.name, "sha256": digest, "bytes": path.stat().st_size,
            "opsets": {entry.domain or "ai.onnx": entry.version for entry in model.opset_import},
            "inputs": [tensor(value) for value in graph.input], "outputs": [tensor(value) for value in graph.output],
            "main_graph_nodes": len(graph.node),
            "operators": dict(sorted(Counter(f"{node.domain or 'ai.onnx'}::{node.op_type}" for node in graph.node).items()))}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("models", nargs="+", type=Path)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    try:
        import onnx

        report = {"onnx_parser_version": onnx.__version__, "models": [inspect(path, onnx) for path in args.models]}
        document = json.dumps(report, indent=2) + "\n"
        if args.output:
            with args.output.open("x", encoding="utf-8") as stream:
                stream.write(document)
        else:
            print(document, end="")
    except (ImportError, OSError, ValueError) as error:
        parser.exit(2, f"Graph inspection failed: {error}\n")


if __name__ == "__main__":
    main()
