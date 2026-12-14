import io
import json
import random
import subprocess
import sys
import wave
from concurrent.futures import ProcessPoolExecutor

import numpy as np

import commercial_voices
import paths
import wake_phrase

CUTOFF = 0.5
SLIDING_WINDOW = 3
FEATURE_STEP_MS = 10
SPAN = 2 * paths.SAMPLE_RATE
LEAD_SECONDS = 4
TAIL_SECONDS = 1
WORKERS = 11
PIPER = "piper"
COMMERCIAL = "commercial"
SPEECH = "speech"
SPEECH_TRAIN = "speech-train"
TRAIN_PASSES = {PIPER: 2, COMMERCIAL: 3}
PIPER_TRAIN_SPEAKERS = 700
PIPER_DEV_SPEAKERS = 800
NOISE_BED = {commercial_voices.TRAIN: "training", commercial_voices.DEV: "selection",
             commercial_voices.TEST: "holdout"}
ROOM_SPLITS = (commercial_voices.TRAIN, commercial_voices.TRAIN, commercial_voices.TRAIN,
               commercial_voices.DEV, commercial_voices.TEST)
SPEECH_SETS = {"dev-clean": commercial_voices.TRAIN, "dev-other": commercial_voices.TRAIN,
               "test-clean": commercial_voices.DEV, "test-other": commercial_voices.TEST}
SPEECH_TRAIN_SETS = {"train-clean-100": commercial_voices.TRAIN}
SILENT_SHARE = 0.1
NOISE_FLOOR = (2, 60)
NOISE_BED_SHARE = 0.7
SPEECH_OVER_BED_DB = (8, 30)
GAIN_DB = (-20, 3)
ROOM_SHARE = 0.6
LEAD_JITTER_SECONDS = (0.2, 1.5)
FIRE_AFTER_START_SECONDS = 0.2
FIRE_AFTER_END_SECONDS = 0.7
LONGEST_WAKE_SECONDS = 2.2
FORCED_AFTER_END_SECONDS = (0.1, 0.4)
STREAM_LEAD_LEVEL = 20
_noise = {}
_rooms = {}


def rooms(split):
    if not _rooms:
        import soundfile

        for index, file in enumerate(sorted(paths.ROOMS.glob("*.wav"))):
            response = soundfile.read(file, dtype="float32")[0]
            _rooms.setdefault(ROOM_SPLITS[index % len(ROOM_SPLITS)], []).append(
                response / (np.abs(response).max() + 1e-9))
    return _rooms[split]


def in_room(speech, split, choice):
    from scipy.signal import fftconvolve

    wet = fftconvolve(speech, choice.choice(rooms(split)))[:len(speech)]
    level = np.sqrt(np.mean(speech ** 2)) / (np.sqrt(np.mean(wet ** 2)) + 1e-6)
    return (wet * level).astype("float32")


def piper_split(voice_id):
    speaker = int(voice_id.split("-")[1])
    if speaker < PIPER_TRAIN_SPEAKERS:
        return commercial_voices.TRAIN
    return commercial_voices.DEV if speaker < PIPER_DEV_SPEAKERS else commercial_voices.TEST


def noise(split):
    if split not in _noise:
        with wave.open(str(paths.NOISE / f"{NOISE_BED[split]}-environment.wav")) as source:
            _noise[split] = np.frombuffer(source.readframes(source.getnframes()), "int16").astype("float32")
    return _noise[split]


def triggers(detector, pcm):
    replay = subprocess.run(
        [paths.REPLAY, detector, str(FEATURE_STEP_MS), str(CUTOFF), str(SLIDING_WINDOW)],
        input=pcm.astype("<i2").tobytes(), capture_output=True, check=True)
    return [int(line.split()[0]) for line in replay.stdout.decode().splitlines() if line.strip()]


def background(length, split, choice, speech_level):
    floor = 0.0 if choice.random() < SILENT_SHARE else choice.uniform(*NOISE_FLOOR)
    bed = np.random.default_rng(choice.getrandbits(32)).normal(0, floor, length).astype("float32")
    if choice.random() < NOISE_BED_SHARE:
        source = noise(split)
        start = choice.randrange(0, len(source) - length) if len(source) > length else 0
        part = np.resize(source[start:start + length], length)
        level = np.sqrt(np.mean(part ** 2)) + 1e-6
        bed += part * (speech_level / (10 ** (choice.uniform(*SPEECH_OVER_BED_DB) / 20))) / level
    return bed


def mixed(row, pcm, choice, varied):
    speech = pcm * (10 ** (choice.uniform(*GAIN_DB) / 20) if varied else 1.0)
    if varied and choice.random() < ROOM_SHARE:
        speech = in_room(speech, row["split"], choice)
    lead = LEAD_SECONDS * paths.SAMPLE_RATE + int(choice.uniform(*LEAD_JITTER_SECONDS) * paths.SAMPLE_RATE)
    total = lead + len(speech) + TAIL_SECONDS * paths.SAMPLE_RATE
    mix = background(total, row["split"], choice, np.sqrt(np.mean(speech ** 2)) + 1e-6)
    mix[lead:lead + len(speech)] += speech
    return np.clip(mix, -32768, 32767).astype("int16"), lead, len(speech)


def clip_job(job):
    detector, row, pcm, passes = job
    choice = random.Random(row["file"])
    pcm = pcm.astype("float32")
    found = []
    for index in range(passes):
        varied = index > 0 or row["split"] != commercial_voices.TRAIN
        mix, lead, length = mixed(row, pcm, choice, varied)
        fired = triggers(detector, mix)
        kept = []
        if row["positive"]:
            for sample in fired[:1]:
                after_start = (sample - lead) / paths.SAMPLE_RATE
                latest = min(length / paths.SAMPLE_RATE, LONGEST_WAKE_SECONDS) + FIRE_AFTER_END_SECONDS
                if FIRE_AFTER_START_SECONDS <= after_start <= latest:
                    kept.append((sample, 0))
        else:
            kept = [(sample, 0) for sample in fired]
            if not fired and row["kind"] == wake_phrase.NEAR:
                forced = lead + length + int(choice.uniform(*FORCED_AFTER_END_SECONDS) * paths.SAMPLE_RATE)
                kept = [(min(forced, len(mix)), 1)]
        for sample, forced in kept:
            if sample < SPAN:
                continue
            found.append(({**row, "pass": index, "forced": forced,
                           "fired_s": round((sample - lead) / paths.SAMPLE_RATE, 3), "fires": len(fired)},
                          mix[sample - SPAN:sample].copy()))
    return found


def stream_job(job):
    import soundfile

    detector, row, files = job
    pcm = np.concatenate([soundfile.read(file, dtype="int16")[0] for file in files])
    lead = np.random.default_rng(len(pcm)).normal(0, STREAM_LEAD_LEVEL, LEAD_SECONDS * paths.SAMPLE_RATE).astype("int16")
    mix = np.concatenate([lead, pcm])
    found = [({**row, "pass": 0, "forced": 0, "fired_s": round((sample - len(lead)) / paths.SAMPLE_RATE, 3),
               "fires": 1}, mix[sample - SPAN:sample].copy())
             for sample in triggers(detector, mix) if sample >= SPAN]
    return found, len(pcm) / paths.SAMPLE_RATE


def read_clip(path):
    with wave.open(io.BytesIO(path.read_bytes())) as source:
        assert (source.getnchannels(), source.getsampwidth(), source.getframerate()) == (1, 2, paths.SAMPLE_RATE)
        return np.frombuffer(source.readframes(source.getnframes()), "int16")


def save(phrase_id, source, results):
    rows = [row for row, _ in results]
    target = paths.windows(phrase_id, source)
    target.parent.mkdir(parents=True, exist_ok=True)
    stacked = np.stack([window for _, window in results]) if results else np.zeros((0, SPAN), "int16")
    np.savez_compressed(target, x=stacked, meta=json.dumps(rows, ensure_ascii=False))
    print(source, len(rows), "windows", flush=True)


def report_keys(row):
    key = f"{row['split']} {row['language']}"
    return [key, f"{key} {row['group']}"] if row.get("group") else [key]


def wake_report(rows, found):
    asked, fired = {}, {}
    for row in rows:
        if row["positive"]:
            for key in report_keys(row):
                asked[key] = asked.get(key, 0) + 1
    for row, _ in found:
        if row["positive"] and row["pass"] == 0:
            for key in report_keys(row):
                fired[key] = fired.get(key, 0) + 1
    for key in sorted(asked):
        print(f"wake clips that triggered on the first pass, {key}: {fired.get(key, 0)}/{asked[key]}", flush=True)


def clip_rows(phrase_id, source):
    rows = json.loads(paths.manifest(phrase_id, source).read_text())
    for row in rows:
        split = piper_split(row["voice_id"]) if source == PIPER else commercial_voices.split_of(row["voice_id"])
        row.setdefault("split", split)
    return rows


def speech_jobs(detector, sets):
    jobs = []
    for name, split in sets.items():
        for chapter in sorted((paths.LIBRISPEECH / name).glob("*/*")):
            row = {"file": f"{SPEECH}/{name}/{chapter.parent.name}/{chapter.name}",
                   "voice_id": f"{SPEECH}-{chapter.parent.name}", "source": f"{SPEECH}-{name}", "kind": SPEECH,
                   "positive": False, "text": None, "language": wake_phrase.ENGLISH, "split": split}
            jobs.append((detector, row, sorted(chapter.glob("*.flac"))))
    return jobs


def main(phrase_id, source):
    detector = str(paths.detector_model(phrase_id))
    with ProcessPoolExecutor(WORKERS) as pool:
        if source in TRAIN_PASSES:
            rows = clip_rows(phrase_id, source)
            jobs = [(detector, row, read_clip(paths.phrase_work(phrase_id) / "clips" / row["file"]),
                     TRAIN_PASSES[source] if row["split"] == commercial_voices.TRAIN else 1) for row in rows]
            found = [item for part in pool.map(clip_job, jobs, chunksize=8) for item in part]
            wake_report(rows, found)
        else:
            jobs = speech_jobs(detector, SPEECH_TRAIN_SETS if source == SPEECH_TRAIN else SPEECH_SETS)
            results = list(pool.map(stream_job, jobs, chunksize=2))
            hours = {}
            for (_, row, _), (_, seconds) in zip(jobs, results):
                hours[row["source"]] = hours.get(row["source"], 0) + seconds / 3600
            print("hours", {name: round(value, 2) for name, value in hours.items()}, flush=True)
            found = [item for part, _ in results for item in part]
        save(phrase_id, source, found)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
