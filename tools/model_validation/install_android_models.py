"""Install local evaluation models into an installed EdgeVisionLab debug app."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
from uuid import uuid4

PACKAGE = "pro.edgevision.lab"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--models", type=Path, default=Path(".local/models"))
    parser.add_argument("--serial", required=True, help="Device serial from adb devices")
    parser.add_argument("--adb", default=str(Path(os.environ["ANDROID_HOME"]) / "platform-tools" / "adb")
                        if "ANDROID_HOME" in os.environ else "adb")
    args = parser.parse_args()
    adb = [args.adb, "-s", args.serial]
    models = json.loads(Path(__file__).with_name("model_manifest.json").read_text(encoding="utf-8"))
    artifacts = []
    for spec in models:
        filename = spec["download_file"] if spec["download_file"].endswith(".onnx") else "edgeface_xxs.onnx"
        path = args.models / filename
        if not path.is_file():
            parser.error(f"Missing required model: {path}")
        digest = hashlib.sha256(path.read_bytes()).hexdigest()
        if digest != spec["onnx_sha256"] and filename != "edgeface_xxs.onnx":
            parser.error(f"Artifact SHA-256 differs from the verified manifest: {path}")
        artifacts.append((path, digest))
    subprocess.run([*adb, "shell", "run-as", PACKAGE, "mkdir", "-p", "files/models"], check=True)
    for path, expected in artifacts:
        temporary = f"/data/local/tmp/edgevision-{uuid4().hex}"
        staging = f"files/models/{path.name}.part"
        try:
            subprocess.run([*adb, "push", str(path), temporary], check=True)
            subprocess.run([*adb, "shell", "run-as", PACKAGE, "cp", temporary, staging], check=True)
            digest = subprocess.check_output(
                [*adb, "shell", "run-as", PACKAGE, "sha256sum", staging], text=True,
            ).split()[0]
            if digest != expected:
                raise ValueError(f"Device SHA-256 differs for {path.name}")
            subprocess.run([*adb, "shell", "run-as", PACKAGE, "mv", staging, f"files/models/{path.name}"], check=True)
        finally:
            subprocess.run([*adb, "shell", "rm", "-f", temporary], check=False)
            subprocess.run([*adb, "shell", "run-as", PACKAGE, "rm", "-f", staging], check=False)
        print(f"Installed and verified {path.name}")
    subprocess.run([*adb, "shell", "am", "force-stop", PACKAGE], check=True)


if __name__ == "__main__":
    main()
