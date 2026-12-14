import json
import shutil
import sys
import wave
from concurrent.futures import ProcessPoolExecutor
from io import BytesIO
from itertools import product
from pathlib import Path

from scipy.io import wavfile

import commercial_voices
import fetch_shared
import paths
import render_commercial
import render_piper
import wake_phrase

FOLDER = "detector-positives"
MANIFEST = "detector-positives.json"
PIPER = "piper"
CLIPS_PER_LANGUAGE = 1000
LENGTH_SCALES = (0.8, 0.9, 1.0, 1.1, 1.2, 1.3)
NOISE_SCALES = (0.5, 0.667, 0.8, 1.0)
NOISE_W_SCALES = (0.6, 0.8, 1.0)
SETTINGS = tuple(product(LENGTH_SCALES, NOISE_SCALES, NOISE_W_SCALES))
WORKERS = 4
LONGEST_SECONDS = 1.45


def folder(phrase_id):
    return paths.phrase_work(phrase_id) / FOLDER


def speakers(language):
    voices = paths.VOICES / language
    found = []
    for name in fetch_shared.LANGUAGE_VOICE_FILES[language]:
        config = json.loads((voices / (name + ".json")).read_text(encoding="utf-8"))
        found += [(name, speaker) for speaker in range(config.get("num_speakers", 1))]
    return found


def fits(pcm):
    return pcm is not None and len(pcm) <= LONGEST_SECONDS * paths.SAMPLE_RATE


def render_voice(job):
    from piper import PiperVoice, SynthesisConfig

    phrase_id, language, name, clips = job
    phrase = wake_phrase.load(phrase_id)
    voice = PiperVoice.load(paths.VOICES / language / name)
    rows = []
    for index, speaker, setting in clips:
        length, noise, noise_w = SETTINGS[setting]
        settings = SynthesisConfig(speaker_id=speaker if voice.config.num_speakers > 1 else None,
                                   length_scale=length, noise_scale=noise, noise_w_scale=noise_w)
        buffer = BytesIO()
        with wave.open(buffer, "wb") as target:
            voice.synthesize_wav(phrase.spoken[language], target, settings)
        buffer.seek(0)
        rate, pcm = wavfile.read(buffer)
        pcm = render_piper.trimmed(pcm, rate)
        if not fits(pcm):
            continue
        file = f"{PIPER}-{language}-{index:04d}.wav"
        wavfile.write(folder(phrase_id) / file, paths.SAMPLE_RATE, pcm)
        rows.append({"file": file, "source": PIPER, "language": language, "voice_id": f"{Path(name).stem}-{speaker}",
                     "text": phrase.spoken[language]})
    return rows


def piper_rows(phrase):
    jobs = []
    for language in fetch_shared.LANGUAGE_VOICE_FILES:
        if language not in phrase.spoken:
            continue
        found = speakers(language)
        per_voice = {}
        for index in range(CLIPS_PER_LANGUAGE):
            name, speaker = found[index % len(found)]
            setting = (index // len(found)) % len(SETTINGS)
            per_voice.setdefault(name, []).append((index, speaker, setting))
        jobs += [(phrase.id, language, name, clips) for name, clips in per_voice.items()]
    with ProcessPoolExecutor(WORKERS) as pool:
        return [row for part in pool.map(render_voice, jobs) for row in part]


def commercial_rows(phrase):
    rows = []
    for row in json.loads(paths.manifest(phrase.id, render_commercial.SOURCE).read_text()):
        if row["split"] != commercial_voices.TRAIN or not row["positive"] or row["kind"] != wake_phrase.ISOLATED:
            continue
        rate, pcm = wavfile.read(paths.phrase_work(phrase.id) / "clips" / row["file"])
        pcm = render_piper.trimmed(pcm, rate)
        if not fits(pcm):
            continue
        file = f"{render_commercial.SOURCE}-{row['file'].split('/')[-1]}"
        wavfile.write(folder(phrase.id) / file, paths.SAMPLE_RATE, pcm)
        rows.append({"file": file, "source": render_commercial.SOURCE, "language": row["language"],
                     "voice_id": row["voice_id"], "group": row.get("group"), "text": row["text"]})
    return rows


def main(phrase_id):
    phrase = wake_phrase.load(phrase_id)
    target = folder(phrase_id)
    if target.exists():
        shutil.rmtree(target)
    target.mkdir(parents=True)
    rows = piper_rows(phrase) + commercial_rows(phrase)
    (target / MANIFEST).write_text(json.dumps(rows, ensure_ascii=False))
    counts = {}
    for row in rows:
        key = f"{row['source']} {row['language']}"
        counts[key] = counts.get(key, 0) + 1
    print("clips", len(rows), counts, flush=True)


if __name__ == "__main__":
    main(sys.argv[1])
