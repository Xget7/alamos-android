import hashlib
import json
import os
import re
import subprocess
import time
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

import paths

HOST_VARIABLE = "COMMERCIAL_VOICES_HOST"
KEY_VARIABLE = "COMMERCIAL_VOICES_KEY"
MODEL_VARIABLE = "COMMERCIAL_VOICES_MODEL"
KEYS_FILE_VARIABLE = "ALAMOS_WAKE_KEYS"
KEYS_FILE = paths.WORK / "keys.env"
SETTING_LINE = re.compile(r"^\s*(?:export\s+)?([A-Za-z0-9_]+)\s*=\s*(.+?)\s*$")
OUTPUT_FORMAT = "mp3_44100_128"
COST_HEADER = "character-cost"
SPEEDS = (0.88, 0.95, 1.0, 1.06, 1.14)
STABILITIES = (0.35, 0.55, 0.7)
SIMILARITY = 0.75
RETRIED_STATUS = (409, 429, 500, 502, 503, 504)
ACCOUNT_STATUS = (401, 402)
ATTEMPTS = 8
TIMEOUT_SECONDS = 60
SEED_RANGE = 100000
TRAIN = "train"
DEV = "dev"
TEST = "test"


class VoiceFailed(Exception):
    pass


class AccountFailed(Exception):
    pass


def setting(name):
    value = os.environ.get(name)
    if value:
        return value
    source = Path(os.environ.get(KEYS_FILE_VARIABLE, KEYS_FILE))
    if source.exists():
        for line in source.read_text().splitlines():
            match = SETTING_LINE.match(line)
            if match and match[1] == name:
                return match[2].split(" #", 1)[0].strip().strip('"').strip("'")
    raise SystemExit(f"{name} is not in the environment and not in {source}")


def key():
    return setting(KEY_VARIABLE)


def host():
    return setting(HOST_VARIABLE)


def model():
    return setting(MODEL_VARIABLE)


def call(path, body=None):
    data = None if body is None else json.dumps(body).encode()
    request = Request(host() + path, headers={"xi-api-key": key(), "Content-Type": "application/json"}, data=data)
    with urlopen(request, timeout=TIMEOUT_SECONDS) as response:
        return response.read(), response.headers


def get(path):
    return json.loads(call(path)[0])


def split_of(voice_id):
    bucket = int(hashlib.sha256(voice_id.encode()).hexdigest(), 16) % 10
    return TRAIN if bucket < 6 else DEV if bucket < 8 else TEST


def speak(voice_id, text, language, slug, target):
    seed = int(hashlib.sha256(slug.encode()).hexdigest(), 16) % SEED_RANGE
    body = {
        "text": text,
        "model_id": model(),
        "language_code": language,
        "seed": seed,
        "voice_settings": {
            "speed": SPEEDS[seed % len(SPEEDS)],
            "stability": STABILITIES[seed % len(STABILITIES)],
            "similarity_boost": SIMILARITY,
        },
    }
    for attempt in range(ATTEMPTS):
        try:
            audio, headers = call(f"/v1/text-to-speech/{voice_id}?output_format={OUTPUT_FORMAT}", body)
            break
        except HTTPError as error:
            if error.code in ACCOUNT_STATUS:
                raise AccountFailed(f"{error.code}: {error.read()[:200]!r}") from error
            if error.code not in RETRIED_STATUS or attempt == ATTEMPTS - 1:
                raise VoiceFailed(f"{error.code}: {error.read()[:200]!r}") from error
            time.sleep(min(12, 2 + attempt))
    part = target.with_suffix(".part.wav")
    subprocess.run(
        ["ffmpeg", "-loglevel", "error", "-y", "-i", "pipe:0", "-ar", str(paths.SAMPLE_RATE), "-ac", "1",
         "-c:a", "pcm_s16le", str(part)],
        input=audio, check=True)
    part.replace(target)
    return int(headers.get(COST_HEADER) or 0)
