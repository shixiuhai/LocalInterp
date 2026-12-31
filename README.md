# 本地同传 · LocalInterp v0.2.1

**手机端完全离线的语音同声传译**：Silero VAD 人声检测 → 语言等待窗（tinylid）→ TinyASR 流式识别 → 机器翻译（OPUS-MT / HPLT int8，ONNX Runtime）→ Piper VITS int8 语音合成（sherpa-onnx）。模型全部打进 APK，不联网、不上传音频。

- **9 种语言**：中文、English、Oʻzbekcha（乌兹别克语）、Русский、Українська、日本語、Español、Français、Deutsch
- **全局语言对**：顶部胶囊 `中文 ⌄ ⇄ English ⌄` 任选 A/B 两种语言；**默认 中文 ⇄ English**，乌兹别克语等 8 种其他语言在底部弹层直接可选；说话自动识别是 A 还是 B，**自动译成另一种语言并播报**（双向）
- **现代布局（v0.2.1 重构）**：底部导航（同传 / 对话 / 文本）、语言对胶囊、同传聊天气泡、面对面对话上下分屏 + 上半屏倒置、文本翻译大输入卡、Bottom Sheet 选语言/设置、vector 图标 + Ripple、跟随系统亮/暗主题；调研与设计见 [docs/ui-redesign.md](docs/ui-redesign.md)
- **标准能力**：Silero VAD 人声检测（默认开）；**播报中语音打断（Barge-in）** + AEC 回声消除（默认开，可在设置关闭）；AudioFocus 与其他音频互让；前台服务通知栏「停止」；按语言对按需解压模型
- 不用 llama.cpp / GGUF / GPU / NPU / Google 服务；Android 8.0+、arm64-v8a
- APK 约 **1.09 GiB**；首次使用某语言对只解压该 pair 模型（默认 zh↔en 约 373 MiB，zh↔uz 约 590 MiB）

| 亮色 · 同传 | 亮色 · 对话 | 亮色 · 文本 |
|---|---|---|
| ![同传](docs/screenshots/main_listen.png) | ![对话](docs/screenshots/main_talk.png) | ![文本](docs/screenshots/main_read.png) |

| 语言选择 Bottom Sheet | 设置 Bottom Sheet | 暗色模式 |
|---|---|---|
| ![语言](docs/screenshots/language_picker.png) | ![设置](docs/screenshots/settings_sheet.png) | ![暗色](docs/screenshots/main_listen_dark.png) |

---

## 1. 下载与安装（局域网）

- 下载页：**<http://<LAN-IP>:8096/>**
- arm64 直链（手机）：**<http://<LAN-IP>:8096/localinterp-0.2.1-arm64-v8a.apk>**
- x86_64 测试包（模拟器）：<http://<LAN-IP>:8096/test/localinterp-0.2.1-x86_64.apk>
- arm64：`1,165,984,382 B`（约 1.09 GiB），SHA-256 `e5bb9bea3faa30b37b5ea3b7ee71baba45656e6f7949ae9cf01417882f16bd73`
- x86_64：`1,178,198,642 B`，SHA-256 `c6d5dd8f5e6699d49fce8d6e380741436d8d61bf14cd31951e4f0e18b01b006c`
- GitHub 仓库：见本仓库 Releases / 源码；模型与 APK 不入库（见 [docs/models.md](docs/models.md)）。
- 要求：Android 8.0（API 26）及以上、arm64-v8a；安装前预留约 **2.5 GB**（APK 约 1.1 GiB + 首次解压 320–590 MiB）；切换语言对只补解压新模型。
- 测试状态：Android 13 x86_64 模拟器 e2e **14/14** 通过、JVM 单测 **15/15**；**Redmi K40 真机尚未连上 adb，真机麦克风/扬声器/语音打断待复测**（见 [docs/testing.md](docs/testing.md)）。

## 2. 使用说明

1. **选语言对**：点顶部语言胶囊（中文 / English / …），底部弹层列出 9 种语言（中文、English、Oʻzbekcha、Русский、Українська、日本語、Español、Français、Deutsch）；`⇄` 交换。选择保存为全局语言对，所有模式共用。默认 **中文 ⇄ English**。
2. **同传**（底部第一个 Tab）：空状态点「开始同传」。说 A 语言 → 译文与播报自动是 B；对方说 B → 自动识别为 B，译文与播报切回 A。说话时显示实时卡，句末收入左下原文 / 右下译文的聊天气泡。**播报中直接开口说话可打断播报并继续识别**（AEC + VAD）。
3. **对话**（底部第二个 Tab）：手机放中间；默认「自动互译」。上半屏是对方（B 侧）的译文大卡，点中间翻转图标可 180° 倒置给对方看；下半屏是 A 侧。两侧各有一个「说 X」胶囊（直接以该语言开始/切换本次会话）；也可点「锁定 A / 锁定 B / 自动互译」。中间右侧圆形按钮开始/停止。
4. **文本**（底部第三个 Tab）：选择 `A → B` 或 `B → A`，输入文字 →「翻译并朗读」或「仅朗读」；结果保存为 `text_test_out.wav`。调试 WAV 文件测试在右上角设置 →「调试：WAV 文件测试」。
5. **设置**（右上角图标）：语言 A/B、交换、语音播报开关、语音打断播报（VAD）开关、调试 WAV、关于。

文件位置：`/sdcard/Android/data/com.shixiuhai.localinterp/files/`。权限：麦克风、通知（前台服务）；无 INTERNET 权限。前台服务通知带「停止」按钮。

## 3. 标准能力（生产级默认）

| 能力 | 说明 |
|---|---|
| **VAD 人声检测** | Silero VAD（ORT Java，64 样本上下文 + 512 样本窗，状态跨块）；同时驱动语言等待窗、切句静音和打断检测；修掉了 v0.1 固定 RMS 阈值在真机底噪下失效导致“一句后检测不到”的问题 |
| **语音打断（Barge-in）** | TTS 播报期间保留采集，独立 Silero VAD 实例检测持续人声：开启 AEC 时 1 块（200 ms）预热 + 2 块（400 ms）连续概率 ≥0.80 触发；无 AEC 时 3 块（600 ms）且阈值 ≥0.93；触发后 `AudioPlayer.stop()` 并把缓存的人声块回放到 ASR 队列继续识别；设置里可关闭 |
| **回声控制** | `AcousticEchoCanceler` 附加到 `AudioRecord` 会话（设备可用则启用），无 AEC 时自动提高打断阈值/时长 |
| **AudioFocus** | 播报请求 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`；被电话/其他音频抢焦点立即停止；播完释放 |
| **前台服务** | microphone + mediaPlayback 类型；通知「停止」动作一键结束并释放麦克风 |
| **会话恢复** | 无文本 3.5 s 自动放弃会话并重听；所有结束/异常路径 `try/finally` 复位；半双工 `muteMic` 必复位；AudioPlayer 每播放独立取消令牌 + `onDone` 必回调 |
| **双向语言检测** | 全局 pair {A,B} 候选；tinylid 概率 ≥0.30 判定，或 ≥0.05 且 ≥ 另一候选 1.33 倍弱判定；否则停顿/超时回退上一句 |
| **模型按需** | manifest v2 按 group 只解压当前 pair；运行时 `retain` 释放不用的 ASR 包/音色/MT 方向 |

## 4. 本次修复与变更（v0.1 → v0.2.x）

- v0.2.0：9 语种全链路、全局语言对、双向自动、Silero VAD + 会话回收 + AudioPlayer/muteMic 修复、多语种/9 音色（sherpa-onnx 1.13.8 + espeak-ng-data）、HPLT uz↔en ONNX、布局第一版。
- v0.2.1：默认语言对改为 **中文 ⇄ English**（乌兹别克语可选）；布局按调研重构（见 [docs/ui-redesign.md](docs/ui-redesign.md)）；新增语音打断 + AEC + AudioFocus + 通知栏停止；代码注释与文档/发布同步。

## 5. 技术栈（全部离线）

| 环节 | 模型 / 运行时 | 体积（解压后） | 许可 |
|---|---|---:|---|
| 人声检测 | **Silero VAD**（随 TinyASR 的 `silero_vad.onnx`，ORT Java） | 2.1 MiB | MIT |
| 语言识别 | **tinylid**（79 语种）、`tinypar` | 5.0 MiB | Apache-2.0 / MIT |
| 语音识别 | **TinyASR** 6 个语言包：`zh`、`en-ru-uk`、`uz`、`ja`、`en-es-it-pt`、`fr-de` | 35–48 MiB / 包 | Apache-2.0（YODAS CC BY 3.0） |
| 翻译 | **OPUS-MT int8 ONNX**：`zh↔en`、`en-mul`/`mul-en`（120 语经英语中转）；**HPLT uz↔en**（Marian 转 ONNX int8，lm_head 去重） | ~108–114 MiB / 方向 | CC-BY 4.0 |
| 语音合成 | **Piper VITS int8** × 9 语种 + **espeak-ng-data**；sherpa-onnx **1.13.8** | 17.8 MiB / 音色 + 19 MiB | 各音色 CC0 / CC-BY 4.0 / Apache-2.0；espeak-ng-data GPL-3.0 |
| 运行时 | ONNX Runtime Android 1.32.0（Java API）；sherpa-onnx 1.13.8 | — | MIT / Apache-2.0 |

**链路**：`AudioRecord 16 kHz (+AEC) → Silero VAD → LanguageGate → TinyASR → MT（直译或经英语中转）→ Piper TTS → AudioTrack（AudioFocus；播报中 VAD 打断）`。
**明确没有用**：llama.cpp、GGUF、edge-tts、NLLB、Google 服务、GPU/NPU。

## 6. 目录结构

```
LocalInterp/
├── app/src/main/            Android 源码（Java，无 AndroidX/Gradle；res/drawable vector 图标）
├── native/tinyasr_jni.c     TinyASR/tinylid JNI 桥
├── scripts/
│   ├── fetch_third_party.sh 下载 ORT AAR / sherpa 1.13.8 jar+jni
│   ├── build_native.sh      Rust + NDK 交叉编译 libtinyasr_jni.so
│   ├── prepare_assets.py    模型 hardlink → build/assets + manifest v2（按组解压）
│   ├── convert_marian_to_onnx.py  HPLT/Marian npz → int8 ONNX（lm_head 去重）
│   ├── prepare_piper_voice.py     Piper 音色 → int8 + tokens + 元数据
│   └── build_apk.sh         aapt2(含 R.java) + javac + d8 + zipalign -P 16 + apksigner
├── tests/                   JVM 单测 + 模拟器 e2e + WAV fixtures + asr_cli.c
├── docs/                    需求 / 架构 / 构建 / 测试 / 模型 / 许可 / UI 重构 / changes / evidence / screenshots
├── third_party/             TinyASR 源码（二进制下载物不入库，见 third_party/README.md）
├── deploy/                  nginx 站点配置
└── dist/                    下载页 index.html + APK（APK 不入库）
```

## 7. 构建与测试

```bash
cd LocalInterp
bash scripts/fetch_third_party.sh                 # ORT AAR + sherpa 1.13.8（TinyASR 源码已随库）
# 模型：按 docs/models.md 准备 models/（TinyASR 包、OPUS-MT/HPLT ONNX、Piper 音色）
python3 scripts/prepare_assets.py
bash scripts/build_native.sh                      # 可选；重编 libtinyasr_jni.so（Rust + NDK）
bash scripts/build_apk.sh x86_64                  # dist/localinterp-0.2.1-x86_64.apk
bash scripts/build_apk.sh arm64-v8a               # dist/localinterp-0.2.1-arm64-v8a.apk
bash tests/run_unit_tests.sh                      # 15 项 JVM 单测
bash tests/run_emulator_tests.sh                  # 模拟器 e2e（14 项）
```

详见 [docs/build.md](docs/build.md)、[docs/testing.md](docs/testing.md)、[docs/models.md](docs/models.md)、[docs/ui-redesign.md](docs/ui-redesign.md)。

## 8. 已知限制

- **真机麦克风 / 扬声器 / 语音打断 / AEC 未复测**：K40 无线调试未开、adb 不可达；模拟器无音频设备，打断路径只做编译与回归验证。
- **APK 体积**：9 语种全内置导致约 1.1 GiB；运行时只加载当前 pair（zh↔uz 会话峰值约 0.6–0.8 GB 内存）。
- **翻译质量**：zh↔en、uz↔en 用专用模型；其他语言经英语两步中转；乌兹别克语短句偶有误译。
- **TTS**：除中文 pinyin 词典外使用 espeak-ng 音素；日语长句停顿偏多；未做完整数字/日期 TN。
- 未做 KV cache、历史持久化、媒体内录、流式边译边播、完整转场动画。
