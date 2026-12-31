#!/usr/bin/env bash
# Fetch third-party binaries needed by scripts/build_apk.sh (models are separate, see docs/models.md).
#   - ONNX Runtime Android 1.32.0 AAR (Maven Central, MIT)
#   - sherpa-onnx 1.13.8 JVM jar + Android static-link JNI libraries (GitHub release, Apache-2.0)
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT/third_party"
PROXY="${HTTPS_PROXY:-${https_proxy:-}}"
CURL=(curl -sSL --fail)
if [ -n "$PROXY" ]; then CURL+=(-x "$PROXY"); fi

if [ ! -f onnxruntime-android-1.32.0.aar ]; then
  echo "== ONNX Runtime Android 1.32.0 AAR"
  "${CURL[@]}" -o onnxruntime-android-1.32.0.aar \
    "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.32.0/onnxruntime-android-1.32.0.aar"
fi

if [ ! -f sherpa-onnx-jvm-1.13.8.jar ]; then
  echo "== sherpa-onnx-jvm-1.13.8.jar"
  "${CURL[@]}" -o sherpa-onnx-jvm-1.13.8.jar \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-jvm-1.13.8.jar"
fi

if [ ! -f sherpa-onnx-jni-1.13.8-arm64-v8a.so ] || [ ! -f sherpa-onnx-jni-1.13.8-x86_64.so ]; then
  echo "== sherpa-onnx 1.13.8 Android static-link JNI libraries"
  TMP="$(mktemp -d)"
  trap 'rm -rf "$TMP"' EXIT
  "${CURL[@]}" -o "$TMP/sherpa.tar.bz2" \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-v1.13.8-android-static-link-onnxruntime.tar.bz2"
  tar xjf "$TMP/sherpa.tar.bz2" -C "$TMP"
  cp "$TMP/jniLibs/arm64-v8a/libsherpa-onnx-jni.so" sherpa-onnx-jni-1.13.8-arm64-v8a.so
  cp "$TMP/jniLibs/x86_64/libsherpa-onnx-jni.so" sherpa-onnx-jni-1.13.8-x86_64.so
fi
echo "third_party binaries ready."
