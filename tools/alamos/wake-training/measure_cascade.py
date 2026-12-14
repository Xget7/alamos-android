import json
import random
import subprocess
import sys
from concurrent.futures import ProcessPoolExecutor

import numpy as np

import commercial_voices
import mine_triggers
import paths

WORKERS = 10
TEST_SPEECH_SET = "test-other"
RESULT = "cascade-test.json"


def replay(arguments, pcm):
    played = subprocess.run([paths.REPLAY, *arguments], input=pcm.astype("<i2").tobytes(), capture_output=True,
                            check=True)
    rows = [line.split() for line in played.stdout.decode().splitlines() if line.strip()]
    return [(int(sample), int(accepted), float(score), int(micros)) for sample, accepted, score, micros in rows]


def engines(setup, pcm):
    step = str(mine_triggers.FEATURE_STEP_MS)
    loose = setup["manifest"]["detector"]
    alone = replay([setup["detector"], step, setup["alone_cutoff"], setup["alone_window"]], pcm)
    cascade = replay([setup["detector"], step, str(loose["probability_cutoff"]), str(loose["sliding_window_size"]),
                      setup["verifier"], str(setup["manifest"]["threshold"]), str(paths.VERIFIER_RUNTIME)], pcm)
    return alone, cascade


def clip_job(job):
    setup, row, pcm = job
    choice = random.Random(row["file"])
    mix, _, _ = mine_triggers.mixed(row, pcm.astype("float32"), choice, True)
    alone, cascade = engines(setup, mix)
    return {"source": row["source"], "language": row["language"], "kind": row["kind"], "positive": row["positive"],
            "text": row["text"], "voice": row["voice_id"], "alone": len(alone), "triggers": len(cascade),
            "accepted": sum(accepted for _, accepted, _, _ in cascade),
            "scores": [score for _, _, score, _ in cascade], "micros": [micros for _, _, _, micros in cascade]}


def stream_job(job):
    import soundfile

    setup, files = job
    pcm = np.concatenate([soundfile.read(file, dtype="int16")[0] for file in files])
    lead = np.random.default_rng(len(pcm)).normal(0, mine_triggers.STREAM_LEAD_LEVEL,
                                                    mine_triggers.LEAD_SECONDS * paths.SAMPLE_RATE).astype("int16")
    alone, cascade = engines(setup, np.concatenate([lead, pcm]))
    return {"seconds": len(pcm) / paths.SAMPLE_RATE, "alone": len(alone), "triggers": len(cascade),
            "accepted": sum(accepted for _, accepted, _, _ in cascade)}


def summary(clips, streams):
    groups = {}
    for clip in clips:
        name = f"{'wake' if clip['positive'] else clip['kind']} {clip['language']}"
        count = groups.setdefault(name, {"clips": 0, "alone": 0, "cascade": 0})
        count["clips"] += 1
        count["alone"] += int(clip["alone"] > 0)
        count["cascade"] += int(clip["accepted"] > 0)
    speech = {"hours": round(sum(stream["seconds"] for stream in streams) / 3600, 2),
              "alone": sum(stream["alone"] for stream in streams),
              "cascade": sum(stream["accepted"] for stream in streams)}
    return {"groups": dict(sorted(groups.items())), "speech": speech}


def report(totals):
    for name, count in totals["groups"].items():
        print(f"{name}: wake model alone {count['alone']}/{count['clips']},"
              f" wake cascade {count['cascade']}/{count['clips']}")
    speech = totals["speech"]
    print(f"speech, {speech['hours']:.2f} h: wake model alone {speech['alone']}, wake cascade {speech['cascade']}")


def main(phrase_id, alone_cutoff, alone_window, sources):
    folder = paths.verifier(phrase_id)
    manifest = json.loads((folder / f"{phrase_id}_verifier.json").read_text())
    setup = {"manifest": manifest, "detector": str(paths.detector_model(phrase_id)),
             "verifier": str(folder / manifest["model"]), "alone_cutoff": alone_cutoff, "alone_window": alone_window}
    jobs = []
    for source in sources:
        for row in mine_triggers.clip_rows(phrase_id, source):
            if row["split"] == commercial_voices.TEST:
                jobs.append((setup, row, mine_triggers.read_clip(paths.phrase_work(phrase_id) / "clips" / row["file"])))
    chapters = [(setup, sorted(chapter.glob("*.flac")))
                for chapter in sorted((paths.LIBRISPEECH / TEST_SPEECH_SET).glob("*/*"))]
    with ProcessPoolExecutor(WORKERS) as pool:
        clips = list(pool.map(clip_job, jobs, chunksize=8))
        streams = list(pool.map(stream_job, chapters, chunksize=2))
    totals = summary(clips, streams)
    result = {"manifest": manifest, "alone": [alone_cutoff, alone_window], "summary": totals, "clips": clips,
              "streams": streams}
    (paths.phrase_work(phrase_id) / RESULT).write_text(json.dumps(result, ensure_ascii=False))
    report(totals)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4:])
