#!/usr/bin/env bash
# Rebuild libtinyasr_jni.so for Android from third_party/tinyasr_src + native/tinyasr_jni.c.
# Requirements: Rust (edition 2024, tested with 1.101), Android NDK r28, targets
#   rustup target add aarch64-linux-android x86_64-linux-android
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

NDK="${ANDROID_NDK_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}/ndk/28.0.13004108}"
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
export PATH="$HOME/.cargo/bin:$PATH"

build_one() {
  local abi="$1" target="$2" cc="$3"
  echo "== tinyasr $abi ($target)"
  local cc_path="$TC/$cc"
  (
    cd third_party/tinyasr_src
    env \
      "CARGO_TARGET_$(echo "$target" | tr 'a-z-' 'A-Z_')_LINKER=$cc_path" \
      "CC_$(echo "$target" | tr '-' '_')=$cc_path" \
      "AR_$(echo "$target" | tr '-' '_')=$TC/llvm-ar" \
      cargo build --release --features c-api --target "$target"
  )
  mkdir -p "build/native/$abi"
  "$cc_path" -O2 -fPIC -shared -I third_party/tinyasr_src/include \
    native/tinyasr_jni.c "third_party/tinyasr_src/target/$target/release/libtinyasr.a" \
    -o "build/native/$abi/libtinyasr_jni.so" \
    -lm -ldl -Wl,--gc-sections -Wl,-z,max-page-size=16384 -Wl,-soname,libtinyasr_jni.so
  "$TC/llvm-strip" --strip-unneeded "build/native/$abi/libtinyasr_jni.so"
  ls -lh "build/native/$abi/libtinyasr_jni.so"
}

build_one arm64-v8a aarch64-linux-android aarch64-linux-android26-clang
build_one x86_64 x86_64-linux-android x86_64-linux-android26-clang
echo "native libraries rebuilt under build/native/"
