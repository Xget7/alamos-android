import csv
import hashlib
import json
import subprocess
import sys
import tarfile
import tempfile
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.request import urlopen

import paths
import render_piper

VOICE = "voice"
LANGUAGE_VOICES = "language-voices"
NOISE = "noise"
ROOMS = "rooms"
SPEECH = "speech"
SPEECH_TRAIN = "speech-train"
EMBEDDING = "embedding"
VOICE_SOURCE = ("https://huggingface.co/rhasspy/piper-voices/resolve/42301ec547bc2939386cf0ae9f9050ca05b1d3af"
                "/en/en_US/libritts_r/medium/")
VOICE_SHA256 = "10bb85e071d616fcf4071f369f1799d0491492ab3c5d552ec19fb548fac13195"
VOICES_ROOT = "https://huggingface.co/rhasspy/piper-voices/resolve/42301ec547bc2939386cf0ae9f9050ca05b1d3af/"
LANGUAGE_VOICE_FILES = {
    "es": {
        "es_ES-carlfm-x_low.onnx": ("es/es_ES/carlfm/x_low/",
                                    "d69677323a907cd4963f42b29c20a98b5d6bfa7f3e64df339915e4650c00d125"),
        "es_ES-davefx-medium.onnx": ("es/es_ES/davefx/medium/",
                                     "d2c9224e122321aac3c33343957fff4d0f465226cb74c66b0f520ca3f8c0dd07"),
        "es_ES-sharvard-medium.onnx": ("es/es_ES/sharvard/medium/",
                                       "234dc4cf0fdb53ccb76b9b2c4d7ef1330364762674c1b78c1b62d8608c528a54"),
        "es_MX-ald-medium.onnx": ("es/es_MX/ald/medium/",
                                  "6ca4b9bc22b3fa19792c212822186fa0f34cb73c1bdced6be83e4038aa946e10"),
        "es_MX-claude-high.onnx": ("es/es_MX/claude/high/",
                                   "3ef40a71ea63852cd8ab7e6fa7d2ecdcfa67a0b47c9c48e3f10e02ee02083ea0"),
        "es_AR-daniela-high.onnx": ("es/es_AR/daniela/high/",
                                    "7ceb1fc0dab349418c5b54a639ae9ee595212d7c9ea422220d8419163d5cc985"),
    },
}
NOISE_SOURCE = "https://raw.githubusercontent.com/karolpiczak/ESC-50/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6"
NOISE_FOLDS = {"1": "training", "2": "validation", "3": "testing", "4": "selection", "5": "holdout"}
NOISE_CLIPS_PER_CATEGORY = {"training": 4}
NOISE_CLIPS_PER_OTHER_CATEGORY = 1
ROOMS_REPOSITORY = "davidscripka/MIT_environmental_impulse_responses"
ROOMS_COMMIT = "b824a1ef2821f112fda0b9cb26e4278c62b425bb"
ROOMS_LISTING = f"https://huggingface.co/api/datasets/{ROOMS_REPOSITORY}/tree/{ROOMS_COMMIT}/16khz?limit=1000"
ROOMS_SOURCE = f"https://huggingface.co/datasets/{ROOMS_REPOSITORY}/resolve/{ROOMS_COMMIT}/"
SPEECH_SOURCE = "https://www.openslr.org/resources/12/"
SPEECH_SETS = ("dev-clean", "dev-other", "test-clean", "test-other")
SPEECH_TRAIN_SETS = ("train-clean-100",)
EMBEDDING_SOURCE = "https://tfhub.dev/google/speech_embedding/1?tf-hub-format=compressed"
DOWNLOADS = 8


def fetch(url, target):
    part = target.with_name(target.name + ".part")
    subprocess.run(["curl", "-fLsS", "--retry", "2", url, "-o", str(part)], check=True)
    part.replace(target)


def voice():
    paths.VOICES.mkdir(parents=True, exist_ok=True)
    for name in (render_piper.VOICE, render_piper.VOICE + ".json"):
        if not (paths.VOICES / name).exists():
            fetch(VOICE_SOURCE + name, paths.VOICES / name)
    found = hashlib.sha256((paths.VOICES / render_piper.VOICE).read_bytes()).hexdigest()
    if found != VOICE_SHA256:
        sys.exit(f"{render_piper.VOICE} has the checksum {found}, not {VOICE_SHA256}")


def language_voices():
    for language, files in LANGUAGE_VOICE_FILES.items():
        folder = paths.VOICES / language
        folder.mkdir(parents=True, exist_ok=True)
        for name, (source, checksum) in files.items():
            for part in (name, name + ".json"):
                if not (folder / part).exists():
                    fetch(VOICES_ROOT + source + part, folder / part)
            found = hashlib.sha256((folder / name).read_bytes()).hexdigest()
            if found != checksum:
                sys.exit(f"{name} has the checksum {found}, not {checksum}")


def noise():
    paths.NOISE.mkdir(parents=True, exist_ok=True)
    listing = paths.NOISE / "esc50.csv"
    fetch(NOISE_SOURCE + "/meta/esc50.csv", listing)
    fetch(NOISE_SOURCE + "/LICENSE", paths.NOISE / "ESC-10-LICENSE")
    parts, counts = defaultdict(list), defaultdict(int)
    with listing.open() as rows:
        for row in csv.DictReader(rows):
            if row["esc10"] != "True":
                continue
            part = NOISE_FOLDS[row["fold"]]
            key = (part, row["category"])
            if counts[key] < NOISE_CLIPS_PER_CATEGORY.get(part, NOISE_CLIPS_PER_OTHER_CATEGORY):
                parts[part].append(row["filename"])
                counts[key] += 1
    with tempfile.TemporaryDirectory() as scratch:
        scratch = Path(scratch)
        names = [name for group in parts.values() for name in group]
        with ThreadPoolExecutor(DOWNLOADS) as pool:
            list(pool.map(lambda name: fetch(f"{NOISE_SOURCE}/audio/{name}", scratch / name), names))
        for part, files in parts.items():
            order = scratch / "files.txt"
            order.write_text("".join(f"file '{name}'\n" for name in files))
            subprocess.run(
                ["ffmpeg", "-v", "error", "-y", "-f", "concat", "-safe", "0", "-i", str(order),
                 "-ar", str(paths.SAMPLE_RATE), "-ac", "1", str(paths.NOISE / f"{part}-environment.wav")],
                check=True)
            (paths.NOISE / f"{part}-environment-sources.txt").write_text("\n".join(files) + "\n")


def rooms():
    paths.ROOMS.mkdir(parents=True, exist_ok=True)
    with urlopen(ROOMS_LISTING) as response:
        listing = json.load(response)
    names = [item["path"] for item in listing if item["path"].endswith(".wav")]
    with ThreadPoolExecutor(DOWNLOADS) as pool:
        list(pool.map(lambda name: fetch(ROOMS_SOURCE + name, paths.ROOMS / Path(name).name), names))


def archive(url, target):
    target.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=target) as scratch:
        packed = Path(scratch) / "archive.tar.gz"
        fetch(url, packed)
        with tarfile.open(packed) as source:
            source.extractall(target, filter="data")


def speech(sets):
    for name in sets:
        if not (paths.LIBRISPEECH / name).exists():
            archive(f"{SPEECH_SOURCE}{name}.tar.gz", paths.LIBRISPEECH.parent)


def embedding():
    if not (paths.EMBEDDING_MODULE / "saved_model.pb").exists():
        archive(EMBEDDING_SOURCE, paths.EMBEDDING_MODULE)


STEPS = {VOICE: voice, LANGUAGE_VOICES: language_voices, NOISE: noise, ROOMS: rooms, SPEECH: lambda: speech(SPEECH_SETS),
         SPEECH_TRAIN: lambda: speech(SPEECH_TRAIN_SETS), EMBEDDING: embedding}

if __name__ == "__main__":
    for step in sys.argv[1:] or list(STEPS):
        STEPS[step]()
        print("ready", step, flush=True)
