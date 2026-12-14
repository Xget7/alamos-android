#!/usr/bin/env python3
"""Prepare the native transcription API without the optional AndroidX UI components."""
import hashlib
import io
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

VERSION = "0.1.6"
SHA256 = "65282ac1a1381ee99ecf1190f9059c9ef41684e8afb3fea90db8ca150865b52d"
URL = f"https://repo.maven.apache.org/maven2/ai/moonshine/moonshine-voice/{VERSION}/moonshine-voice-{VERSION}.aar"
ROOT = Path(__file__).resolve().parents[2]
OUTPUT = ROOT / "os/vendor/alamos/apps/AlamosAgent/prebuilts/moonshine.aar"
OUTPUT_HASH = "aab3f9e2eb52b0694309e2a2743c6a42de3b891aa169259eaf0760f199ff1cef"
CLASSES = ("JNI", "TranscriberOption", "Transcript", "TranscriptLine", "WordTiming",
           "SpeakerSpan", "SpeechClip", "TtsChunk", "TtsSynthesisResult")


def prepare():
    if OUTPUT.exists() and hashlib.sha256(OUTPUT.read_bytes()).hexdigest() == OUTPUT_HASH:
        return
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=OUTPUT.parent) as tmp:
        source = Path(tmp) / "source.aar"
        result = Path(tmp) / "runtime.aar"
        subprocess.run(["curl", "-fsSL", "--retry", "2", URL, "-o", str(source)], check=True)
        if hashlib.sha256(source.read_bytes()).hexdigest() != SHA256:
            raise ValueError("Unexpected Moonshine release")
        with zipfile.ZipFile(source) as aar, zipfile.ZipFile(result, "w") as out:
            out.writestr(zipfile.ZipInfo("AndroidManifest.xml"), b'<manifest package="ai.moonshine.voice"/>')
            out.writestr(zipfile.ZipInfo("R.txt"), b"")
            api = io.BytesIO()
            with zipfile.ZipFile(io.BytesIO(aar.read("classes.jar"))) as original, zipfile.ZipFile(api, "w") as jar:
                for cls in CLASSES:
                    name = f"ai/moonshine/voice/{cls}.class"
                    jar.writestr(zipfile.ZipInfo(name), original.read(name))
            out.writestr(zipfile.ZipInfo("classes.jar"), api.getvalue())
            for abi in ("arm64-v8a", "x86_64"):
                for lib in ("libmoonshine.so", "libmoonshine-jni.so", "libonnxruntime.so"):
                    name = f"jni/{abi}/{lib}"
                    blob = aar.read(name)
                    original, private = b"libonnxruntime.so\0", b"libmoonruntime.so\0"
                    if blob.count(original) != 1 or len(private) != len(original):
                        raise ValueError(f"Unexpected ELF dependency in {name}")
                    out.writestr(zipfile.ZipInfo(name.replace("libonnxruntime", "libmoonruntime")),
                                 blob.replace(original, private))
        actual = hashlib.sha256(result.read_bytes()).hexdigest()
        if actual != OUTPUT_HASH:
            raise ValueError(f"Unexpected Moonshine package: {actual}")
        os.replace(result, OUTPUT)


if __name__ == "__main__":
    prepare()
