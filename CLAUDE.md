# LocalInterp 项目约定（给后续会话）

## 是什么

Android 端完全离线同声传译 App：Silero VAD → TinyASR（6 包，9 语种）→ OPUS-MT/HPLT int8 ONNX（ONNX Runtime Java）→ Piper int8（sherpa-onnx 1.13.8）。模型全部内置 APK 并按语言对按需解压；全局语言对 A/B 自动双向互译（默认 **中文 ⇄ English**，乌兹别克语可选）；三种模式（同传收听 / 面对面对话 / 朗读·文本）。**不用 llama.cpp/GGUF、不联网、不依赖 Google 服务、不用 GPU/NPU。**

## 硬约束（老板多轮确认）

- 模型要打进 APK（不是首次联网下载）；v0.5.0 APK ≈ 2.28 GiB（arm64 2,449,723,616 B, v0.5.0；16 个专用 MT 方向），解压后 1087.3 MiB；按语言对只解压 320–590 MiB。
- 不用 llama.cpp；翻译走 ONNX Runtime Android + OPUS-MT/HPLT ONNX；TTS 小：Piper int8 17.8 MiB/音色 + espeak-ng-data 19 MiB。
- 语言 9 种：zh, en, uz（Latin）, ru, uk, ja, es, fr, de；全局语言对可选乌兹别克语（9 语种列表）；默认 zh↔en。
- 双向自动：同传永远 auto；面对面对话默认 auto + 可选锁 A/B；不能只输入一种语言。
- 代码风格：Java 正文不内联全限定类名，一律 import 短名。无 AndroidX/Gradle/Kotlin（手工 aapt2+javac+d8+apksigner）。
- 界面参考小米 AI 翻译（语言卡片、两侧麦克风、上半屏倒置、阅读/直面）、Apple 翻译（对话）、讯飞（双栏）。

## 常用命令

```bash
cd LocalInterp
bash scripts/build_native.sh          # 可选：重编 libtinyasr_jni.so（Rust + NDK）
python3 scripts/prepare_assets.py     # 模型 hardlink → build/assets + manifest v2（按 group）
bash scripts/build_apk.sh arm64-v8a   # dist/localinterp-0.5.0-arm64-v8a.apk（手机）
bash scripts/build_apk.sh x86_64      # dist/localinterp-0.5.0-x86_64.apk（模拟器）
bash tests/run_unit_tests.sh          # 36 项纯 Java 单测
bash tests/run_emulator_tests.sh      # Android 模拟器 e2e（emulator-5554，28 项；UI 测试 25 项（python3 tests/run_ui_tests.py））
bash scripts/fetch_third_party.sh     # 新机器：下载 ORT AAR + sherpa 1.13.8 jar/jni
# 下载站：/etc/nginx/conf.d/localinterp.conf（8096）→ dist/
```

工具链：JDK17 `${JAVA_HOME:-$HOME/java/jdk-17.0.2}`；SDK `${ANDROID_SDK_ROOT:-$HOME/android-sdk}`（build-tools 36.0.0、platform android-34、NDK 28.0.13004108）；Rust `$HOME/.cargo/bin`（1.101）；代理 `http://<proxy>:7890`。

## 关键文件

- `Pipeline.java` — 线程编排 + `AsrStream`（VAD → LanguageGate → TinyASR → 切句/无文本看守 → mtQueue）+ `runFileTest` / `runTextTest`。
- `core/Langs.java` — 9 语种注册表 + MT 方向计算（直译/经英语中转）。
- `core/Vad.java` — Silero VAD（ORT Java，576=64 上下文+512 窗，state[2,1,128]）。
- `core/LanguageGate.java` — 纯 Java 语言等待窗；可注入 `Speech`（VAD），无 VAD 时固定 RMS。
- `asr/AsrEngine.java` + `TinyAsr.java` + `native/tinyasr_jni.c` — 语言包懒加载/retain；会话码 zh-Hans、uz-Latn。
- `mt/Tokenizer.java`（纯 Java Unigram）、`mt/MtEngine.java`（方向缓存、en-mul 前缀、英语中转、retainForPair）。
- `tts/TtsEngine.java` — sherpa-onnx 1.13.8 JVM API；zh = lexicon+ruleFsts，其他 = espeak-ng-data。
- `ModelStore.java` — manifest v2 按 group 解压 + SHA-256；`isReadyForPair` / `ensureForPair`。
- `MainActivity.java` / `InterpreterService.java` / `ui/Ui.java` — 程序化 UI + 前台服务。
- 文档：`README.md`、`docs/{requirements,architecture,build,testing,models,licenses}.md`；证据 `docs/evidence`；截图 `docs/screenshots`。

## 坑（别踩）

1. **zh.tzf 没有 EOU head**；zh 静音 0.9 s 切句，其余 1.2 s 兜底。无文本 3.5 s 必须 abort 会话并重开 gate（否则噪声会话卡死吞后续语音）。
2. **固定 RMS 阈值在真机底噪下会失效**：必须用 Silero VAD（`models/tinyasr/silero_vad.onnx`，需 64 样本上下文 + 512 样本窗；直接传 512 概率恒 0.03）。
3. **sherpa-onnx 必须用 1.13.8（保留 espeak 前端）**：2.0.4 移除 espeak 后多语种 Piper 不可用；1.13.8 下英文 `lexicon-en-us` 只出 4096 样本，en 改回 espeak-ng-data（metadata has_espeak=1，tokens 从 phoneme_id_map 单码点生成）。
4. **Piper 原版 ONNX 必须补 metadata**（model_type=vits、sample_rate=22050、has_espeak=1 等）；量化后检查 metadata 是否还在。
5. **许可**：ru 用 `ru_RU-denis-medium`（CC0），不要 irina（Unknown）；espeak-ng-data 是 GPL-3.0（见 licenses.md）。
6. **HPLT uz↔en**：Marian npz → `scripts/convert_marian_to_onnx.py`；转换时必须 `model.tie_weights()` 且导出后去重 lm_head（否则 decoder 92 MB 且权重孤立报错/乱译）；tokenizer.json 由 vocab TSV 生成并对齐 64001（含 `<pad>`=64000）。
7. **OPUS-MT en→zh 目标语 token** `>>cmn_Hans<<` 必须按 id 插入（en-zh id=5）；`en-mul` 用 `>>rus<<`/`>>jpn<<`/`>>uzb_Latn<<` 等；`decoder_model_merged` 空 past 报错，用 `decoder_model_quantized`。
8. **aapt2 大资源**：`zip -0` 追加 assets/lib/dex；`zipalign -P 16 -f 4`；JNI `-Wl,-z,max-page-size=16384`。
9. 模拟器 x86_64 redroid 无音频设备；K40 无线调试关闭，真机待测；`--es` 带空格整条加引号。
10. `tests/run_emulator_tests.sh` 默认 `dist/test/localinterp-0.5.0-x86_64.apk`；下载页只放 arm64（1.1 GiB，注意 nginx 缓存/磁盘）。

## 下一步（P1/P2）

真机 K40 复测（底噪/回声/延迟/内存/耗电）→ 直译 uz↔zh（减两跳误差与内存）→ KV cache / 模型进一步压缩 → 更多语言（ko 需专用 MT）→ 历史持久化、术语表、蓝牙/AEC、媒体内录、SRT。
