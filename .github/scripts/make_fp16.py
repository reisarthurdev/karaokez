"""Gera a versão fp16 do modelo "Rápido" (UVR_MDXNET_1_9703) para embutir no APK.

fp16 corta pela metade o tamanho e, em CPUs ARM com aritmética fp16 (ex.: Cortex-X2/A710),
pode rodar mais rápido. A saída medida contra o fp32 em áudio real ficou com SNR de ~45 dB
(diferença inaudível). O app só usa se o teste no aparelho mostrar que é mais rápido e correto.

Uso: python3 make_fp16.py <pasta de saída>
"""
import os
import sys
import urllib.request

import onnx
from onnxconverter_common import float16

URL = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/UVR_MDXNET_1_9703.onnx"
out_dir = sys.argv[1]
os.makedirs(out_dir, exist_ok=True)
src = os.path.join(out_dir, "fp32.tmp.onnx")
urllib.request.urlretrieve(URL, src)
model = float16.convert_float_to_float16(onnx.load(src), keep_io_types=True)  # entrada/saída seguem float32
onnx.save(model, os.path.join(out_dir, "UVR_MDXNET_1_9703.fp16.onnx"))
os.remove(src)
print("fp16:", os.path.getsize(os.path.join(out_dir, "UVR_MDXNET_1_9703.fp16.onnx")) // 1_000_000, "MB")
