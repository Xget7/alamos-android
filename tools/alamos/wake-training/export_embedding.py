import os
import sys

os.environ["TF_CPP_MIN_LOG_LEVEL"] = "3"

import numpy as np
import onnx
import onnxruntime as ort
import tensorflow as tf
import tensorflow_hub as hub
import tf2onnx
from onnx import TensorProto, compose, helper, numpy_helper
from tensorflow.python.framework.convert_to_constants import convert_variables_to_constants_v2

import paths

SAMPLES = 32000
FRAME, STEP, FFT, BINS, MELS = 400, 160, 512, 257, 32
LOW_HZ, HIGH_HZ, RATE, FLOOR = 60.0, 3800.0, 16000, 0.001


def mel_matrix():
    def mel(hz):
        return 1127.0 * np.log1p(np.asarray(hz, np.float64) / 700.0)

    bins = mel(np.linspace(0.0, RATE / 2.0, BINS)[1:])[:, None]
    edges = np.linspace(mel(LOW_HZ), mel(HIGH_HZ), MELS + 2)
    lower, center, upper = edges[None, :-2], edges[None, 1:-1], edges[None, 2:]
    weights = np.maximum(0.0, np.minimum((bins - lower) / (center - lower), (upper - bins) / (upper - center)))
    return np.pad(weights, [[1, 0], [0, 0]]).astype(np.float32)


def front_end():
    n = np.arange(FRAME)
    window = 0.5 - 0.5 * np.cos(2.0 * np.pi * n / FRAME)
    angle = 2.0 * np.pi * np.outer(np.arange(BINS), n) / FFT
    real = (np.cos(angle) * window).astype(np.float32)[:, None, :]
    imag = (np.sin(angle) * window).astype(np.float32)[:, None, :]
    inits = [
        numpy_helper.from_array(real, "fe_real"),
        numpy_helper.from_array(imag, "fe_imag"),
        numpy_helper.from_array(mel_matrix(), "fe_mel"),
        numpy_helper.from_array(np.array(FLOOR, np.float32), "fe_floor"),
        numpy_helper.from_array(np.array([1], np.int64), "fe_axis"),
    ]
    nodes = [
        helper.make_node("Unsqueeze", ["audio", "fe_axis"], ["fe_x"]),
        helper.make_node("Conv", ["fe_x", "fe_real"], ["fe_re"], strides=[STEP]),
        helper.make_node("Conv", ["fe_x", "fe_imag"], ["fe_im"], strides=[STEP]),
        helper.make_node("Mul", ["fe_re", "fe_re"], ["fe_re2"]),
        helper.make_node("Mul", ["fe_im", "fe_im"], ["fe_im2"]),
        helper.make_node("Add", ["fe_re2", "fe_im2"], ["fe_power"]),
        helper.make_node("Sqrt", ["fe_power"], ["fe_mag"]),
        helper.make_node("Transpose", ["fe_mag"], ["fe_mag_t"], perm=[0, 2, 1]),
        helper.make_node("MatMul", ["fe_mag_t", "fe_mel"], ["fe_melspec"]),
        helper.make_node("Add", ["fe_melspec", "fe_floor"], ["fe_floored"]),
        helper.make_node("Log", ["fe_floored"], ["logmel"]),
    ]
    frames = 1 + (SAMPLES - FRAME) // STEP
    graph = helper.make_graph(
        nodes, "front_end",
        [helper.make_tensor_value_info("audio", TensorProto.FLOAT, [1, SAMPLES])],
        [helper.make_tensor_value_info("logmel", TensorProto.FLOAT, [1, frames, MELS])],
        inits,
    )
    return helper.make_model(graph, opset_imports=[helper.make_opsetid("", 13)], ir_version=8)


def network(module):
    signature = module.signatures["default"]
    pruned = signature.prune("Squeeze:0", signature.outputs[0].name)
    frozen = convert_variables_to_constants_v2(pruned)
    frames = 1 + (SAMPLES - FRAME) // STEP
    model, _ = tf2onnx.convert.from_graph_def(
        frozen.graph.as_graph_def(),
        input_names=["Squeeze:0"],
        output_names=[frozen.outputs[0].name],
        opset=13,
        shape_override={"Squeeze:0": [1, frames, MELS]},
    )
    return model, frozen.outputs[0].name


def main():
    out_path = str(paths.EMBEDDING_MODEL)
    module = hub.load(str(paths.EMBEDDING_MODULE))
    net, net_out = network(module)
    net.ir_version = 8
    front = front_end()
    joined = compose.merge_models(front, net, io_map=[("logmel", net.graph.input[0].name)])
    graph = joined.graph
    graph.node.extend([
        helper.make_node("Squeeze", [net_out, "fe_squeeze_axis"], ["embedding"]),
    ])
    graph.initializer.append(numpy_helper.from_array(np.array([2], np.int64), "fe_squeeze_axis"))
    del graph.output[:]
    graph.output.append(helper.make_tensor_value_info("embedding", TensorProto.FLOAT, [1, 16, 96]))
    onnx.checker.check_model(joined)
    onnx.save(joined, out_path)

    session = ort.InferenceSession(out_path, providers=["CPUExecutionProvider"])
    rng = np.random.default_rng(0)
    worst = 0.0
    for scale in (0.5, 0.05, 0.0005, 0.0):
        audio = (rng.standard_normal((1, SAMPLES)) * scale).astype(np.float32)
        want = module.signatures["default"](tf.constant(audio))["default"].numpy().reshape(1, 16, 96)
        got = session.run(None, {"audio": audio})[0]
        worst = max(worst, float(np.abs(want - got).max()))
        print(f"scale {scale}: max abs difference {np.abs(want - got).max():.2e}, output range {np.abs(want).max():.1f}")
    print("saved", out_path, os.path.getsize(out_path), "bytes")
    if worst > 1e-2:
        sys.exit("The exported model does not match the hub module")


if __name__ == "__main__":
    main()
