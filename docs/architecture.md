# 架构设计 · LocalInterp v0.3.1

## 1. 总览

```
AudioRecord 16 kHz PCM16 (200 ms 块)
  → Silero VAD（64 样本上下文 + 512 样本窗，状态跨块）
  → LanguageGate（缓存 0.8–1.2 s 语音 → tinylid 在语言对 A/B 中二选一）
  → TinyASR 流式会话（按句重建；partial/commit/replace/eou）
  → MtEngine（ONNX Runtime Java：直译或经英语中转）
  → TtsEngine（sherpa-onnx 1.13.8 Piper VITS int8）
  → AudioTrack（半双工：播报期间 muteMic）
```

三种模式共用同一管线，只是 UI 与 `lockedLang` 不同：

| 模式 | 语言策略 | 说明 |
|---|---|---|
| 同传收听 | 始终 `auto`，候选 = 全局语言对 {A,B} | 说 A 译 B，说 B 译 A（双向自动） |
| 面对面对话 | `auto`（默认）或锁定 A/B | 上下两张译文卡片；上半屏可 180° 倒置；两侧「说 X」按钮可锁定一侧，再点「自动互译」恢复 |
| 朗读 / 文本 | 显式源语言（A→B 或 B→A） | 文本 → 翻译（可选）→ TTS → 保存 WAV；WAV 文件测试走 AsrStream 同样的流程 |

## 2. 关键类

| 类 | 职责 |
|---|---|
| `Pipeline` | 麦克风线程 / ASR 线程 / MT+TTS 线程；`AsrStream` 状态机；`runFileTest` / `runTextTest` 确定性测试入口；语言对与模型 retain |
| `core/Langs` | 9 语种注册表：显示名、tinylid 码、ASR 包/会话码、TTS 音色文件；`directDirection()` / `mtDirections()` 计算直译或经英语中转所需方向 |
| `core/LanguageGate` | 语言等待窗：语音/静音判定（注入 `Speech` 接口用 VAD；无 VAD 时退回固定 RMS）、LID 决策、短句/低置信度回退上一句、4 s 静音丢弃 |
| `core/Vad` | Silero VAD ONNX（ORT Java）；`input[1,576]`（64 上下文 + 512 新样本）、`state[2,1,128]`、`sr` 标量 int64；输出概率 ≥0.5 视为语音 |
| `asr/AsrEngine` + `TinyAsr` + `native/tinyasr_jni.c` | TinyASR/tinylid 懒加载：语言包按 `asrPack(lang)` 缓存（`en-ru-uk` 覆盖三语），`retain(a,b)` 释放不用的包；`newSession(lang)` 映射会话码（zh→zh-Hans、uz→uz-Latn） |
| `mt/MtEngine` | 方向缓存 `Map<dir, Direction>`；`translate(src,tgt)`：en 直连或经英语两跳；`en-mul` 按目标语言取 `>>xxx<<` 前缀；`retainForPair` |
| `tts/TtsEngine` | 每语言一个 `OfflineTts`；zh = pinyin lexicon + ruleFsts；其余 = espeak-ng-data；输出 float PCM 合并句间 83 ms 静音 |
| `ModelStore` | manifest v2 按 group 按需解压 + SHA-256；`isReadyForPair` / `ensureForPair` |
| `MainActivity` | 程序化 UI（无 XML/Gradle/AndroidX）：全局语言对卡片 + 三标签 + 底部控制栏；语言选择弹窗；面对面对话卡片；提取进度页 |
| `InterpreterService` | 前台服务（microphone + mediaPlayback），转发 mode/pairA/pairB/locked/tts |

## 3. 会话状态机（AsrStream）

- **空闲**：`session == 0`。
  - auto：`gate.add(chunk)` 缓冲并判语种；`ready` 后 `start(d.lang)` 并把缓存的 LID 音频喂入 ASR。
  - 锁定 A/B（面对面手动）：VAD 判定到语音才开始会话，避免静音反复开会话。
- **会话中**：每 200 ms 块先过 VAD（同时喂给 gate 的 speech 接口）判断静音；音频按 `chunkSamples`（zh 640 ms，其余 320 ms）喂 TinyASR。
  - 结束条件：EOU p>0.5 / 静音达到 `pauseLimitSamples`（zh 0.9 s，其余 1.2 s，且已有文本）/ committed ≥120 字 / 会话 ≥8 s 且有文本 / 停止 flush。
  - **无文本看守**：会话 3.5 s 内没有任何 committed/partial/replaced 文本 → `abortSession()` 释放会话、清空 gate、清 UI 草稿，重新监听（修复噪声触发错误语种会话后卡死）。
  - `finishAndEmit()` / `abortSession()` 都在 `try/finally` 中复位 `session/committed/partial/replaced/lang/feedLen/gate`；发送剩余缓冲/`finish` 抛异常也会复位。
- **语言判定**：tinylid 概率在候选 {A,B} 中取最大；≥0.30 直接判定；否则若 ≥0.05 且 ≥ 另一候选 1.33 倍也判定（二选一场景，日语等 79 语种摊薄概率时有效）；否则等到停顿/超时回退 `previousLang` 或默认 A。

## 4. 音频与半双工

- `AudioRecord(VOICE_RECOGNITION, 16 kHz, mono, PCM16)`，3200 样本/块（200 ms）；队列容量 64（约 12.8 s）。
- 播报：`processPending` 先 MT（可能经英语两跳，首次加载方向 1–2 s），再 TTS，再 `muteMic=true` 并 `player.play`；`latch.await(duration+3s)`，**`finally` 复位 `muteMic`**。
- `AudioPlayer`：每次播放独立 `Playback{cancelled, thread, track}`，可被 `stop()` 取消；`finally` 中总是调用 `onDone` 释放等待线程，避免卡死/旧回调错乱。
- 麦克风线程在 `muteMic` 期间丢弃采集块；播报结束后下一块立即恢复监听。

## 5. 模型加载与存储

- APK `assets/models/` 存全部模型（Stored），`manifest.json` v2 每个文件带 `group`：
  `shared`（tinylid/vad/tinypar/espeak-ng-data）、`asr:<pack>`、`tts:<lang>`、`mt:<dir>`。
- `ModelStore.groupsForPair(a,b)` = shared + 两语言的 asr pack + 两语言的 tts + `Langs.mtDirections(a,b)`；首次或切换语言对时只解压缺失文件（按 size 判断已存在，跳过重复 SHA 校验以加快启动；新解压文件做 SHA-256 校验）。
- 运行时 `Pipeline.startMic` / `runFileTest` 调 `asr.retain(a,b)`、`mt.retainForPair(a,b)`、`tts.retain({a,b})`，避免历史语言对模型常驻内存。

## 6. 翻译路由

- `zh↔en`：专用 OPUS-MT（`zh-en` / `en-zh`，en→zh 前缀 `>>cmn_Hans<<`）。
- `uz↔en`：HPLT Marian 转 ONNX int8（无前缀；decoder lm_head 与共享 embedding 去重）。
- 其他语种 ↔ en：`mul-en`（xx→en，无前缀）/ `en-mul`（en→xx，前缀 `>>rus<<`、`>>ukr<<`、`>>jpn<<`、`>>spa<<`、`>>fra<<`、`>>deu<<`、`>>cmn_Hans<<`、`>>uzb_Latn<<`）。
- 两个非英语语种：`src→en→tgt` 两跳，例如 zh→uz = zh-en + en-uz，ru→zh = mul-en + zh-en。
- 解码：greedy，`max_new = min(96, max(24, len*3+4))`，屏蔽 pad、eos 停、连续 3 个相同 token 停；编码截断 128。

## 7. UI 结构

- 顶部：标题 + 「设置」按钮（选择语言 A/B、交换、关于）。
- 全局语言对卡片：A / ⇄ / B 两个大卡片（点按更换，9 语种列表），下方一行说明；所有模式共享，SharedPreferences 持久化（`pairA`/`pairB`，默认 `zh`/`en`，乌兹别克语可选）。
- 标签：同传收听 / 面对面对话 / 朗读·文本。
- 同传收听：实时卡片（方向徽标、原文、译文）+ 对话记录 + 底部固定控制栏（状态、开始/停止、语音播报开关）。
- 面对面对话：自动/锁定 A/锁定 B 芯片、上半屏倒置开关、实时识别行、上下两张双向译文卡片（各带「说 X」按钮）。
- 朗读 / 文本：A→B / B→A 方向芯片、输入框、翻译并朗读 / 仅朗读、语音说明卡、调试 WAV 文件测试卡。

## 8. v0.2.1 更新：UI 结构与语音打断

### 8.1 UI（`MainActivity` + `ui/Ui`）
- `Ui.init(context)` 按系统 night mode 切换亮/暗 token（`BG/SURFACE/SURFACE_2/TEXT/MUTED/ACCENT/ACCENT_SOFT/...`）；状态栏/导航栏图标随主题切换。
- 骨架：顶部标题（随 Tab）+ 设置图标 → 全局语言对胶囊（`中文 ⌄ ⇄ English ⌄`）→ 内容区（同传/对话/文本）→ 底部三 Tab 导航（图标 + 标签 + 选中胶囊）。默认 中文 ⇄ English；9 语种由底部弹层选择。
- 同传：空状态 → 实时卡（partial 时显示，译文占位）→ 句末收起为聊天气泡（左原文、右译文）；底部悬浮主按钮 + 播报图标按钮。
- 对话：上下两块全宽面板（上 SURFACE / 下 SURFACE_2），中间控制带（自动互译/锁定 A/锁定 B + 翻转 + 开始停止）；上半屏可 180° 旋转；每侧「说 X」胶囊可锁定该侧。
- 文本：A→B / B→A 胶囊、大输入卡、翻译并朗读/仅朗读、译文卡；调试 WAV 移入设置弹层。
- 弹层：自绘 `Dialog` 底部 Bottom Sheet（圆角顶部、拖动条、Ripple 行）；替代系统 AlertDialog 列表。

### 8.2 语音打断 / AEC / AudioFocus
- `AudioRecord`（16 kHz, VOICE_RECOGNITION）启动后尝试 `AcousticEchoCanceler.create(sessionId)` 并启用（`aecEnabled`）。
- `Pipeline.processPending` 播报前置 `bargeReset=true` 与 `muteMic=true`；`audioLoop` 在 `muteMic` 期间不再直接丢弃：`maybeBargeIn(chunk)` 用独立 `Vad`（`bargeVad`）累计概率：
  - 跳过前 1 块（200 ms）让回声路径稳定；
  - `aecEnabled`：阈值 0.80、连续 2 块（400 ms）；否则阈值 0.93、连续 3 块（600 ms）；
  - 触发：`muteMic=false` → `player.stop()`（AudioPlayer 取消令牌 → worker finally 回调 `onDone` → latch 释放）→ 把缓存的打断块 offer 进 `audioQueue` 继续 ASR → 状态「已打断播报，继续听…」。
- `AudioPlayer` 请求 `AudioFocusRequest(GAIN_TRANSIENT_MAY_DUCK)`；焦点丢失/暂时丢失即 `stop()`；播放线程 finally 释放焦点并回调 `onDone`。
- `InterpreterService` 通知增加「停止」`Notification.Action`（`PendingIntent.getService(ACTION_STOP)`）。

## 9. v0.2.2：半双工防自环与交互二轮

- **半双工状态**：`AsrStream` 产出 segment 后 `asrLoop` 立即 `muteMic=true` 并 `audioQueue.clear()`；`processPending` 在翻译→合成→播报期间保持静音；播报前再次清空队列与 `bargeReset`；播报结束/异常在 `finally` 设置 `echoGuardUntilMs = now + 400 ms`；`muteMic = !mtQueue.isEmpty()` 保证多段队列全部播完才放开麦克风（`stop()` 强制复位）。
- `audioLoop`：`muteMic` 期间只有 `ttsPlaying==true` 才调用 `maybeBargeIn`，其余丢弃；`echoGuardUntilMs` 内丢弃采集块；之后才入 ASR 队列。
- `maybeBargeIn`：需 `bargeInEnabled && aecEnabled && bargeVad != null`；首块预热；基线 `echoRms` EMA(0.85/0.15)；连续 2 块满足 `VAD ≥0.80` 且 `RMS ≥ max(0.055, echoRms*2.2)` 才触发；触发后停止播放、清空队列、不回放、320 ms 守卫。
- UI：`buildListenPanel` 底部 `FrameLayout` 三槽（播报图标 / 76dp 圆形麦克风 + `ValueAnimator` 脉冲环 / 对称占位），`startBtn` 为 FrameLayout；`buildTalkPanel` 中间仅自动识别标签 + 翻转按钮，两侧 `micPill()` 由 `styleTalkMic()` 统一切换「说 X / 停止对话」；`updatePulse()` 管理动画；导航标签 `WRAP_CONTENT + Gravity.CENTER` 修复对齐。

## 10. v0.3.0：双向自动检测校验 + 按住说话（PTT）

### 10.1 自动双向识别
- `LanguageGate`：最短 150–450 ms 的短句不再直接回退上一句，改为调用 tinylid；强信号（≥0.10 且第二候选 <0.75×）直接判定，否则回退。
- `AsrStream` 记录当前句缓冲音频（≤15 s）和 gate 决策是否低置信。`finishAndEmit()` 结束时：
  - 文本空、脚本不符（`ScriptCheck.matches(lang, text)` 为假，如 zh 包出拉丁文本或 en 包出汉字）或低置信（reason=fallback 或 prob<0.60）时，用另一语种包对缓冲音频 `transcribeFresh()`；
  - 空文本 / 脚本不符且另一语种匹配 → 采用另一语种结果；两者都匹配时在低置信下按长度（≥1.2×）择优；
  - 无文本 watchdog（3.5 s）改为调用 `finishAndEmit()`，从而先尝试另一语种再决定是否放弃，不再直接丢句。
- 脚本规则见 `core/ScriptCheck`（zh 汉字、ja 汉字/假名、ru/uk 西里尔、uz 拉丁/西里尔、其余拉丁；纯数字视为匹配）。

### 10.2 PTT
- `Pipeline` 新增：`startPushToTalk(srcLang)`、`finishPushToTalk()`、`stopPtt()`、`isPttHolding()/isPttBusy()/getPttLang()`；`Listener.onPttState(holding,busy,lang)`。
- 采集线程 `ptt-capture`：按侧语言创建 AudioRecord(+AEC)，100 ms 块；Silero VAD 标记首/末语音块并 trim；松开（`pttHolding=false`）后把裁剪音频与 `PttJob` 入队；≥100 ms 语音才提交，否则提示没听到声音。
- 工作线程 `ptt-worker`（单线程守护）：`AsrStream(..., ptt=true)` 跳过语言门控与静音切句，直接 push 裁剪音频后 flush；随后复用 `deliverSegment()`（翻译→合成→先 postSegment 再播放→保存 WAV→回声守卫）。
- `deliverSegment` 抽出后监听模式与 PTT 共用；投递 Segment 提前到播放前，文字更跟手。
- `stop()`/`startPushToTalk`/`startMic` 通过 `pttGeneration` 取消在途任务；按下新按钮立即 `player.stop()`。

### 10.3 对话 UI
- `buildTalkPanel` 两块 `roundStroke` 圆角卡片（上=对方 pairB、下=我 pairA）+ 中间提示/翻转栏；每侧 `talkHoldButton` 用 `OnTouchListener`：DOWN→`startPushToTalk(侧语言)`，UP/CANCEL→`finishPushToTalk()`。
- `onPttState`/本地状态 `talkHoldingSide/talkBusySide` 驱动 `refreshTalkUi()`：仅激活侧卡片描边、圆点、标签与按钮高亮，另一侧 `alpha=0.38` 且 `enabled=false`；彻底消除两侧同时点亮。
- `onSegment`：按源语言把原文放在说话侧、译文放在对侧，主文字淡入，标题/caption 更新（原文 · X / 译文 · 来自 X）。`FLAG_KEEP_SCREEN_ON` 仅对话页开启。

## 11. v0.3.1：ScriptCheck + 词时间覆盖率仲裁（LangArbiter）

- **v0.3.0 误判链**：语言门控低置信/错误 → 用错语言包；英文包对中文音频会给出短英文幻觉（实测 "Can show that yesterday…" 覆盖率 0.29，而中文包 0.83）；旧兜底在两者脚本都合法时比较字符长度，英文幻觉更长 → 误选 en → 翻译 en→zh → 播报中文；`decide()` 又把 previousLang 写成 en，后续持续误判。
- **仲裁**：`AsrStream` 记录本句 `lastWordEnd`（所有 commit/partial 词的最大 end 秒）与缓冲音频总时长，覆盖率 = lastWordEnd / duration。`finishAndEmit()` 在 `mismatch || coverage<0.45 || wasUncertain` 时调用 `transcribeFresh(altLang)`（返回文本 + 覆盖率），交给 `LangArbiter.choose(primary, alt)`：
  1. 一方空文本 → 另一方；双方空 → 无输出；
  2. 仅一方脚本匹配 → 取匹配方；
  3. 双方都不匹配 → 覆盖率大者；
  4. 双方都匹配 → 仅当 alt 覆盖率 ≥ primary + 0.15 时切换，否则保留门控初选。
- 仲裁后 `gate.setPreviousLang(langOut)` 纠正粘滞的上一句语言；`flush()` 补记 gate 强制音频，避免尾部只有 force 时无缓冲可重放。
- **测试钩子**：`lock` 参数原本只锁语言不重试，现在同样走仲裁；模拟器新增 wrong_gate_zh_as_en（中文音频强制 en 包）与 wrong_gate_en_as_zh（英文音频强制 zh 包）回归，均纠正回正确方向并输出正确翻译。
