#!/usr/bin/env python3
"""Stages APK assets (hardlinks when possible) and writes assets/models/manifest.json (v2).

Every file carries a group used by the app to extract only the models needed for the
selected language pair:
  shared                 tinylid / VAD / parser / espeak-ng data
  asr:<pack>             TinyASR language pack (zh, en-ru-uk, uz, ja, en-es-it-pt, fr-de)
  tts:<lang>             Piper VITS int8 voice + tokens + lexicon
  mt:<direction>         OPUS-MT / HPLT int8 ONNX direction + tokenizer.json

Note: the espeak-ng-data directory is walked recursively; all files are stored raw.
"""
import gzip
import hashlib
import json
import os
import shutil
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MODELS = os.path.join(ROOT, "models")
OUT = os.path.join(ROOT, "build", "assets")
ASSETS = os.path.join(OUT, "models")
MANIFEST = os.path.join(ASSETS, "manifest.json")

LANG_VOICE_MODEL = {
    "zh": "zh_CN-chaowen-medium.onnx",
    "en": "en_US-joe-medium.onnx",
    "uz": "uz_UZ-cv30fd02-medium.onnx",
    "ru": "ru_RU-denis-medium.onnx",
    "uk": "uk_UA-lada-medium.onnx",
    "ja": "ja_JP-kokoro-medium.onnx",
    "es": "es_ES-carlfm-medium.onnx",
    "fr": "fr_FR-siwis-medium.onnx",
    "de": "de_DE-kerstin-medium.onnx",
}
ASR_PACKS = ["zh", "en-ru-uk", "uz", "ja", "en-es-it-pt", "fr-de"]
MT_DIRS = ["zh-en", "en-zh", "uz-en", "en-uz", "ja-en", "en-ja",
           "fr-en", "en-fr", "es-en", "en-es", "de-en", "en-de", "ru-en", "en-ru",
           "uk-en", "en-uk"]


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            b = f.read(1 << 20)
            if not b:
                break
            h.update(b)
    return h.hexdigest()


def sha256_gzip_decompressed(gz_path, uncompressed_path=None):
    if uncompressed_path and os.path.isfile(uncompressed_path):
        return os.path.getsize(uncompressed_path), sha256_file(uncompressed_path)
    h = hashlib.sha256()
    size = 0
    with gzip.open(gz_path, "rb") as f:
        while True:
            b = f.read(1 << 20)
            if not b:
                break
            size += len(b)
            h.update(b)
    return size, h.hexdigest()


def place(src, dst):
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    if os.path.exists(dst):
        os.unlink(dst)
    try:
        os.link(src, dst)
    except OSError:
        shutil.copy2(src, dst)


def main():
    if os.path.isdir(OUT):
        shutil.rmtree(OUT)
    os.makedirs(ASSETS)
    files = []
    total = 0

    def add_gz(asset_rel, src_rel, gz_rel, out_rel, group):
        nonlocal total
        src = os.path.join(MODELS, src_rel)
        if not os.path.isfile(src):
            sys.exit("missing model file: " + src)
        place(src, os.path.join(ASSETS, asset_rel))
        size, sha = sha256_gzip_decompressed(src, os.path.join(MODELS, gz_rel))
        files.append({"asset": "models/" + asset_rel, "out": out_rel, "gzip": True,
                      "size": size, "sha256": sha, "group": group})
        total += size

    def add_raw(asset_rel, src_rel, group):
        nonlocal total
        src = os.path.join(MODELS, src_rel)
        if not os.path.isfile(src):
            sys.exit("missing model file: " + src)
        place(src, os.path.join(ASSETS, asset_rel))
        size = os.path.getsize(src)
        files.append({"asset": "models/" + asset_rel, "out": asset_rel, "gzip": False,
                      "size": size, "sha256": sha256_file(src), "group": group})
        total += size

    # shared: TinyASR helpers
    for name in ("tinylid.bin", "silero_vad.onnx", "tinypar.tpar"):
        add_gz("tinyasr/%s.gz" % name, "tinyasr/%s.gz" % name, "tinyasr/%s" % name,
               "tinyasr/%s" % name, "shared")

    # shared: espeak-ng-data (used by all Piper voices except zh/en)
    espeak_root = os.path.join(MODELS, "piper", "espeak-ng-data")
    for dirpath, _, names in os.walk(espeak_root):
        for n in sorted(names):
            full = os.path.join(dirpath, n)
            rel = os.path.relpath(full, MODELS)
            add_raw(rel, rel, "shared")

    # ASR packs
    for pack in ASR_PACKS:
        add_gz("tinyasr/%s.tzf.gz" % pack, "tinyasr/%s.tzf.gz" % pack,
               "tinyasr/%s.tzf" % pack, "tinyasr/%s.tzf" % pack, "asr:" + pack)

    # MT directions
    for d in MT_DIRS:
        for name in ("encoder_model_quantized.onnx", "decoder_model_quantized.onnx", "tokenizer.json"):
            rel = "opus/%s/%s" % (d, name)
            add_raw(rel, rel, "mt:" + d)

    # TTS voices
    for lang, model in LANG_VOICE_MODEL.items():
        group = "tts:" + lang
        names = [model, "tokens.txt", "MODEL_CARD"]
        if lang == "zh":
            names += ["lexicon.txt", "phone.fst", "date.fst", "number.fst"]
        for n in names:
            rel = "piper/%s/%s" % (lang, n)
            add_raw(rel, rel, group)

    manifest = {"version": 2, "totalBytes": total, "files": files}
    with open(MANIFEST, "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=2)
    by_group = {}
    for f in files:
        by_group[f["group"]] = by_group.get(f["group"], 0) + f["size"]
    print("manifest v2: %d files, %.1f MiB decompressed" % (len(files), total / 1048576.0))
    for g in sorted(by_group):
        print("  %-20s %8.1f MiB" % (g, by_group[g] / 1048576.0))


if __name__ == "__main__":
    main()
