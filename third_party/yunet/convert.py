"""Turns the published YuNet model into the plain list of weights read by `YuNet.kt`.

Source: https://github.com/ShiqiYu/libfacedetection.train, onnx/yunet_s_640_640.onnx, the same file as
face_detection_yunet_2023mar.onnx in the OpenCV model zoo.
sha256 8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4

Usage: pip install onnx, then python convert.py yunet_s_640_640.onnx core/src/main/resources/fr/bajou/core/choose/yunet.bin
"""
import sys

import onnx
from onnx import numpy_helper

graph = onnx.load(sys.argv[1]).graph
weights = {i.name: numpy_helper.to_array(i) for i in graph.initializer}
with open(sys.argv[2], "wb") as out:
    # Convolutions in the order the network runs them: weights, then biases, as little-endian 32-bit floats.
    for node in graph.node:
        if node.op_type == "Conv":
            for name in node.input[1:]:
                out.write(weights[name].astype("<f4").tobytes())
