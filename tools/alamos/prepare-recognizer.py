#!/usr/bin/env python3
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tarfile
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[2]
MODEL = "sherpa-onnx-nemo-canary-180m-flash-en-es-de-fr-int8"
RELEASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download"
OUTPUT = ROOT / "os/vendor/alamos/apps/AlamosAgent/prebuilts/recognizer.aar"
DESCRIPTION = (f"Make {OUTPUT.relative_to(ROOT)}, the offline speech runtime and models of AlamosAgent "
               "for arm64 and x86_64, from pinned sherpa-onnx releases. "
               "The script checks the SHA-256 of each download and of the result. "
               "When the file is present and correct, the script does nothing.")
OUTPUT_SHA256 = "a4e659feb80c79f5c68500848d41e13198b2169bd6cef44a5d4cd20a9a8153ae"


def digest(path):
    hasher = hashlib.sha256()
    with path.open("rb") as src:
        for block in iter(lambda: src.read(1 << 20), b""):
            hasher.update(block)
    return hasher.hexdigest()


def fetch(directory, name, url, expected):
    dest = directory / name
    subprocess.run(["curl", "--fail", "--location", "--silent", "--show-error",
                    "--retry", "2", "--output", str(dest), url], check=True)
    if digest(dest) != expected:
        raise ValueError(f"Checksum mismatch for {name}")
    return dest


def prepare():
    if OUTPUT.is_file() and digest(OUTPUT) == OUTPUT_SHA256:
        return
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=OUTPUT.parent) as tmp:
        directory = Path(tmp)
        runtime = fetch(directory, "runtime.aar", f"{RELEASE}/v2.0.2/sherpa-onnx-2.0.2.aar",
                        "6420cfb86c2ef8462dadd77b2202b7430487bdfb2bc715e9ce2864871209a80e")
        model = fetch(directory, "model.tar.bz2", f"{RELEASE}/asr-models/{MODEL}.tar.bz2",
                      "7a38ed8b13f014ad632b09ff8d22e0c6f1359dd046af9235d281dfae841b9ab9")
        vad = fetch(directory, "vad.onnx", f"{RELEASE}/asr-models/silero_vad.onnx",
                    "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6")
        packaged = directory / "recognizer.aar"
        with zipfile.ZipFile(packaged, "w") as out, zipfile.ZipFile(runtime) as aar:
            libraries = [f"jni/{abi}/{lib}" for abi in ("arm64-v8a", "x86_64")
                         for lib in ("libsherpa-onnx-jni.so", "libonnxruntime.so")]
            for name in ["AndroidManifest.xml", "R.txt", "classes.jar", *libraries]:
                out.writestr(zipfile.ZipInfo(name), aar.read(name))
            out.writestr(zipfile.ZipInfo("assets/asr/vad.onnx"), vad.read_bytes())
            names = {"encoder.int8.onnx": "encoder.onnx", "decoder.int8.onnx": "decoder.onnx",
                     "tokens.txt": "tokens.txt"}
            with tarfile.open(model, "r|bz2") as archive:
                for member in archive:
                    prefix, _, name = member.name.partition("/")
                    if prefix == MODEL and name in names and member.isfile():
                        target = zipfile.ZipInfo("assets/asr/" + names.pop(name))
                        out.writestr(target, archive.extractfile(member).read())
            if names:
                raise ValueError(f"Missing model files: {list(names)}")
        actual = digest(packaged)
        if actual != OUTPUT_SHA256:
            raise ValueError(f"Unexpected packaged recognizer contents: {actual}")
        os.replace(packaged, OUTPUT)


if __name__ == "__main__":
    argparse.ArgumentParser(description=DESCRIPTION).parse_args()
    prepare()
