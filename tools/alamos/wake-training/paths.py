import os
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
WORK_VARIABLE = "ALAMOS_WAKE_WORK"
WORK = Path(os.environ.get(WORK_VARIABLE, ROOT / ".build" / "wake-training"))
SHARED = WORK / "shared"
VOICES = SHARED / "voices"
ROOMS = SHARED / "rooms"
NOISE = SHARED / "noise"
LIBRISPEECH = SHARED / "librispeech" / "LibriSpeech"
EMBEDDING_MODULE = SHARED / "speech-embedding-module"
EMBEDDING_MODEL = SHARED / "speech_embedding.onnx"
REPLAY = ROOT / ".build" / "alamos-mac" / "host" / "alamos_wake_cascade_replay"
VERIFIER_RUNTIME = ROOT / "os" / "vendor" / "alamos" / "native" / "alamos_wake" / "tests" / "runtime" / "libonnxruntime.dylib"
SAMPLE_RATE = 16000


def phrase_work(phrase_id):
    return WORK / phrase_id


def detector_model(phrase_id):
    return phrase_work(phrase_id) / "detector" / f"{phrase_id}.tflite"


def clips(phrase_id, source):
    return phrase_work(phrase_id) / "clips" / source


def manifest(phrase_id, source):
    return phrase_work(phrase_id) / "clips" / f"{source}.json"


def windows(phrase_id, source):
    return phrase_work(phrase_id) / "windows" / f"{source}.npz"


def embeddings(phrase_id, source):
    return phrase_work(phrase_id) / "embeddings" / f"{source}.npz"


def verifier(phrase_id):
    return phrase_work(phrase_id) / "verifier"
