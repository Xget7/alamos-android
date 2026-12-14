import hashlib
import json
import os
import shlex
import shutil
import subprocess
import sys
from datetime import datetime
from pathlib import Path

import modal

HERE = Path(__file__).resolve().parent
TRAINER_COMMIT = "4665173cd35f1cff9a61e06fc427f124766c488e"
TRAINER_REPOSITORY = "https://github.com/OHF-Voice/micro-wake-word"
TRAINER = "/opt/trainer"
NOTEBOOK = f"{TRAINER}/notebooks/basic_training_notebook.ipynb"
GENERATOR_REPOSITORY = "https://github.com/rhasspy/piper-sample-generator"
GENERATOR_TAG = "v2.0.0"
GENERATOR = "/opt/generator"
GENERATOR_MODEL = "en_US-libritts_r-medium.pt"
AUDIO_METADATA = "git+https://github.com/whatsnowplaying/audio-metadata@d4ebb238e6a401bb1a5aaaac60c9e2b3cb30929f"
DATASETS = "https://huggingface.co/datasets/"
DATASETS_API = "https://huggingface.co/api/datasets/"
NEGATIVE_SETS = "kahrendt/microwakeword/resolve/0da95f94302ca2f4aae3b18fc6560fa6d2bba3d1/"
NEGATIVE_STAGES = ("speech", "no_speech", "dinner_party", "dinner_party_eval")
ROOMS_REPOSITORY = "davidscripka/MIT_environmental_impulse_responses"
ROOMS_COMMIT = "b824a1ef2821f112fda0b9cb26e4278c62b425bb"
MUSIC_ARCHIVE = "mchl914/fma_xsmall/resolve/bfef24fd1e1334e4631b917c98e0dbc3dd653ab2/fma_xs.zip"
SOUNDS_ARCHIVE = "agkphysics/AudioSet/resolve/5a2fa42a1506470d275a47ff8e1fdac5b364e6ef/data/bal_train09.tar"
ROOMS_STAGE = "rir"
MUSIC_STAGE = "fma"
SOUNDS_STAGE = "audioset"
SHARED_STAGES = NEGATIVE_STAGES + (ROOMS_STAGE, SOUNDS_STAGE, MUSIC_STAGE)
SHARED_FOLDERS = ("negative_datasets", "mit_rirs", "fma_16k", "audioset_16k")
MOUNT = "/wake"
SHARED = Path(MOUNT) / "shared"
SAMPLES_PER_SPELLING = 1000
SYNTHESIS_BATCH = 100
AUGMENTER_CELL = 5
FEATURES_CELL = 7
CONFIG_CELL = 9
TRAIN_CELL = 10
TRAIN_CONFIG = "training_parameters.yaml"
EXPORT_FOLDER = "tflite_stream_state_internal_quant"
EXPORT_MODEL = "stream_state_internal_quant.tflite"
EXPORT_ROC = "tflite_streaming_roc.txt"
BEST_WEIGHTS = "best_weights.weights.h5"
ADDED_PREFIX = "added-"
ADDED_SAMPLES = "samples"
ADDED_FEATURES = "features"
ADDED_WEIGHT = 1.0
ADDED_DIGEST = 12
ADDED_SOURCES = {"input_directory='generated_samples'": f"input_directory='{ADDED_SAMPLES}'",
                 "output_dir = 'generated_augmented_features'": f"output_dir = '{ADDED_FEATURES}'"}
AUGMENTATION_FOLDERS = ("mit_rirs", "fma_16k", "audioset_16k")
MANIFEST_SETTINGS = {"feature_step_size": 10, "sliding_window_size": 3, "probability_cutoff": 0.97}

app = modal.App("alamos-wake-detector")
volume = modal.Volume.from_name("alamos-wake-detector-v1", create_if_missing=True)
base = modal.Image.debian_slim(python_version="3.11").apt_install(
    "git", "curl", "build-essential", "libsndfile1", "ffmpeg", "unzip")
train_image = (
    base.pip_install(
        "tensorflow[and-cuda]==2.20.0", "piper-tts==1.4.2", AUDIO_METADATA,
        f"git+{TRAINER_REPOSITORY}@{TRAINER_COMMIT}", "datasets==3.6.0", "librosa>=0.11,<0.12")
    .run_commands(
        f"git clone -q {TRAINER_REPOSITORY} {TRAINER} && git -C {TRAINER} checkout -q {TRAINER_COMMIT}")
    .env({"PYTHONPATH": TRAINER}))
speech_image = (
    base.pip_install("torch==2.5.1", "torchaudio==2.5.1", index_url="https://download.pytorch.org/whl/cpu")
    .pip_install("numpy<2", "webrtcvad-wheels", "piper-phonemize-cross==1.2.1")
    .run_commands(
        f"git clone -q --branch {GENERATOR_TAG} --depth 1 {GENERATOR_REPOSITORY} {GENERATOR}",
        f"curl -fLsS --retry 3 {GENERATOR_REPOSITORY}/releases/download/{GENERATOR_TAG}/{GENERATOR_MODEL}"
        f" -o {GENERATOR}/models/{GENERATOR_MODEL}"))


def run(*arguments):
    subprocess.run([str(argument) for argument in arguments], check=True)


def fetch(url, target):
    run("curl", "--fail", "--location", "--silent", "--show-error", "--retry", "4", url, "-o", target)


def marker(folder, stage):
    return folder / f".done-{stage}"


def finish(folder, stage):
    marker(folder, stage).touch()
    volume.commit()
    print("READY", stage, flush=True)


def phrase_folder(phrase_id):
    return Path(MOUNT) / "phrases" / phrase_id


def cell(index):
    return "".join(json.loads(Path(NOTEBOOK).read_text())["cells"][index]["source"])


def with_shared_folders(source):
    for name in SHARED_FOLDERS:
        shared = SHARED / name
        source = source.replace(f"'{name}'", repr(str(shared))).replace(f'"{name}/', f'"{shared}/')
    return source


@app.function(image=base, cpu=3, volumes={MOUNT: volume}, timeout=3600)
def prepare_shared(stage):
    import tarfile
    import urllib.request
    import zipfile

    SHARED.mkdir(parents=True, exist_ok=True)
    if marker(SHARED, stage).exists():
        return
    os.chdir("/tmp")
    if stage in NEGATIVE_STAGES:
        fetch(DATASETS + NEGATIVE_SETS + stage + ".zip", "archive.zip")
        with zipfile.ZipFile("archive.zip") as archive:
            archive.extractall(SHARED / "negative_datasets")
        assert any((SHARED / "negative_datasets" / stage).rglob("*_mmap"))
    elif stage == ROOMS_STAGE:
        listing = json.load(urllib.request.urlopen(
            f"{DATASETS_API}{ROOMS_REPOSITORY}/tree/{ROOMS_COMMIT}/16khz?limit=1000"))
        rooms = SHARED / "mit_rirs"
        rooms.mkdir(exist_ok=True)
        for item in listing:
            if item["path"].endswith(".wav"):
                fetch(f"{DATASETS}{ROOMS_REPOSITORY}/resolve/{ROOMS_COMMIT}/{item['path']}",
                      rooms / Path(item["path"]).name)
        assert list(rooms.glob("*.wav"))
    else:
        if stage == MUSIC_STAGE:
            fetch(DATASETS + MUSIC_ARCHIVE, "archive.zip")
            with zipfile.ZipFile("archive.zip") as archive:
                archive.extractall("source")
            files = [path for path in Path("source").rglob("*.mp3") if not path.name.startswith("._")]
        else:
            fetch(DATASETS + SOUNDS_ARCHIVE, "archive.tar")
            with tarfile.open("archive.tar") as archive:
                archive.extractall("source", filter="data")
            files = list(Path("source").rglob("*.flac"))
        assert files
        converted = SHARED / f"{stage}_16k"
        converted.mkdir(exist_ok=True)
        for file in files:
            run("ffmpeg", "-nostdin", "-loglevel", "error", "-y", "-i", file, "-ar", 16000, "-ac", 1,
                converted / (file.stem + ".wav"))
    finish(SHARED, stage)


@app.function(image=speech_image, cpu=8, memory=16384, volumes={MOUNT: volume}, timeout=10800)
def synthesize(phrase_id, spellings):
    folder = phrase_folder(phrase_id)
    folder.mkdir(parents=True, exist_ok=True)
    if marker(folder, "synthesis").exists():
        return
    samples = folder / "generated_samples"
    if samples.exists():
        shutil.rmtree(samples)
    samples.mkdir()
    texts = folder / "spellings.txt"
    texts.write_text("".join(spelling + "\n" for spelling in spellings), encoding="utf-8")
    wanted = SAMPLES_PER_SPELLING * len(spellings)
    os.chdir(GENERATOR)
    run(sys.executable, "generate_samples.py", texts, "--max-samples", wanted, "--batch-size", SYNTHESIS_BATCH,
        "--output-dir", samples)
    assert len(list(samples.glob("*.wav"))) == wanted
    finish(folder, "synthesis")


@app.function(image=train_image, cpu=6, memory=24576, volumes={MOUNT: volume}, timeout=10800)
def make_features(phrase_id):
    folder = phrase_folder(phrase_id)
    if marker(folder, "features").exists():
        return
    os.chdir(folder)
    features = folder / "generated_augmented_features"
    if features.exists():
        shutil.rmtree(features)
    sources = [with_shared_folders(cell(index)) for index in (AUGMENTER_CELL, FEATURES_CELL, CONFIG_CELL)]
    for name in SHARED_FOLDERS:
        assert any(str(SHARED / name) in source for source in sources), name
    scope = {"os": os}
    for source in sources:
        exec(source, scope)
    finish(folder, "features")


@app.function(image=train_image, cpu=6, memory=24576, volumes={MOUNT: volume}, timeout=10800)
def make_added_features(phrase_id, name):
    folder = phrase_folder(phrase_id) / name
    if marker(folder, ADDED_FEATURES).exists():
        return
    os.chdir(folder)
    features = folder / ADDED_FEATURES
    if features.exists():
        shutil.rmtree(features)
    sources = []
    for index in (AUGMENTER_CELL, FEATURES_CELL):
        source = with_shared_folders(cell(index))
        for old, new in ADDED_SOURCES.items():
            source = source.replace(old, new)
        sources.append(source)
    for old, new in ADDED_SOURCES.items():
        assert any(new in source for source in sources), old
    for shared in AUGMENTATION_FOLDERS:
        assert str(SHARED / shared) in sources[0], shared
    scope = {"os": os}
    for source in sources:
        exec(source, scope)
    finish(folder, ADDED_FEATURES)


@app.function(image=train_image, gpu="A100-40GB", cpu=8, memory=49152, volumes={MOUNT: volume}, timeout=10800)
def fit(phrase_id, run_id, added=None):
    import tensorflow
    import yaml

    assert tensorflow.config.list_physical_devices("GPU")
    folder = phrase_folder(phrase_id)
    os.chdir(folder)
    config = yaml.safe_load(Path(TRAIN_CONFIG).read_text())
    config["train_dir"] = str(folder / "runs" / run_id)
    if added:
        positives = config["features"][0]
        assert positives["truth"]
        config["features"].append({**positives, "features_dir": f"{added}/{ADDED_FEATURES}",
                                   "sampling_weight": ADDED_WEIGHT})
    run_config = Path("/tmp") / TRAIN_CONFIG
    run_config.write_text(yaml.safe_dump(config))
    command = cell(TRAIN_CELL).split("!python ", 1)[1].replace("\\\n", " ").replace(TRAIN_CONFIG, str(run_config))
    run(sys.executable, *shlex.split(command))
    volume.commit()
    trained = Path(config["train_dir"])
    export = trained / EXPORT_FOLDER
    return ((export / EXPORT_MODEL).read_bytes(), (trained / BEST_WEIGHTS).read_bytes(), config,
            (export / EXPORT_ROC).read_text())


def chosen_phrase(phrase):
    sys.path.insert(0, str(HERE))
    import wake_phrase

    return wake_phrase.load(phrase)


def uploaded_positives(phrase_id):
    import render_detector_positives

    local = render_detector_positives.folder(phrase_id)
    files = sorted(local.glob("*.wav"))
    assert files, local
    digest = hashlib.sha256()
    for file in files:
        digest.update(file.name.encode())
        digest.update(file.read_bytes())
    name = ADDED_PREFIX + digest.hexdigest()[:ADDED_DIGEST]
    remote = f"/phrases/{phrase_id}"
    if name not in {Path(entry.path).name for entry in volume.listdir(remote)}:
        with volume.batch_upload() as batch:
            for file in files:
                batch.put_file(file, f"{remote}/{name}/{ADDED_SAMPLES}/{file.name}")
    print("ADDED", name, len(files), flush=True)
    return name


def prepared(chosen, added):
    name = uploaded_positives(chosen.id) if added else None
    jobs = [prepare_shared.spawn(stage) for stage in SHARED_STAGES]
    jobs.append(synthesize.spawn(chosen.id, list(chosen.english_voice_spellings)))
    for job in jobs:
        job.get()
    make_features.remote(chosen.id)
    if name:
        make_added_features.remote(chosen.id, name)
    return name


@app.local_entrypoint()
def prepare(phrase: str, added: bool = False):
    prepared(chosen_phrase(phrase), added)
    print("PREPARED", phrase, flush=True)


@app.local_entrypoint()
def main(phrase: str, added: bool = False):
    chosen = chosen_phrase(phrase)
    import paths

    run_id = datetime.now().strftime("%Y%m%d-%H%M%S")
    target = paths.phrase_work(chosen.id) / "detector-runs" / run_id
    target.mkdir(parents=True)
    print("EXPORT", target, flush=True)
    name = prepared(chosen, added)
    model, weights, config, roc = fit.remote(chosen.id, run_id, name)
    model_name = f"{chosen.id}.tflite"
    (target / model_name).write_bytes(model)
    (target / "best.weights.h5").write_bytes(weights)
    (target / "training.json").write_text(json.dumps(config, indent=2) + "\n")
    (target / "roc.txt").write_text(roc)
    manifest = {"type": "micro", "version": 2, "wake_word": chosen.wake_word, "model": model_name,
                "micro": MANIFEST_SETTINGS}
    (target / f"{chosen.id}.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(target, flush=True)
