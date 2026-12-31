# 需求规格 · LocalInterp v0.3.1（实现状态版）

- 版本：v0.6（2026-12-31），对应调研文档 `docs/research/ondevice-interpreter-2026-12（内部）/REQUIREMENTS.md`
- 硬约束：模型全部打进 APK；不用 llama.cpp / GGUF，走原生（ONNX Runtime Android + 官方 Android 库）；TTS 模型要小；同一会话自动判断源/目标语种；大部分手机通用；三种模式都做。
- v0.2 新增约束（老板 2026-12-31 反馈）：**9 种语言（通用语言 + 乌兹别克语等少数语言）的翻译与合成**；**全局语言对设置（必须包含乌兹别克语）**；**同传双向自动**（说 A 合成 B、对方说 B 自动识别并合成 A，不能只输入一种）；**修复首句翻译后后续语音检测不到 / 人声中断后不实时识别**；**重做页面布局与交互（参考小米 AI 翻译 / Apple 翻译 / 讯飞）**。

## 1. 产品定位

完全离线、装好即用的 Android 语音同声传译 App：Silero VAD → TinyASR 听写 → OPUS-MT/HPLT（ONNX Runtime）翻译 → Piper 朗读；模型全部内置并按语言对按需解压；全局语言对 A/B 自动检测、自动双向互译。

## 2. 语言与语言对

| 项 | 状态 |
|---|---|
| 支持语言（9） | ✅ 中文 zh、English en、Oʻzbekcha（Latin）uz、Русский ru、Українська uk、日本語 ja、Español es、Français fr、Deutsch de |
| 全局语言对 | ✅ 顶部 A/B 卡片点按选择、⇄ 交换，SharedPreferences 持久化，所有模式共享；默认 **zh ⇄ en**；乌兹别克语（uz）在 9 种语言中可选 |
| 双向自动 | ✅ 同传固定 auto；面对面对话默认 auto，可锁定 A/B（小米式两侧按钮）+ 上半屏倒置；每句按识别语种译到另一种语言并 TTS |
| 路由 | ✅ zh↔en、uz↔en 专用直译；en↔其他 mul-en/en-mul；其他语言对经英语中转 |

## 3. 功能需求与实现状态

### FR-01 模型内置与按需解压 — ✅
- 全部模型在 `assets/models/`（Stored），manifest v2 按 `shared / asr:<pack> / tts:<lang> / mt:<dir>` 分组。
- 首启/切换语言对只解压当前 pair 所需文件（默认 zh↔en 373.3 MiB；zh↔uz 589.5 MiB；其他 320–373 MiB），SHA-256 校验、进度页显示当前语言对与 MB。
- APK arm64 ≈1.09 GiB（1,165,962,906 B），x86_64 1.10 GiB；413 个资产文件，解压后 1087.3 MiB。
- 说明：体积偏大来自 9 语种 + 6 个 MT 方向；已通过按 pair 解压与运行时 retain 控制手机存储/内存占用。

### FR-02 音频输入与 VAD — ✅/🟡
- ✅ `AudioRecord` 16 kHz 单声道 200 ms 块；权限请求；前台服务；半双工 + `try/finally` 恢复。
- ✅ **Silero VAD**（随 TinyASR 的 `silero_vad.onnx`，ORT Java 直接推理，64 上下文 + 512 窗，状态跨块）；VAD 判活同时供语言等待窗与会话静音判断；带噪 WAV（底噪 0.025）两句全切出。
- 🟡 真机麦克风底噪/回声待测；未做 AEC/蓝牙/媒体内录（P1）。

### FR-03 流式语音识别 — ✅
- TinyASR 6 个语言包按需加载（zh、en-ru-uk、uz、ja、en-es-it-pt、fr-de）；`retain(a,b)` 释放不用包；会话码映射 zh-Hans / uz-Latn。
- 事件 partial/commit/replace/eou；EOU p>0.5；无 EOU head 包用静音切句（zh 0.9 s，其余 1.2 s）；120 字/8 s 强制切段；**3.5 s 无文本自动放弃会话并重新监听**；所有结束/异常路径 `try/finally` 复位。
- 实测 6 语种 ASR 正确（见 testing.md）；ug 等不在 TinyASR 包列表中的语言未支持。

### FR-04 语言等待窗与双向判定 — ✅
- 缓存 0.8–1.2 s 语音 → tinylid 在 {A,B} 中取最大；阈值 0.30；二选一弱判定（≥0.05 且 ≥ 另一候选 1.33×）；长静音 4 s 丢弃；暂停/超时回退 previousLang/default A。
- 实测 zh/en 混合自动切换 2 段；zh/uz 双向通过（uz→zh 标注正确）。

### FR-05 机器翻译 — ✅
- ONNX Runtime Java 1.32.0；greedy 解码；直译/经英语中转；`en-mul` 目标语言前缀；方向缓存 + `retainForPair`。
- HPLT uz↔en 由 Marian npz 转换（`scripts/convert_marian_to_onnx.py`），int8，lm_head 去重（decoder 92→59 MB）；`tokenizer.json` 纯 Java Unigram 解析 + NFKC。
- 实测：zh↔en 专用模型、zh→uz 经英语中转、en→uz、uz→zh、en→ru/ja/de 均通过；短句乌语偶有误译（模型能力）。

### FR-06 语音合成 — ✅
- Piper VITS int8 9 音色（17.8 MiB/音色）+ espeak-ng-data 19 MiB；sherpa-onnx **1.13.8**（保留 espeak 前端），zh 用 pinyin 词典 + ruleFsts，en 改用 espeak（弃用 lexicon-en-us）。
- 22.05 kHz 输出；`retain({A,B})` 释放不用音色；TTS 样本 >10k（英文 27.5k、中文 47k 等）。
- 已知：日语长句停顿偏多；未做数字/日期完整 TN；espeak-ng-data GPL-3.0 需随附许可。

### FR-07 界面与交互 — ✅
- 参考小米 AI 翻译（源/目标语言选择、两侧麦克风、阅读/直面模式）+ Apple 翻译（对话气泡/自动翻译）+ 讯飞（双栏）：顶部全局语言对卡片（A/⇄/B）、三标签、底部固定控制栏（状态/开始停止/语音播报开关）。
- 同传收听：方向徽标、原文/译文大字、对话记录。
- 面对面对话：自动/锁定 A/锁定 B、上半屏倒置、上下双卡（各带「说 X」）、实时识别行。
- 朗读/文本：A→B / B→A 选择、翻译并朗读 / 仅朗读、语音说明、调试 WAV。
- 语言选择弹窗 9 语种（含 Oʻzbekcha），截图见 `docs/screenshots/`。

### FR-08 测试与证据 — ✅
- JVM 单测 15/15；模拟器 e2e 14/14（含 noisy_two_turns、zh↔uz 双向、en→ru/ja/de）；日志与截图在 `docs/evidence`、`docs/screenshots`。
- 🟡 K40 真机未连 adb，真机麦克风/扬声器/后台保活待老板复测。

## 4. 非功能需求

| 项 | 目标 | 状态 |
|---|---|---|
| 离线 | 无 INTERNET 权限，飞行模式可用 | ✅ |
| 系统 | Android 8.0+ / arm64-v8a | ✅（x86_64 测试包） |
| 内存 | 只加载当前 pair 的 ASR 包/TTS 音色/MT 方向 | ✅ 设计实现；🟡 真机 RSS 待测 |
| 存储 | APK ~1.1 GiB + 当前 pair 解压 320–590 MiB | ✅ 按需解压；切换只补差量 |
| 许可 | 模型/运行时许可随包记录 | ✅ 见 licenses.md（espeak-ng-data GPL-3.0 已注明） |

## 5. 未做 / P1/P2

- 真机 K40 实测与参数微调（P0 验证项）
- 更多语言（韩语需专用 MT；阿拉伯语/越南语/泰语等已有 TinyASR 包与 Piper 音色，可按同模式扩展；APK 继续增大）
- 直接 uz↔zh 模型（减少两跳误差与内存）、KV cache、模型压缩（P2）
- 音频焦点/蓝牙/来电恢复、AEC、媒体内录、术语表 bias、SRT 导出（P1/P2）

## 6. v0.2.1 增补（2026-12-31，布局重构 + 生产级标准能力）

- **默认语言对**：改为 **中文 ⇄ English**；乌兹别克语等 9 语种在语言 Bottom Sheet 中选择（可随时切换并持久化）。
- **UI 重构**：按小米 AI 翻译 / Apple 翻译 / Google 翻译 / 讯飞调研（见 `docs/ui-redesign.md`）；底部导航、语言对胶囊、同传聊天气泡、对话上下分屏 + 180° 倒置、文本大输入卡、Bottom Sheet 语言/设置、vector 图标 + Ripple + 轻震动、跟随系统亮/暗主题。
- **标准能力**：
  - Silero VAD 人声检测（默认开，驱动等待窗/切句/打断）。
  - 播报中语音打断（Barge-in）：独立 VAD + AEC 双阈值（有 AEC 400 ms/0.80，无 AEC 600 ms/0.93），触发停止播报并回放人声块继续识别；设置可关闭。
  - AEC：`AcousticEchoCanceler` 附加 `AudioRecord` 会话。
  - AudioFocus：播报请求 `GAIN_TRANSIENT_MAY_DUCK`，被抢占即停。
  - 前台服务通知「停止」动作。
- **测试**：JVM 15/15；模拟器 e2e 14/14（v0.2.1 包）；真机麦克风/打断/AEC 待测。

## 7. v0.2.2 增补（2026-12-31，播放自环修复 + 交互自然化二轮）

- **播放自环修复**：从句子产出起进入半双工（翻译/合成/播报/尾音都不向 ASR 送流）；播报结束 400 ms 尾音守卫；打断仅在 AEC 实际启用且满足回声基线 2.2× + VAD 0.80 连续 2 块时触发，触发后不回放缓存块；多段队列全部播完才开麦。
- **交互自然化二轮**：同传主操作改为底部居中 76dp 圆形麦克风（脉冲环、运行变红停止）；对话页去掉锁定芯片/独立开始按钮，两侧「说 X」胶囊即开始/停止，中间只留自动识别提示与翻转；检测到某侧说话时标题高亮「正在说…」；底部导航图标与文字对齐；底部控制三槽位对称。
- 测试：JVM 15/15；模拟器 e2e 14/14（v0.2.2 复跑）；APK arm64 `6caf6e7e…423cee6`、x86_64 `e6ea3c20…b68efb0`。

## 8. v0.3.0 增补（2027-01-01，双向自动检测修复 + 对话页按住说话）

- **语言对无先后**：说 A 自动译成 B、说 B 自动译成 A。短句（150–450 ms）也送 tinylid；LID 低置信、识别文本与语种脚本不符、或无文本时，把同一段缓冲音频用另一语种语言包重放并按脚本/长度择优；不再出现“中文能译英文、英文译不回中文”。
- **对话页按住说话（PTT）**：上下两块圆角屏（上=对方·B 可倒置，下=我·A）；每侧一个「按住说 X」按钮。按下只激活并录制本侧固定语言（另一侧变淡禁用，不联动）；松开立即识别→翻译→在对侧大字显示并朗读；Silero VAD 裁掉首尾静音；按下时立即停止上一段播报；最长 30 s。
- **样式**：圆角分屏卡片、激活侧主色描边/标签、实心按钮 + 波纹、状态圆点；亮/暗主题与倒置同步验证。
- **测试**：JVM 27/27（LanguageGate 11 + ScriptCheck 11 + Tokenizer 5）；模拟器 e2e 18/18（新增 en_zh_auto_switch、short_b_after_a、ptt_en_to_zh、ptt_zh_to_en）；APK arm64 `3b83c8ac…27dbd1a`、x86_64 `68dcb541…ac59f17`。

## 9. v0.3.1 增补（2027-01-01，语言误判修复：中文被译成英文包幻觉 → 目标语音仍是中文）

- **现场**：真实手机同传时，说中文后右侧译文气泡标签为中文、左侧源文是英文（如 "Where was also also machine c."），实际播报中文。根因：v0.3.0 的兜底在“主识别脚本合法但其实是错误语言包幻觉”时用**字符长度**择优；英文语言包对中文音频会输出更长的英文幻觉（实测覆盖率仅 0.29，中文包 0.83），于是中文被判成 en → 翻回 zh → 播报中文；且 gate 的 previousLang 被写成 en 后持续沿用。
- **修复**：新增 `core/LangArbiter`——无文本、脚本不符、**词时间覆盖率 <0.45** 或 LID 低置信时用另一语种包重放本句音频；先比脚本匹配，双方都匹配时只认**词时间覆盖率**（正确语言包词尾时间覆盖整句 ~0.7–0.95；错误语言包幻觉提前结束 ~0–0.3），覆盖率差 ≥0.15 才切换；**彻底移除字符长度比较**；判定后把最终语言回写 `gate.setPreviousLang`，避免错误语言粘滞。
- **测试**：JVM 36/36（新增 LangArbiter 9 项）；模拟器 e2e 20/20（新增 wrong_gate_zh_as_en / wrong_gate_en_as_zh：强制把中文交给英文包、把英文交给中文包，均被仲裁纠正回正确方向）；arm64 `98d98593…335dfe9f`、x86_64 `5472d96c…afdb2a54`。
