#!/usr/bin/env python3
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[2]
VERSION = "1.28.0"
PACKAGE = (f"https://api.nuget.org/v3-flatcontainer/microsoft.ml.onnxruntime/{VERSION}/"
           f"microsoft.ml.onnxruntime.{VERSION}.nupkg")
PACKAGE_SHA256 = "769d1d3ea8ab6cd69f737c9dd4d4462aa4ad0ccfa106eaf506efc40d7bead5db"
OUTPUT = ROOT / "os/vendor/alamos/native/alamos_wake/tests/runtime"
DESCRIPTION = (f"Put the ONNX Runtime {VERSION} host libraries for the Mac and the Linux builder in "
               f"{OUTPUT.relative_to(ROOT)}, where the alamos_wake host tests load them. "
               "The libraries come from the official NuGet package, and the script checks the SHA-256 "
               "of the package and of each library. When the libraries are present and correct, "
               "the script does nothing.")
LIBRARIES = {
    "runtimes/osx-arm64/native/libonnxruntime.dylib":
        "244e53902258550e4b3afc3231c3cf8ba860173fc47a1fb572082ed822e6973f",
    "runtimes/linux-x64/native/libonnxruntime.so":
        "1461ef7cc3d9e49982591721683cc3e3a55580aeca9a5254e7aac47b75ee4bab",
}


def digest(path):
    hasher = hashlib.sha256()
    with path.open("rb") as src:
        for block in iter(lambda: src.read(1 << 20), b""):
            hasher.update(block)
    return hasher.hexdigest()


def prepare():
    targets = {OUTPUT / Path(name).name: sha for name, sha in LIBRARIES.items()}
    if all(path.is_file() and digest(path) == sha for path, sha in targets.items()):
        return
    OUTPUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=OUTPUT) as tmp:
        package = Path(tmp) / "onnxruntime.nupkg"
        subprocess.run(["curl", "--fail", "--location", "--silent", "--show-error",
                        "--retry", "2", "--output", str(package), PACKAGE], check=True)
        if digest(package) != PACKAGE_SHA256:
            raise ValueError("Checksum mismatch for the ONNX Runtime package")
        with zipfile.ZipFile(package) as archive:
            for name, sha in LIBRARIES.items():
                extracted = Path(tmp) / Path(name).name
                extracted.write_bytes(archive.read(name))
                if digest(extracted) != sha:
                    raise ValueError(f"Unexpected contents of {name}: {digest(extracted)}")
                extracted.replace(OUTPUT / extracted.name)


if __name__ == "__main__":
    argparse.ArgumentParser(description=DESCRIPTION).parse_args()
    prepare()
