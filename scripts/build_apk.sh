#!/usr/bin/env bash
# Build a self-contained LocalInterp APK (models bundled, arm64-v8a or x86_64).
# Manual Android build: aapt2 + javac + d8 + zipalign + apksigner (no Gradle, no network).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

ABI="${1:-arm64-v8a}"
NAME="${2:-localinterp-0.2.2-${ABI}.apk}"
VERSION="0.2.2"

SDK="${ANDROID_SDK_ROOT:-$HOME/android-sdk}"
BT="$SDK/build-tools/36.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
if [ -z "${JAVA_HOME:-}" ]; then
  for j in "$HOME/java/jdk-17.0.2" /usr/local/java/jdk-17.0.2 /usr/lib/jvm/java-17-openjdk-amd64; do
    if [ -x "$j/bin/javac" ]; then JAVA_HOME="$j"; break; fi
  done
fi
JDK="${JAVA_HOME:?set JAVA_HOME to a JDK 17}"
JAVAC="$JDK/bin/javac"
KEYTOOL="$JDK/bin/keytool"

case "$ABI" in
  arm64-v8a|x86_64) ;;
  *) echo "unsupported ABI: $ABI (use arm64-v8a or x86_64)" >&2; exit 2 ;;
esac

echo "[1/7] stage assets (hardlinks + manifest)"
if [ ! -f build/assets/models/manifest.json ] || [ "${REBUILD_ASSETS:-0}" = "1" ]; then
  python3 scripts/prepare_assets.py
fi

echo "[2/7] native libraries"
mkdir -p build/jars build/native/"$ABI"
unzip -p third_party/onnxruntime-android-1.32.0.aar classes.jar > build/jars/ort_classes.jar
cp -f third_party/sherpa-onnx-jvm-1.13.8.jar build/jars/sherpa-onnx-jvm-1.13.8.jar
if [ ! -f build/native/"$ABI"/libtinyasr_jni.so ]; then
  echo "missing build/native/$ABI/libtinyasr_jni.so (run scripts/build_native.sh)" >&2
  exit 1
fi
cp -f "third_party/sherpa-onnx-jni-1.13.8-$ABI.so" "build/native/$ABI/libsherpa-onnx-jni.so"
unzip -p third_party/onnxruntime-android-1.32.0.aar "jni/$ABI/libonnxruntime.so" \
  > build/native/"$ABI"/libonnxruntime.so
unzip -p third_party/onnxruntime-android-1.32.0.aar "jni/$ABI/libonnxruntime4j_jni.so" \
  > build/native/"$ABI"/libonnxruntime4j_jni.so

echo "[3/7] resources + manifest (aapt2 + R.java)"
mkdir -p build/res build/gen
rm -rf build/gen build/res.zip build/base.apk
mkdir -p build/gen
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$PLATFORM" \
  --manifest app/src/main/AndroidManifest.xml -R build/res.zip --auto-add-overlay \
  --java build/gen --min-sdk-version 26 --target-sdk-version 34

echo "[4/7] compile java"
rm -rf build/classes
mkdir -p build/classes
"$JAVAC" -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -classpath "$PLATFORM:build/jars/ort_classes.jar:build/jars/sherpa-onnx-jvm-1.13.8.jar" \
  -d build/classes $(find build/gen -name 'R.java') $(find app/src/main/java -name '*.java')

echo "[5/7] d8 -> classes.dex"
rm -rf build/dex/"$ABI"
mkdir -p build/dex/"$ABI"
"$BT/d8" --release --lib "$PLATFORM" --min-api 26 --output build/dex/"$ABI" \
  $(find build/classes -name '*.class') \
  build/jars/ort_classes.jar build/jars/sherpa-onnx-jvm-1.13.8.jar
ls -lh build/dex/"$ABI"/classes.dex

echo "[6/7] package APK (stored assets)"
PACK="build/pack/$ABI"
rm -rf "$PACK"
mkdir -p "$PACK/lib/$ABI"
cp build/dex/"$ABI"/classes.dex "$PACK/classes.dex"
cp build/native/"$ABI"/*.so "$PACK/lib/$ABI/"
cp -al build/assets "$PACK/assets" 2>/dev/null || cp -r build/assets "$PACK/assets"
rm -f "build/$ABI-unaligned.apk" "build/$ABI-aligned.apk"
cp build/base.apk "build/$ABI-unaligned.apk"
(cd "$PACK" && zip -0 -q -r "../../$ABI-unaligned.apk" classes.dex lib assets)
"$BT/zipalign" -P 16 -f 4 "build/$ABI-unaligned.apk" "build/$ABI-aligned.apk"

echo "[7/7] sign + verify"
mkdir -p deploy dist
if [ ! -f deploy/localinterp.keystore ]; then
  "$KEYTOOL" -genkeypair -keystore deploy/localinterp.keystore \
    -storepass localinterp -keypass localinterp -alias localinterp \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=LocalInterp, OU=shixiuhai, O=LocalInterp, L=Jinhua, ST=Zhejiang, C=CN" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks deploy/localinterp.keystore \
  --ks-pass pass:localinterp --key-pass pass:localinterp --ks-key-alias localinterp \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "dist/$NAME" "build/$ABI-aligned.apk"
"$BT/apksigner" verify --print-certs "dist/$NAME" | head -4
( cd dist && sha256sum "$NAME" > "$NAME.sha256" )
ls -lh "dist/$NAME"
echo "OK: $ROOT/dist/$NAME"
