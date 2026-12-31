# Building from source

LocalInterp uses a manual Android build with `aapt2`, `javac`, `d8`, `zipalign` and `apksigner`. It does not use Gradle, AndroidX or Kotlin, so the build only needs a JDK, the Android SDK command-line tools, and the native library toolchain when rebuilding TinyASR.

## 1. Prerequisites

| Tool | Version / path |
|---|---|
| JDK | 17, selected through `JAVA_HOME` or one of `$HOME/java/jdk-17.0.2`, `/usr/local/java/jdk-17.0.2`, `/usr/lib/jvm/java-17-openjdk-amd64` |
| Android SDK | `ANDROID_SDK_ROOT` (default `$HOME/android-sdk`) with build-tools `36.0.0`, platform `android-34` and platform-tools |
| Android NDK | `28.0.13004108`, required only to rebuild the native library |
| Rust | 1.101 or compatible, with `aarch64-linux-android` and `x86_64-linux-android` targets, required only to rebuild the native library |
| Python | 3 with `onnx`, `onnxruntime`, `soundfile`, `numpy` and `Pillow`, required for model preparation and conversion only |

The built APK does not depend on Python or any host runtime.

## 2. Repository inputs

Tracked in git:

- `app/`: Java sources, manifest, drawables, strings and built-in demo WAV files.
- `native/tinyasr_jni.c`: JNI bridge for TinyASR and tinylid.
- `third_party/tinyasr_src/`: TinyASR Rust source (Apache-2.0).
- `scripts/` and `tests/`: build, model preparation and test scripts.

Not tracked in git:

- `third_party/onnxruntime-android-1.32.0.aar`, `third_party/sherpa-onnx-jvm-1.13.8.jar`, `third_party/sherpa-onnx-jni-1.13.8-*.so`: fetched by `scripts/fetch_third_party.sh`.
- `models/`: TinyASR packs, tinylid, Silero VAD, TinyASR parser, OPUS-MT/HPLT ONNX models, Piper voices and `espeak-ng-data`. See [models.md](models.md) for file names, sizes and sources.
- `build/`, `dist/`, `deploy/localinterp.keystore`: generated locally.

## 3. Fetch third-party binaries

```bash
bash scripts/fetch_third_party.sh
```

This downloads the ONNX Runtime Android AAR and the sherpa-onnx 1.13.8 JVM jar and JNI libraries.

## 4. Prepare models

Place the model files under `models/` following the paths listed in [models.md](models.md), then generate the asset tree and manifest:

```bash
python3 scripts/prepare_assets.py
```

The script hardlinks files into `build/assets/models/`, writes `manifest.json` (v2) with group, size and SHA-256 for every file, and reports the total size and file count. It fails if a required file is missing.

Conversion helpers:

- Piper voice to sherpa-onnx int8 format:

  ```bash
  python3 scripts/prepare_piper_voice.py <voice-path-without-extension> models/piper/<lang> <Language> <voice>
  ```

  For the Uzbek voice, which comes from an older upstream revision, set `PIPER_REVISION=fec14c5593` and use `uz/uz_UZ/cv30fd02/medium/uz_UZ-cv30fd02-medium`.

- HPLT Uzbek models: download `model.npz.best-chrf.npz` from `HPLT/translate-uz-en-v2.0-hplt_opus` and `HPLT/translate-en-uz-v2.0-hplt_opus`, rename to `model.npz`, then run:

  ```bash
  python3 scripts/convert_marian_to_onnx.py --src <source-dir> --out models/opus/<direction>
  ```

  The script generates `tokenizer.json`, exports ONNX, applies int8 quantization and removes duplicated `lm_head` weights.

- TinyASR packs: download `models/<pack>.tzf.gz` from `TelegramMessenger/TinyASR` into `models/tinyasr/`.

## 5. Build the native library

The JNI library is required by the APK build. If `build/native/<abi>/libtinyasr_jni.so` does not exist, build it:

```bash
bash scripts/build_native.sh
```

The script builds `libtinyasr.a` for `arm64-v8a` and `x86_64` from `third_party/tinyasr_src` using the NDK toolchain and links `native/tinyasr_jni.c` into `libtinyasr_jni.so` with 16 KB page alignment.

## 6. Build the APK

```bash
bash scripts/build_apk.sh x86_64
bash scripts/build_apk.sh arm64-v8a
```

Outputs:

- `dist/localinterp-0.5.0-<abi>.apk`
- `dist/localinterp-0.5.0-<abi>.apk.sha256`

The script performs these steps:

1. Runs `prepare_assets.py` if `build/assets/models/manifest.json` is missing or `REBUILD_ASSETS=1`.
2. Copies JNI libraries: TinyASR JNI, sherpa-onnx JNI, and ONNX Runtime libraries extracted from the AAR.
3. Compiles resources and links the manifest with `aapt2`, generating `R.java`.
4. Compiles Java sources with `javac` (Java 8 source and target, boot classpath `android.jar`).
5. Converts classes to `classes.dex` with `d8` (`--min-api 26`).
6. Packages `classes.dex`, native libraries and `assets/` into the APK; assets are added with `zip -0` so model files remain stored.
7. Aligns with `zipalign -P 16 -f 4`, signs with `apksigner` v1, v2 and v3, writes the SHA-256 file and verifies the signature.

On the first build, the script creates a local signing key at `deploy/localinterp.keystore` with alias `localinterp`. The key is not tracked in git; keep it to produce upgrade-compatible builds.

Version metadata is in `app/src/main/AndroidManifest.xml` (`versionName 0.5.0`, `versionCode 8`). The version string is also used in `scripts/build_apk.sh` for the default output name.

## 7. Distributing an APK larger than 2 GiB

GitHub release assets are limited to 2,147,483,648 bytes, while the arm64 APK is 2,449,723,616 bytes. The release publishes the APK as two parts:

```bash
split -b 1300M -d --numeric-suffixes=1 -a 1 dist/localinterp-0.5.0-arm64-v8a.apk dist/localinterp-0.5.0-arm64-v8a.apk.part
```

The parts are named `localinterp-0.5.0-arm64-v8a.apk.part1` and `localinterp-0.5.0-arm64-v8a.apk.part2` in the release. Users merge them before installation:

```bash
cat localinterp-0.5.0-arm64-v8a.apk.part1 localinterp-0.5.0-arm64-v8a.apk.part2 > localinterp-0.5.0-arm64-v8a.apk
sha256sum localinterp-0.5.0-arm64-v8a.apk
```

The expected SHA-256 is `6a7f41d635ca6d1101d1ced3f63f44fa6721c9734fd037e476f7eb3c98a664bf`.

## 8. Verification

```bash
$ANDROID_SDK_ROOT/build-tools/36.0.0/zipalign -c -P 16 4 dist/localinterp-0.5.0-arm64-v8a.apk
$ANDROID_SDK_ROOT/build-tools/36.0.0/apksigner verify --print-certs dist/localinterp-0.5.0-arm64-v8a.apk
```

The APK build script runs `apksigner verify` automatically. Tests are described in [testing.md](testing.md):

```bash
bash tests/run_unit_tests.sh
bash tests/run_emulator_tests.sh
python3 tests/run_ui_tests.py
```
