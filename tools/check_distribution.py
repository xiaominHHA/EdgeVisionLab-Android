"""Catch accidentally tracked private assets and packaged weights before release."""
import argparse
import subprocess
from pathlib import Path, PurePosixPath
from zipfile import ZipFile

PRIVATE = set("""
.onnx .pt .pth .tflite .ckpt .safetensors .h5 .npy .npz .f32 .db .sqlite .sqlite3
.enc .keystore .jks .p12 .pem .key .mp4 .mov .webm .avi .jpg .jpeg .heic .bmp
.perfetto-trace .csv .apk .aab .apks .zip .bundle .hprof .log
.heif .avif .gif .mkv .m4v .wav .mp3 .m4a .pfx .tar .gz .7z .rar
""".split())


def check(name, apk=False):
    path = PurePosixPath(name.lower())
    if path.suffix.startswith((".db-", ".sqlite-", ".sqlite3-")):
        return False
    if path.suffix in PRIVATE or ".local" in path.parts or path.name in {
        ".env", "local.properties", "secrets.properties", "key.properties", "id_rsa", "id_ed25519"
    }:
        return False
    if path.name.startswith(".env.") and path.name != ".env.example":
        return False
    if path.suffix in {".png", ".webp"}:
        return apk and path.parts[0] == "res"
    return True


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path)
    args = parser.parse_args()
    paths = subprocess.check_output(["git", "ls-files", "-z"]).decode().split("\0")
    rejected = [name for name in paths if name and not check(name)]
    if args.apk:
        with ZipFile(args.apk) as archive:
            rejected.extend(name for name in archive.namelist() if not check(name, apk=True))
    if rejected:
        raise SystemExit(f"Review private or binary assets: {rejected}")
    print("No blocked filenames in the checked distribution. Review contents and history separately.")
