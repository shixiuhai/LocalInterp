#!/usr/bin/env python3
"""Download a rhasspy/piper-voices voice, inject sherpa metadata and quantize to int8.

Usage:
  python3 scripts/prepare_piper_voice.py <repo_path_without_ext> <out_dir> <language> <voice>
Example:
  python3 scripts/prepare_piper_voice.py en/en_US/joe/medium/en_US-joe-medium models/piper/en English en-us
Also writes tokens.txt (single-codepoint symbols only, required by sherpa-onnx) and MODEL_CARD.
For the retired Uzbek voice pass a revision (see docs/models.md).
"""
import json
import os
import subprocess
import sys

import onnx
from onnxruntime.quantization import QuantType, quantize_dynamic

PROXY = os.environ.get("HTTPS_PROXY", "")
BASE = "https://huggingface.co/rhasspy/piper-voices/resolve/main/"


def fetch(url, out):
    cmd = ["curl", "-sSL", "--max-time", "300", url, "-o", out]
    if PROXY:
        cmd[2:2] = ["-x", PROXY]
    subprocess.run(cmd, check=True)


def main():
    repo_path, out_dir, language, voice = sys.argv[1:5]
    revision = os.environ.get("PIPER_REVISION", "main")
    base = repo_path.rsplit("/", 1)[-1]
    os.makedirs(out_dir, exist_ok=True)
    root = f"https://huggingface.co/rhasspy/piper-voices/resolve/{revision}/"
    fp32 = os.path.join(out_dir, "_fp32.onnx")
    js = os.path.join(out_dir, "_voice.onnx.json")
    fetch(root + repo_path + ".onnx", fp32)
    fetch(root + repo_path + ".onnx.json", js)
    try:
        fetch(root + repo_path.rsplit("/", 1)[0] + "/MODEL_CARD", os.path.join(out_dir, "MODEL_CARD"))
    except Exception:
        pass
    j = json.load(open(js))
    with open(os.path.join(out_dir, "tokens.txt"), "w") as f:
        for sym, ids in j["phoneme_id_map"].items():
            if len(sym) != 1:
                continue
            for i in ids:
                f.write(f"{sym} {i}\n")
    m = onnx.load(fp32)
    del m.metadata_props[:]
    props = {"model_type": "vits", "comment": "piper", "language": language, "voice": voice,
             "version": "1", "has_espeak": "1", "n_speakers": "1", "sample_rate": "22050"}
    for k, v in props.items():
        e = m.metadata_props.add()
        e.key = k
        e.value = v
    onnx.save(m, fp32)
    quantize_dynamic(fp32, os.path.join(out_dir, base + ".onnx"), weight_type=QuantType.QInt8)
    os.remove(fp32)
    os.remove(js)
    print("ready:", os.path.join(out_dir, base + ".onnx"))


if __name__ == "__main__":
    main()
