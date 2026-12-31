# 本地同传 · LocalInterp v0.5.0

**手机端完全离线的语音同声传译**：Silero VAD 人声检测 → 语言等待窗（tinylid）→ TinyASR 流式识别 → 机器翻译（OPUS-MT / HPLT int8，ONNX Runtime）→ Piper VITS int8 语音合成（sherpa-onnx）。模型全部打进 APK，不联网、不上传音频。

- **9 种语言**：中文、English、Oʻzbekcha（乌兹别克语）、Русский、Українська、日本語、Español、Français、Deutsch
- **全局语言对**：顶部胶囊 `中文 ⌄ ⇄ English ⌄` 任选 A/B 两种语言；**默认 中文 ⇄ English**，乌兹别克语等 8 种其他语言在底部弹层直接可选；说话自动识别是 A 还是 B，**自动译成另一种语言并播报**（双向）
- **现代布局与自然交互（v0.4.0 起）**：底部导航（同传 / 对话 / 文本）、语言对胶囊、同传大圆麦克风 + 气泡；面对面对话上下圆角屏 + 每侧「按住说 X」：按下只激活本侧，**松开后先显示识别原文，再显示译文，最后合成播报**；录音时可滑出按钮「松开取消」，识别/翻译/合成/播报阶段发起侧按钮变「取消本轮」，同传页底部也有「取消本轮」；上半屏可 180° 倒置；顶部语言对选择/互换/Oʻzbekcha 切换全页联动；调研与设计见 [docs/ui-redesign.md](docs/ui-redesign.md)
- **标准能力**：Silero VAD 人声检测（默认开）；**半双工防自环**（句子结束→翻译→合成→播报→400 ms 尾音期间，播报音频绝不进入识别）；**语音打断（需 AEC，默认开可关）**；AudioFocus；前台服务通知栏「停止」；按语言对按需解压模型
- 不用 llama.cpp / GGUF / GPU / NPU / Google 服务；Android 8.0+、arm64-v8a
- **翻译质量优先（v0.5.0）**：9 语种中每个语言 ↔ 英语共 16 个**专用 bilingual OPUS-MT / HPLT 模型**，任意两语种经英语中转时两段都是专用模型；全部方向 beam=4 解码、英文缩写展开、常用短语校正。72 方向 chrF 矩阵评测平均 **88.0**（v0.4.0 基线 60.1）
- APK 约 **2.28 GiB**（质量优先，模型全覆盖）；首次使用某语言对只解压该 pair 模型（zh↔en 373 MiB、zh↔uz 590 MiB、zh↔ja 728 MiB、fr↔de 522 MiB）

| 亮色 · 同传 | 同传运行中 | 亮色 · 接受文本翻译 | 亮色 · 文本 |
|---|---|---|---|
| ![同传](docs/screenshots/main_listen.png) | ![运行](docs/screenshots/main_listen_running.png) | ![对话](docs/screenshots/main_talk.png) | ![文本](docs/screenshots/main_read.png) |

| 对话 · 按住说 English（仅本侧激活） | 对话 · 松开后结果 | 对话 · 暗色 | 倒置暗色 |
|---|---|---|---|
| ![按住](docs/screenshots/main_talk_holding.png) | ![结果](docs/screenshots/main_talk_result.png) | ![对话暗色](docs/screenshots/main_talk_dark.png) | ![倒置](docs/screenshots/talk_flip_dark.png) |

| 语言选择 Bottom Sheet | 设置 Bottom Sheet | 暗色同传 |
|---|---|---|
| ![语言](docs/screenshots/language_picker.png) | ![设置](docs/screenshots/settings_sheet.png) | ![暗色](docs/screenshots/main_listen_dark.png) |

---

## 1. 下载与安装

- GitHub 仓库：**<https://github.com/shixiuhai/LocalInterp>**（源码/文档/Release；模型与 APK 不入库）
- 局域网下载站（内网）：见发布说明；下载页与直链由 nginx 提供（`dist/`），提供完整 arm64 APK。
- GitHub Release v0.5.0：GitHub 单附件限制 2 GiB，2.28 GiB 的 APK 拆成 `localinterp-0.5.0-arm64-v8a.apk.part1`（1.30 GB）+ `.part2`（1.15 GB）；下载后用 `cat *.part1 *.part2 > localinterp-0.5.0-arm64-v8a.apk` 合并，SHA-256 应为 `6a7f41d635ca6d1101d1ced3f63f44fa6721c9734fd037e476f7eb3c98a664bf`。

- arm64：`2,449,723,616 B`（约 2.28 GiB），SHA-256 `6a7f41d635ca6d1101d1ced3f63f44fa6721c9734fd037e476f7eb3c98a664bf`
- x86_64：`2,461,941,972 B`，SHA-256 `a30c34289ed316eb0eb1f022412a89416e0e432ff7210383681cb81530fbeecf`
- 要求：Android 8.0（API 26）及以上、arm64-v8a；安装前预留约 **4 GB**（APK 2.28 GiB + 首次解压 320–730 MiB）；切换语言对只补解压新模型。
- 测试状态：JVM 单测 **36/36**、模拟器 e2e **28/28**、模拟器 UI 交互 **25/25**（`docs/testing-plan.md`）；**Redmi K40 真机尚未连上 adb，真机麦克风/扬声器/语音打断待复测**（见 [docs/testing.md](docs/testing.md)）。

## 2. 使用说明

1. **选语言对**：点顶部语言胶囊（中文 / English / …），底部弹层列出 9 种语言（中文、English、Oʻzbekcha、Русский、Українська、日本語、Español、Français、Deutsch）；`⇄` 交换。选择保存为全局语言对，所有模式共用。默认 **中文 ⇄ English**。
2. **同传**（底部第一个 Tab）：点底部居中的大圆形麦克风开始（运行时显示脉冲环并变红为停止）。说 A 语言 → 译文与播报自动是 B；对方说 B → 自动识别为 B，译文与播报切回 A。说话时显示实时卡，句末收入左下原文 / 右下译文的聊天气泡。**播报期间为半双工**：播报音频不会进入识别（句子结束→翻译→合成→播报→400 ms 尾音全程静音），带 AEC 的设备可直接开口打断播报。
3. **对话**（底部第二个 Tab，面对面对话）：手机放中间。上半屏给对面（English，可点中间翻转图标 180° 倒置），下半屏给自己（中文）。**每侧一个「按住说 X」按钮**：按住时只激活本侧并录该侧语言（另一侧变淡禁用）；**松开后识别原文先上屏 → 译文上屏 → 再合成并播报**；录音中把手指移出按钮会变「松开取消」；识别/翻译/合成/播报阶段本侧按钮变「取消本轮」，点按立即中止本轮（另一侧仍可按新按钮打断并开始下一轮）。两侧语言没有先后。
4. **文本**（底部第三个 Tab）：选择 `A → B` 或 `B → A`，输入文字 →「翻译并朗读」或「仅朗读」；结果保存为 `text_test_out.wav`。调试 WAV 文件测试在右上角设置 →「调试：WAV 文件测试」：内置中文/English 示例 WAV 一键载入，也可选手机里的 WAV 或应用目录已有文件。
5. **设置**（右上角图标）：语言 A/B、交换、语音播报开关、语音打断播报（VAD）开关、调试 WAV、关于。

文件位置：`/sdcard/Android/data/com.shixiuhai.localinterp/files/`。权限：麦克风、通知（前台服务）；无 INTERNET 权限。前台服务通知带「停止」按钮。

## 3. 标准能力（生产级默认）

| 能力 | 说明 |
|---|---|
| **VAD 人声检测** | Silero VAD（ORT Java，64 样本上下文 + 512 样本窗，状态跨块）；同时驱动语言等待窗、切句静音和打断检测；修掉了 v0.1 固定 RMS 阈值在真机底噪下失效导致“一句后检测不到”的问题 |
| **半双工防自环** | 句子结束即暂停识别并清空队列；翻译、合成、播报、400 ms 尾音期间播报音频绝不进入 ASR；多段排队全部播完才重新开麦；播报前也清空缓冲。彻底避免 TTS 被麦克风重新识别造成无限互译 |
| **语音打断（Barge-in）** | 仅在 `AcousticEchoCanceler` 实际启用时生效；播报中独立 Silero VAD 检查 200 ms 块，需连续 2 块同时满足 VAD ≥0.80 且 RMS ≥ max(0.055, 回声基线×2.2)；触发后 `AudioPlayer.stop()`、清空队列、320 ms 尾音守卫后重新监听（不回放缓存块）；无 AEC 设备自动不触发；设置可关闭 |
| **回声控制** | `AcousticEchoCanceler` 附加到 `AudioRecord` 会话（设备可用则启用），无 AEC 时自动提高打断阈值/时长 |
| **AudioFocus** | 播报请求 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`；被电话/其他音频抢焦点立即停止；播完释放 |
| **前台服务** | microphone + mediaPlayback 类型；通知「停止」动作一键结束并释放麦克风 |
| **会话恢复** | 无文本 3.5 s 自动放弃会话并重听；所有结束/异常路径 `try/finally` 复位；半双工 `muteMic` 必复位；AudioPlayer 每播放独立取消令牌 + `onDone` 必回调 |
| **双向语言检测** | 全局 pair {A,B} 候选：tinylid ≥0.30 判定，或 ≥0.05 且 ≥ 另一候选 1.33 倍弱判定；短句（150–450 ms）也送 LID；停顿/超时低置信回退上一句。**外加双语言包仲裁（LangArbiter）**：无文本、脚本不符、词时间覆盖率 <0.45 或 LID 低置信时，用另一语种包重放同一段音频；先比识别文字的语种脚本，双方都像本语言时比**词时间覆盖率**（正确语言包会覆盖整句 ~0.7–0.95，错误语言包的幻觉只覆盖 ~0–0.3，且绝不用字符长度——英文幻觉比中文原句更长，会把中文误判成英文）；判定后回写 gate 的上一句语言，避免错误语言一直沿用 |
| **按住说话（PTT）** | 对话页每侧固定语言录音；按下只启动本侧，松开才进入识别/翻译/合成；Silero VAD 自动裁掉首尾静音；与半双工播报互斥（按下会立即停止上一段播报）；最长 30 s，说完自动复位 |
| **模型按需** | manifest v2 按 group 只解压当前 pair；运行时 `retain` 释放不用的 ASR 包/音色/MT 方向 |

## 4. 本次修复与变更（v0.1 → v0.2.x）

- v0.2.0：9 语种全链路、全局语言对、双向自动、Silero VAD + 会话回收 + AudioPlayer/muteMic 修复、多语种/9 音色（sherpa-onnx 1.13.8 + espeak-ng-data）、HPLT uz↔en ONNX、布局第一版。
- v0.2.1：默认语言对改为 **中文 ⇄ English**（乌兹别克语可选）；布局按调研重构；新增 AudioFocus + 通知栏停止。
- v0.2.2：修复播放自环（半双工 + 400 ms 尾音守卫 + 打断不回放 + AEC 要求）；第二轮交互自然化（大圆形麦克风 + 脉冲环、对话页两侧麦克风即开始/停止并去掉重复控制、底部导航图标与文字对齐）；全部测试复跑通过。
- v0.5.0：翻译质量优先大改——72 方向 chrF 矩阵评测（60.1 → 88.0）；16 个专用双语模型替换共享多语枢纽；全方向 beam=4；英文缩写展开、en→ja/en→uz/uz→en 常用短语校正；APK 增至 2.28 GiB。
- v0.4.0：对话页渐进上屏（原文→译文→播报）+ 全阶段取消（滑出取消 / 取消本轮 / 同传取消本轮）；乌兹别克语 beam=4、英文缩写展开、常用口语短语校正（zh↔uz 翻译修复）；顶部语言对切换全页联动并停止旧会话；调试 WAV 内置示例/文件选择/明确提示；新增测试计划、28 项 e2e、25 项 uiautomator UI 测试与质量/性能/内存报告。
- v0.3.1：修复 v0.3.0 引入的语言误判——中文被英文语言包幻觉成英文→翻译回中文（听到的目标语音还是中文）。改用脚本 + 词时间覆盖率仲裁，错误门控可在两种方向自动纠正；新增强制错门控测试与 LangArbiter 单测。
- v0.3.0：**双向自动检测修复**（短句 LID + 低置信/脚本不符时用另一语种重新识别，说 A→B、说 B→A 不再依赖手动切换）；**对话页改为按住说话**（松开即翻译并朗读，按下只激活本侧，修复“一侧按钮点亮另一侧”）；对话页圆角分屏卡片 + 激活高亮 + 亮/暗重绘；测试扩到 JVM 27、模拟器 e2e 18。

## 5. 技术栈（全部离线）

| 环节 | 模型 / 运行时 | 体积（解压后） | 许可 |
|---|---|---:|---|
| 人声检测 | **Silero VAD**（随 TinyASR 的 `silero_vad.onnx`，ORT Java） | 2.1 MiB | MIT |
| 语言识别 | **tinylid**（79 语种）、`tinypar` | 5.0 MiB | Apache-2.0 / MIT |
| 语音识别 | **TinyASR** 6 个语言包：`zh`、`en-ru-uk`、`uz`、`ja`、`en-es-it-pt`、`fr-de` | 35–48 MiB / 包 | Apache-2.0（YODAS CC BY 3.0） |
| 翻译 | **16 个专用 int8 ONNX**：`zh↔en`、`uz↔en`(HPLT)、`ja↔en`、`fr↔en`、`es↔en`、`de↔en`、`ru↔en`、`uk↔en`；非英语对经英语中转（两段专用）；全方向 beam=4 | 106–240 MiB / 方向 | CC-BY 4.0 |
| 语音合成 | **Piper VITS int8** × 9 语种 + **espeak-ng-data**；sherpa-onnx **1.13.8** | 17.8 MiB / 音色 + 19 MiB | 各音色 CC0 / CC-BY 4.0 / Apache-2.0；espeak-ng-data GPL-3.0 |
| 运行时 | ONNX Runtime Android 1.32.0（Java API）；sherpa-onnx 1.13.8 | — | MIT / Apache-2.0 |

**链路**：`AudioRecord 16 kHz (+AEC) → Silero VAD → LanguageGate → TinyASR（+ 另一语种脚本/覆盖率仲裁）→ MT（直译或经英语中转）→ Piper TTS → AudioTrack（AudioFocus；播报中 VAD 打断）`；对话页为 `按住录音（固定侧语言）→ 松开 → TinyASR → MT → Piper → 另一侧显示+朗读`。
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
bash scripts/build_apk.sh x86_64                  # dist/localinterp-0.3.1-x86_64.apk
bash scripts/build_apk.sh arm64-v8a               # dist/localinterp-0.3.1-arm64-v8a.apk
bash tests/run_unit_tests.sh                      # 36 项 JVM 单测
python3 tests/run_ui_tests.py                     # 25 项模拟器 UI 交互测试
bash tests/run_emulator_tests.sh                  # 模拟器 e2e（28 项）
```

详见 [docs/build.md](docs/build.md)、[docs/testing.md](docs/testing.md)、[docs/models.md](docs/models.md)、[docs/ui-redesign.md](docs/ui-redesign.md)。

## 8. 已知限制

- **真机麦克风 / 扬声器 / 语音打断 / AEC 未复测**：K40 无线调试未开、adb 不可达；模拟器无音频设备，打断路径只做编译与回归验证。
- **APK 体积**：v0.5.0 为质量引入 16 个专用 MT 模型，约 2.28 GiB；运行时只加载当前 pair，按 pair 只解压所需模型。
- **翻译质量**：任意两语种均可用；非英语对经英语两步中转；72 方向矩阵平均 chrF 88.0，剩余差异主要是同义改写（详见 docs/evidence/mt-matrix-v0.5.0.md）；乌兹别克语常用口语短语已校正，长句受 HPLT 模型能力限制。
- **TTS**：除中文 pinyin 词典外使用 espeak-ng 音素；**日语音色含汉字句子回识别 CER 1.0（可懂度差，见 docs/evidence/quality-v0.4.0.md）**；未做完整数字/日期 TN。
- **乌兹别克语翻译**：HPLT 模型 + beam=4 + 常用短语校正表；短语表覆盖旅行/寒暄常用句，长句质量受模型能力限制。
- 未做 KV cache、历史持久化、媒体内录、流式边译边播、完整转场动画。
