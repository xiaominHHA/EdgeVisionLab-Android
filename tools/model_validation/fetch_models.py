"""Download model artifacts into an ignored directory for local evaluation."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import urllib.request
import zipfile


def sha256(path):
    with path.open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=Path(".local/models"))
    args = parser.parse_args()
    policy = json.loads((Path(__file__).with_name("model_manifest.json")).read_text(encoding="utf-8"))
    args.output.mkdir(parents=True, exist_ok=True)
    for model in policy:
        target = args.output / model["download_file"]
        if target.is_file() and sha256(target) == model["download_sha256"]:
            print(f"Verified {target}")
            continue
        partial = target.with_suffix(target.suffix + ".part")
        with urllib.request.urlopen(model["download_url"], timeout=60) as source:
            source_to_file(source, partial)
        if "archive_member" in model:
            extracted = partial.with_suffix(".extract")
            with zipfile.ZipFile(partial) as archive, archive.open(model["archive_member"]) as member:
                source_to_file(member, extracted)
            extracted.replace(partial)
        if sha256(partial) != model["download_sha256"]:
            raise ValueError(f"SHA-256 mismatch for {target}")
        partial.replace(target)
        print(f"Verified {target}")


def source_to_file(source, destination):
    with destination.open("wb") as file:
        shutil.copyfileobj(source, file)
    return destination


if __name__ == "__main__":
    main()
