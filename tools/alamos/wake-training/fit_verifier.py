import hashlib
import json
import sys

import numpy as np
import onnx
import onnxruntime
from onnx import TensorProto, compose, helper, numpy_helper
from sklearn.linear_model import LogisticRegression
from sklearn.neural_network import MLPClassifier
from sklearn.preprocessing import StandardScaler

import commercial_voices
import mine_triggers
import paths
import wake_phrase

SELECT = "select"
BUILD = "build"
KEPT_DEV_WAKES = 0.98
EMBEDDING_FRAMES = 16
EMBEDDING_FEATURES = 96
FRAME_CHOICES = (8, 12, 16)
UNSEEN_NEAR_BUCKETS = 5
LARGEST_SCORE_DIFFERENCE = 1e-3
CHECKED_WINDOWS = 200
FULL_SCALE = 32768.0
MANIFEST_TYPE = "alamos-verifier"
MANIFEST_VERSION = 1
PRODUCER = "alamos wake verifier"
HEADS = {
    "logreg-0.001": lambda: LogisticRegression(C=0.001, max_iter=3000, class_weight="balanced"),
    "logreg-0.01": lambda: LogisticRegression(C=0.01, max_iter=3000, class_weight="balanced"),
    "logreg-0.1": lambda: LogisticRegression(C=0.1, max_iter=3000, class_weight="balanced"),
    "mlp-64-64": lambda: MLPClassifier((64, 64), alpha=1e-2, max_iter=300, early_stopping=True, random_state=0),
    "mlp-128": lambda: MLPClassifier((128,), alpha=1e-2, max_iter=300, early_stopping=True, random_state=0),
}


def load(phrase_id, sources):
    embedded, rows = [], []
    for source in sources:
        stored = np.load(paths.embeddings(phrase_id, source))
        embedded.append(stored["e"])
        rows += json.loads(str(stored["meta"]))
    return np.concatenate(embedded), rows


def unseen(row):
    if row["positive"] or row["kind"] != wake_phrase.NEAR:
        return False
    base = wake_phrase.normal((row["text"] or "").split(",")[0])
    return int(hashlib.md5(base.encode()).hexdigest(), 16) % UNSEEN_NEAR_BUCKETS == 0


def pick(embedded, rows, split, frames, mined_only=False):
    chosen = [index for index, row in enumerate(rows)
              if row["split"] == split and not (mined_only and row["forced"])
              and not (split == commercial_voices.TRAIN and unseen(row))]
    features = embedded[chosen][:, -frames:, :].reshape(len(chosen), -1)
    return features, np.array([rows[index]["positive"] for index in chosen]), [rows[index] for index in chosen]


def fit(head, features, truth):
    scaler = StandardScaler().fit(features)
    return scaler, HEADS[head]().fit(scaler.transform(features), truth)


def group(row):
    if row["positive"]:
        return f"wake {row['language']}"
    if row["kind"] == mine_triggers.SPEECH:
        return "speech"
    return f"unseen near {row['language']}" if unseen(row) else f"near {row['language']}"


def select(embedded, rows):
    for frames in FRAME_CHOICES:
        train, train_truth, _ = pick(embedded, rows, commercial_voices.TRAIN, frames)
        dev, dev_truth, dev_rows = pick(embedded, rows, commercial_voices.DEV, frames, True)
        for head in HEADS:
            scaler, model = fit(head, train, train_truth)
            scores = model.predict_proba(scaler.transform(dev))[:, 1]
            threshold = np.quantile(scores[dev_truth], 1 - KEPT_DEV_WAKES)
            passed = scores >= threshold
            groups = {}
            for accepted, row in zip(passed, dev_rows):
                count = groups.setdefault(group(row), [0, 0])
                count[0] += int(accepted)
                count[1] += 1
            cells = ", ".join(f"{name} {count[0]}/{count[1]}" for name, count in sorted(groups.items()))
            print(f"{head} frames={frames} threshold={threshold:.3f}: passed on dev: {cells}", flush=True)


def head_model(scaler, model, frames):
    if isinstance(model, LogisticRegression):
        layers = [(model.coef_.T, model.intercept_)]
    else:
        layers = list(zip(model.coefs_, model.intercepts_))
    first_weights, first_bias = layers[0]
    first_weights = first_weights / scaler.scale_[:, None]
    layers[0] = (first_weights, first_bias - scaler.mean_ @ first_weights)
    constants = [
        numpy_helper.from_array(np.array([EMBEDDING_FRAMES - frames], np.int64), "hd_start"),
        numpy_helper.from_array(np.array([EMBEDDING_FRAMES], np.int64), "hd_end"),
        numpy_helper.from_array(np.array([1], np.int64), "hd_axis"),
    ]
    nodes = [
        helper.make_node("Slice", ["embedding", "hd_start", "hd_end", "hd_axis"], ["hd_last"]),
        helper.make_node("Flatten", ["hd_last"], ["hd_x0"], axis=1),
    ]
    for index, (weights, bias) in enumerate(layers):
        constants += [numpy_helper.from_array(weights.T.astype(np.float32), f"hd_w{index}"),
                      numpy_helper.from_array(np.atleast_1d(bias).astype(np.float32), f"hd_b{index}")]
        nodes.append(helper.make_node("Gemm", [f"hd_x{index}", f"hd_w{index}", f"hd_b{index}"], [f"hd_y{index}"],
                                      transB=1))
        last = index == len(layers) - 1
        nodes.append(helper.make_node("Sigmoid" if last else "Relu", [f"hd_y{index}"],
                                      ["score" if last else f"hd_x{index + 1}"]))
    graph = helper.make_graph(
        nodes, "head",
        [helper.make_tensor_value_info("embedding", TensorProto.FLOAT, [1, EMBEDDING_FRAMES, EMBEDDING_FEATURES])],
        [helper.make_tensor_value_info("score", TensorProto.FLOAT, [1, 1])],
        constants)
    return helper.make_model(graph, opset_imports=[helper.make_opsetid("", 13)], ir_version=8)


def build(phrase_id, head, frames, sources, embedded, rows):
    phrase = wake_phrase.load(phrase_id)
    train, train_truth, _ = pick(embedded, rows, commercial_voices.TRAIN, frames)
    dev, dev_truth, _ = pick(embedded, rows, commercial_voices.DEV, frames, True)
    scaler, model = fit(head, train, train_truth)
    dev_scores = model.predict_proba(scaler.transform(dev))[:, 1]
    threshold = float(np.quantile(dev_scores[dev_truth], 1 - KEPT_DEV_WAKES))

    joined = compose.merge_models(onnx.load(str(paths.EMBEDDING_MODEL)), head_model(scaler, model, frames),
                                  io_map=[("embedding", "embedding")])
    joined.producer_name = PRODUCER
    onnx.checker.check_model(joined)
    target = paths.verifier(phrase_id)
    target.mkdir(parents=True, exist_ok=True)
    model_name = f"{phrase_id}_verifier.onnx"
    onnx.save(joined, str(target / model_name))

    session = onnxruntime.InferenceSession(str(target / model_name), providers=["CPUExecutionProvider"])
    windows = np.load(paths.windows(phrase_id, sources[0]))["x"]
    worst = 0.0
    for index in np.linspace(0, len(windows) - 1, CHECKED_WINDOWS).astype(int):
        audio = (windows[index].astype(np.float32) / FULL_SCALE)[None]
        joined_score = float(session.run(None, {"audio": audio})[0][0, 0])
        head_score = float(model.predict_proba(scaler.transform(embedded[index][-frames:].reshape(1, -1)))[0, 1])
        worst = max(worst, abs(joined_score - head_score))
    print(f"joined model against the trained head: largest score difference {worst:.2e}")
    if worst > LARGEST_SCORE_DIFFERENCE:
        sys.exit("The joined model does not match the trained head")

    manifest = {
        "type": MANIFEST_TYPE,
        "version": MANIFEST_VERSION,
        "wake_word": phrase.wake_word,
        "model": model_name,
        "threshold": round(threshold, 4),
        "detector": {"probability_cutoff": mine_triggers.CUTOFF, "sliding_window_size": mine_triggers.SLIDING_WINDOW},
    }
    (target / f"{phrase_id}_verifier.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(f"{head} frames={frames} threshold={threshold:.4f} keeps {(dev_scores[dev_truth] >= threshold).sum()}"
          f"/{dev_truth.sum()} dev wakes, passes {(dev_scores[~dev_truth] >= threshold).sum()}/{(~dev_truth).sum()}"
          " dev false triggers")
    print("train windows", len(train_truth), "true", int(train_truth.sum()), "false", int((~train_truth).sum()))


if __name__ == "__main__":
    mode, phrase_id = sys.argv[1], sys.argv[2]
    if mode == SELECT:
        select(*load(phrase_id, sys.argv[3:]))
    elif mode == BUILD:
        head, frames, sources = sys.argv[3], int(sys.argv[4]), sys.argv[5:]
        build(phrase_id, head, frames, sources, *load(phrase_id, sources))
    else:
        sys.exit(f"usage: fit_verifier.py {SELECT} <phrase> <source>... | {BUILD} <phrase> <head> <frames> <source>...")
