import json
import sys
import wave
from concurrent.futures import ProcessPoolExecutor
from io import BytesIO
from math import gcd

import numpy as np
from scipy.io import wavfile
from scipy.signal import resample_poly

import paths
import wake_phrase

SOURCE = "piper"
VOICE = "en_US-libritts_r-medium.onnx"
SPEAKERS = 904
WORKERS = 10
SLOWEST_LENGTH_SCALE = 0.85
LENGTH_SCALE_STEP = 0.035
LENGTH_SCALES = 10
SILENCE_FLOOR = 15
SILENCE_SHARE = 0.015
_voice = None


def trimmed(pcm, rate):
    factor = gcd(rate, paths.SAMPLE_RATE)
    pcm = resample_poly(pcm.astype("float32"), paths.SAMPLE_RATE // factor, rate // factor)
    active = np.flatnonzero(np.abs(pcm) > max(SILENCE_FLOOR, np.max(np.abs(pcm)) * SILENCE_SHARE))
    if not len(active):
        return None
    return np.clip(pcm[active[0]:active[-1] + 1], -32768, 32767).astype("int16")


def render_speaker(job):
    global _voice
    from piper import PiperVoice, SynthesisConfig

    phrase_id, speaker = job
    phrase = wake_phrase.load(phrase_id)
    if _voice is None:
        _voice = PiperVoice.load(paths.VOICES / VOICE)
    spelling = wake_phrase.english_voice_spelling(phrase, speaker)
    rows = []
    for index, row in enumerate(wake_phrase.texts_for(phrase, speaker, wake_phrase.ENGLISH, spelling)):
        buffer = BytesIO()
        scale = SLOWEST_LENGTH_SCALE + LENGTH_SCALE_STEP * ((speaker + index) % LENGTH_SCALES)
        with wave.open(buffer, "wb") as target:
            _voice.synthesize_wav(row.text, target, SynthesisConfig(speaker_id=speaker, length_scale=scale))
        buffer.seek(0)
        rate, pcm = wavfile.read(buffer)
        pcm = trimmed(pcm, rate)
        if pcm is None:
            continue
        name = f"{speaker:03d}-{index:02d}.wav"
        wavfile.write(paths.clips(phrase_id, SOURCE) / name, paths.SAMPLE_RATE, pcm)
        rows.append({
            "file": f"{SOURCE}/{name}", "voice_id": f"{SOURCE}-{speaker}", "source": SOURCE,
            "language": wake_phrase.ENGLISH, "spelling": spelling if row.positive else None,
            "kind": row.kind, "positive": row.positive, "text": row.text})
    return rows


def main(phrase_id, speakers):
    paths.clips(phrase_id, SOURCE).mkdir(parents=True, exist_ok=True)
    jobs = [(phrase_id, speaker) for speaker in range(speakers)]
    with ProcessPoolExecutor(WORKERS) as pool:
        rows = [row for part in pool.map(render_speaker, jobs, chunksize=8) for row in part]
    paths.manifest(phrase_id, SOURCE).write_text(json.dumps(rows, ensure_ascii=False))
    print("clips", len(rows), "true", sum(row["positive"] for row in rows))


if __name__ == "__main__":
    main(sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else SPEAKERS)
