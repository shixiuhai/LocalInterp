# 构建说明 · LocalInterp v0.3.1

手工 Android 构建（不依赖 Gradle/AndroidX/Kotlin 网络下载）：`aapt2` + `javac` + `d8` + `zipalign -P 16` + `apksigner`。

## 环境

- JDK 17：`${JAVA_HOME:-$HOME/java/jdk-17.0.2}`
- Android SDK：`${ANDROID_SDK_ROOT:-$HOME/android-sdk}`（build-tools 36.0.0、platform android-34、NDK 28.0.13004108）
- Rust：`$HOME/.cargo/bin`（1.101，targets aarch64-linux-android / x86_64-linux-android）
- Python 3 + onnx / onnxruntime / soundfile（仅模型准备/转换用；APK 运行不依赖 Python）

## 步骤

```bash
cd LocalInterp
bash scripts/fetch_third_party.sh      # 下载 ORT AAR / sherpa 1.13.8 jar + jni（TinyASR 源码已随库）

# 1) 首次编译 native（TinyASR JNI；已有 build/native 可跳过）
bash scripts/build_native.sh

# 2) 资源清单（hardlink models/ → build/assets/models + manifest v2）
python3 scripts/prepare_assets.py

# 3) 构建 APK（arm64-v8a 正式包 / x86_64 模拟器测试包）
bash scripts/build_apk.sh x86_64
bash scripts/build_apk.sh arm64-v8a

# 4) 测试
bash tests/run_unit_tests.sh
cp dist/localinterp-0.3.1-x86_64.apk dist/test/
bash tests/run_emulator_tests.sh
```

`build_apk.sh` 关键点：
- Native：`build/jars/ort_classes.jar`（onnxruntime-android-1.32.0.aar）、`third_party/sherpa-onnx-jvm-1.13.8.jar`、`third_party/sherpa-onnx-jni-1.13.8-<abi>.so`（来自 GitHub release 的 static-link tarball）、`build/native/<abi>/libtinyasr_jni.so`、ORT 的 `libonnxruntime.so` + `libonnxruntime4j_jni.so`。
- 资源：`aapt2 compile/link --java build/gen` 先生成 R.java（供 javac 引用 vector 图标）再编译；APK 中 assets 用 `zip -0` 存储，`zipalign -P 16` 满足 16 KB 页对齐，`apksigner` v1+v2+v3（keystore `deploy/localinterp.keystore`，store/key 密码 `localinterp`）。
- 版本：`AndroidManifest.xml` versionName 0.3.1 / versionCode 6；输出 `dist/localinterp-0.3.1-<abi>.apk` 与 `.sha256`。

## 模型转换（可复现）

- **Piper 音色**：`python3 scripts/prepare_piper_voice.py <voices.json 中的 onnx 相对路径去扩展名> models/piper/<lang> <Language> <voice>`；乌兹别克语旧 revision 用 `PIPER_REVISION=fec14c5593` + `uz/uz_UZ/cv30fd02/medium/uz_UZ-cv30fd02-medium`。
- **HPLT uz↔en**：下载 `HPLT/translate-{uz-en,en-uz}-v2.0-hplt_opus` 的 `model.npz.best-chrf.npz`（改名 `model.npz`）→ `python3 scripts/convert_marian_to_onnx.py --src <dir> --out models/opus/<dir>`（需 torch CPU + transformers + onnx/onnxruntime；脚本内含 tokenizer.json 生成、ONNX 导出、int8 量化、lm_head 去重）。
- **TinyASR 语言包**：从 HF `TelegramMessenger/TinyASR/models/<pack>.tzf.gz` 下载到 `models/tinyasr/`。

## 本地 HTTP 下载站

- nginx 片段 `deploy/localinterp.conf` → `/etc/nginx/conf.d/localinterp.conf`，监听 8096，root `dist/`；重载 `/usr/sbin/nginx -s reload`。
- 站点：`http://<LAN-IP>:8096/`（`dist/index.html`）。
