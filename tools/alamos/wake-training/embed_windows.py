import sys
from concurrent.futures import ThreadPoolExecutor

import numpy as np
import onnxruntime

import paths

WORKERS = 10
FRAMES = 16
FEATURES = 96
FULL_SCALE = 32768.0


def session():
    options = onnxruntime.SessionOptions()
    options.intra_op_num_threads = 1
    return onnxruntime.InferenceSession(str(paths.EMBEDDING_MODEL), options, providers=["CPUExecutionProvider"])


def main(phrase_id, sources):
    for source in sources:
        mined = np.load(paths.windows(phrase_id, source))
        windows = mined["x"]
        embedded = np.zeros((len(windows), FRAMES, FEATURES), "float32")

        def work(part):
            model = session()
            for index in part:
                audio = (windows[index].astype("float32") / FULL_SCALE)[None]
                embedded[index] = model.run(None, {"audio": audio})[0][0]

        with ThreadPoolExecutor(WORKERS) as pool:
            list(pool.map(work, np.array_split(np.arange(len(windows)), WORKERS)))
        target = paths.embeddings(phrase_id, source)
        target.parent.mkdir(parents=True, exist_ok=True)
        np.savez_compressed(target, e=embedded, meta=mined["meta"])
        print(source, embedded.shape, flush=True)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2:])
