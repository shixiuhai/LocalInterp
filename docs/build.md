# 构建说明

LocalInterp 使用手工方式构建 Android 应用，调用 `aapt2`、`javac`、`d8`、`zipalign` 和 `apksigner`，不使用 Gradle、AndroidX 或 Kotlin。构建只需要 JDK、Android SDK 命令行工具；重新编译原生库时还需要 Android NDK 和 Rust。

## 1. 环境依赖

| 工具 | 版本或路径 |
|---|---|
| JDK | 17，通过 `JAVA_HOME` 指定，或位于 `$HOME/java/jdk-17.0.2`、`/usr/local/java/jdk-17.0.2`、`/usr/lib/jvm/java-17-openjdk-amd64` |
| Android SDK | `ANDROID_SDK_ROOT`（默认 `$HOME/android-sdk`），需要 build-tools `36.0.0`、platform `android-34` 和 platform-tools |
| Android NDK | `28.0.13004108`，仅在重新编译原生库时需要 |
| Rust | 1.101 或兼容版本，并安装 `aarch64-linux-android`、`x86_64-linux-android` 目标，仅在重新编译原生库时需要 |
| Python | 3，以及 `onnx`、`onnxruntime`、`soundfile`、`numpy`、`Pillow`，仅用于模型准备和转换 |

构建出的 APK 运行时不需要 Python 或其他宿主机环境。

## 2. 仓库中的输入文件

纳入 git 的文件：

- `app/`：Java 源码、清单、图形资源、字符串和内置示例 WAV。
- `native/tinyasr_jni.c`：TinyASR 和 tinylid 的 JNI 桥接。
- `third_party/tinyasr_src/`：TinyASR 的 Rust 源码（Apache-2.0）。
- `scripts/` 和 `tests/`：构建、模型准备和测试脚本。

不纳入 git 的文件：

- `third_party/onnxruntime-android-1.32.0.aar`、`third_party/sherpa-onnx-jvm-1.13.8.jar`、`third_party/sherpa-onnx-jni-1.13.8-*.so`：由 `scripts/fetch_third_party.sh` 下载。
- `models/`：TinyASR 语言包、tinylid、Silero VAD、tinypar、OPUS-MT/HPLT ONNX 模型、Piper 音色和 `espeak-ng-data`。文件名、大小和来源见 [models.md](models.md)。
- `build/`、`dist/`、`deploy/localinterp.keystore`：本地生成。

## 3. 下载第三方二进制文件

```bash
bash scripts/fetch_third_party.sh
```

脚本会下载 ONNX Runtime Android AAR，以及 sherpa-onnx 1.13.8 的 JVM jar 和 JNI 库。

## 4. 准备模型

按照 [models.md](models.md) 列出的路径把模型文件放到 `models/` 下，然后生成资源目录和清单：

```bash
python3 scripts/prepare_assets.py
```

脚本会把模型文件硬链接到 `build/assets/models/`，写入 `manifest.json`（第 2 版），记录每个文件的 `group`、大小和 SHA-256，并输出总大小与文件数。缺少必需文件时脚本会直接报错退出。

转换辅助脚本：

- 将 Piper 音色转为 sherpa-onnx int8 格式：

  ```bash
  python3 scripts/prepare_piper_voice.py <不含扩展名的音色路径> models/piper/<语言> <Language> <voice>
  ```

  乌兹别克语音色来自上游旧修订版，需要设置 `PIPER_REVISION=fec14c5593`，音色路径使用 `uz/uz_UZ/cv30fd02/medium/uz_UZ-cv30fd02-medium`。

- HPLT 乌兹别克语模型：从 `HPLT/translate-uz-en-v2.0-hplt_opus` 和 `HPLT/translate-en-uz-v2.0-hplt_opus` 下载 `model.npz.best-chrf.npz`，重命名为 `model.npz`，然后运行：

  ```bash
  python3 scripts/convert_marian_to_onnx.py --src <源目录> --out models/opus/<方向>
  ```

  脚本会生成 `tokenizer.json`、导出 ONNX、做 int8 量化，并去除重复的 `lm_head` 权重。

- TinyASR 语言包：从 `TelegramMessenger/TinyASR` 下载 `models/<pack>.tzf.gz` 到 `models/tinyasr/`。

## 5. 构建原生库

APK 构建需要 JNI 库。如果 `build/native/<abi>/libtinyasr_jni.so` 不存在，先执行：

```bash
bash scripts/build_native.sh
```

脚本使用 NDK 工具链从 `third_party/tinyasr_src` 为 `arm64-v8a` 和 `x86_64` 编译 `libtinyasr.a`，并把 `native/tinyasr_jni.c` 链接成按 16 KB 页对齐的 `libtinyasr_jni.so`。

## 6. 构建 APK

```bash
bash scripts/build_apk.sh x86_64
bash scripts/build_apk.sh arm64-v8a
```

输出文件：

- `dist/localinterp-0.5.0-<abi>.apk`
- `dist/localinterp-0.5.0-<abi>.apk.sha256`

脚本执行以下步骤：

1. 如果 `build/assets/models/manifest.json` 不存在或设置了 `REBUILD_ASSETS=1`，运行 `prepare_assets.py`。
2. 准备 JNI 库：TinyASR JNI、sherpa-onnx JNI，以及从 AAR 中取出的 ONNX Runtime 库。
3. 用 `aapt2` 编译资源并链接清单，生成 `R.java`。
4. 用 `javac` 编译 Java 源码（Java 8 源码和目标版本，classpath 使用 `android.jar`）。
5. 用 `d8` 转换为 `classes.dex`（`--min-api 26`）。
6. 把 `classes.dex`、原生库和 `assets/` 打包进 APK；资源使用 `zip -0` 添加，模型文件保持不压缩存储。
7. 用 `zipalign -P 16 -f 4` 对齐，用 `apksigner` 进行 v1、v2、v3 签名，写出 SHA-256 文件并校验签名。

首次构建时，脚本会在 `deploy/localinterp.keystore` 生成本地签名密钥，别名为 `localinterp`。该密钥不纳入 git；保留它才能生成可以覆盖安装的后续版本。

版本信息位于 `app/src/main/AndroidManifest.xml`（`versionName 0.5.0`，`versionCode 8`）。默认输出文件名中的版本号来自 `scripts/build_apk.sh`。

## 7. 大于 2 GiB 的 APK 发布分包

GitHub 单个发布附件上限为 2,147,483,648 字节，而 arm64 APK 为 2,449,723,616 字节。因此发布时把 APK 切成两段：

```bash
split -b 1300M -d --numeric-suffixes=1 -a 1 dist/localinterp-0.5.0-arm64-v8a.apk dist/localinterp-0.5.0-arm64-v8a.apk.part
```

发布附件命名为 `localinterp-0.5.0-arm64-v8a.apk.part1` 和 `localinterp-0.5.0-arm64-v8a.apk.part2`。用户安装前合并并校验：

```bash
cat localinterp-0.5.0-arm64-v8a.apk.part1 localinterp-0.5.0-arm64-v8a.apk.part2 > localinterp-0.5.0-arm64-v8a.apk
sha256sum localinterp-0.5.0-arm64-v8a.apk
```

合并文件的 SHA-256 应为 `6a7f41d635ca6d1101d1ced3f63f44fa6721c9734fd037e476f7eb3c98a664bf`。

## 8. 静态校验

```bash
$ANDROID_SDK_ROOT/build-tools/36.0.0/zipalign -c -P 16 4 dist/localinterp-0.5.0-arm64-v8a.apk
$ANDROID_SDK_ROOT/build-tools/36.0.0/apksigner verify --print-certs dist/localinterp-0.5.0-arm64-v8a.apk
```

APK 构建脚本会自动执行 `apksigner verify`。测试方法见 [testing.md](testing.md)：

```bash
bash tests/run_unit_tests.sh
bash tests/run_emulator_tests.sh
python3 tests/run_ui_tests.py
```
