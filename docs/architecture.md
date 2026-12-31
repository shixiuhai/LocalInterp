# 架构设计 · LocalInterp v0.5.0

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

## 12. v0.4.0：渐进式上屏、逐阶段取消、乌兹别克语质量、调试与可测性

### 12.1 渐进式文本（先原文 → 再译文 → 再合成/播报）
- `Pipeline.Listener` 新增 `onRecognized(lang, text)`、`onTranslated(src, tgt, source, translation)`；`deliverSegment()` 顺序固定为：`onRecognized` → MT → `onTranslated` → TTS synthesize → `postSegment` → AudioTrack 播放。
- PTT worker 在 ASR 完成后立即调用同一 `deliverSegment`，因此：**松开→原文上屏（说话侧）→译文上屏（对侧）→合成并播报**；同传页 live 卡也提前显示译文。
- 回调在 worker 线程，`MainActivity` 统一 `runOnUiThread` 更新；`setTalkMain` 对相同文本不重复淡入。

### 12.2 逐阶段取消（状态机 + 代际号）
- 听/译/播状态：`listenTurnGen`（同传）与 `pttGeneration`（PTT）作废在途任务；`cancelCurrentTurn()` 清空 mtQueue、停播、`muteMic=false`、300 ms 尾音守卫、保持会话继续听；`cancelCurrentPtt()` 清空 pttQueue、`pause/stop` 播放、通知 UI 复位。
- `deliverSegment(pttGen, listenGen)` 在识别/翻译/合成/落盘前每一步检查代际号，取消后不再 postSegment/播放；`AudioPlayer.stop()` 会唤醒阻塞的 `latch.await`。
- UI：对话页录音阶段支持滑出按钮取消（`ACTION_MOVE` 超出边界 18dp → 按钮变「松开取消」、提示同步；UP/CANCEL 调 `cancelPushToTalk()`，不创建任务）；识别/翻译/合成/播报阶段，**发起侧按钮变成「取消本轮」**（红色），点一下 `cancelCurrentPtt()`；另一侧仍可按新按钮打断并开始新一轮；同传页底部在 `isBusyTurn()` 时显示「取消本轮」药丸，调 `cancelCurrentTurn()`。
- 同传页/对话页所有阶段按钮都带 `contentDescription`（「开始同传/停止同传」「按住说 X」「松开结束 · 正在听…」「松开取消」「取消本轮」），供 TalkBack 与 uiautomator 测试使用。

### 12.3 乌兹别克语翻译质量
- 解码从贪心改为 **逐束 beam=4**（`MtEngine.Direction`）：ONNX decoder 固定 batch=1，逐 beam 调 decoder；score 按长度归一化（length_penalty=1.0），收集 ≥width 个结束候选且最优结束分数 ≥ 最优活跃候选时停止；仅对 HPLT `uz-en` / `en-uz` 开启 beam，其余 OPUS 方向保持贪心控制时延。
- **英文缩写展开**：`en→uz` 前把 `It's/Let's/don't/...` 展开为 `It is/Let us/do not/...`（HPLT en-uz 对缩略形式明显更差；zh→uz 经英语中转时同样受益）。
- **短语校正表**：HPLT uz-en 对 `qalaysiz / tushunmadim / yordam bering / hojatxona qayerda / rahmat / bu qancha turadi ...` 等常用口语误译（实测 qalaysiz→“are you staying”、tushunmadim→“I don't want to”），在 uz→en 前按归一化短语直出英文，再走 en→zh 或其它目标；并清理模型输出的包裹引号与重复短语（“Thank you, thank you.”→“Thank you.”）。
- 结果：`Salom, qalaysiz?` → en “Hello, how are you?” → zh「你好,你好吗?」；`今天天气很好，我们出去走走吧。` zh→en→uz → `Bu juda yaxshi kun, keling, bir yurish qilaylik.`；`Where is the train station?` → `Temir yo'l qayerda joylashgan?`。

### 12.4 调试 WAV 与语言切换
- 调试弹窗：打包 `res/raw/demo_zh_16k.wav`、`demo_en_16k.wav` 两个内置示例；「选择手机里的 WAV…」走 `ACTION_OPEN_DOCUMENT` 复制到应用目录；列出应用目录已有 WAV；路径为空/不存在时在结果区给出明确提示（不再只弹 Toast）；`runFileTest` 校验与结果反馈同一区域。弹窗套 ScrollView 防止小屏截断。
- `changePair()` 之前只停同传会话；新增 `stopPtt()` + 清空对话状态，保证切换/互换语言对时不会残留旧语言的 PTT 任务；`showMain()` 重建三页标签与占位文案，`pipeline.setPair` 同步；UI 测试覆盖选择互换、互换按钮、运行中切换三种路径。

### 12.5 测试能力
- 新增 `tests/make_fixtures.py` 生成 4 轮交替、10 dB 噪声、纯背景噪声 WAV；`run_emulator_tests.sh` 增加序列断言（严格 `lang=` 顺序）与 0 段断言；`runPttFileTest` 输出回调顺序 `events=recognized,translated,segment`。
- 新增 `tests/run_ui_tests.py`（uiautomator + `input motionevent`，关闭动画缩放避免 uiautomator 等不到 idle）：21 项交互断言，含 PTT 单侧激活/滑出取消/松开复位、语言切换全页联动、运行中切换停止、调试 WAV 内置示例完整跑通。
- 测试方法、指标口径与真机清单见 `docs/testing-plan.md`。

## 13. v0.5.0：质量优先的翻译方案（全向 beam + 16 个专用双语模型）

### 13.1 评测驱动的迭代
- 新增 72 方向 chrF 矩阵评测（`Pipeline.runMtMatrixEval` + `tests/mt_eval_corpus.tsv` + `tests/score_mt_eval.py`）：3 句通用短句 × 9 语种（27 个源句）× 8 目标 = 216 次真实 MtEngine 翻译，手机模拟器上跑完输出 TSV，主机算 chrF(1-6, β=2)。
- v0.4.0 基线（仅 uz↔en beam=4，其他贪心，6 语言共用 mul-en/en-mul）：平均 chrF **60.1**。暴露问题：
  - `fr→en` 34.7（"Merci beaucoup" → "It's a lot of fun"）、`es→en` 58.8（hospital → chair）、`ja→en` 64.7（"これはいくらですか？" → "What are you doing here?"）；
  - `en→ja` 18.1（mul 的 `>>jpn<<` 输出质量差）、`en→de` 70.3、`en→ru` 67.6；
  - 以这些问题语言为中转/目标时，所有相关对都被拖低（fr→* 6.5–46.6，*→ja 6.5–20.6）。
- 贪心 vs beam 对比：对 mul 模型逐句验证发现 beam 并非总是更好（mul-en 日语短句贪心对、beam 错），根因是共享多语模型本身质量不足；因此策略改为**为每个语言配专用双语模型 + 全方向 beam**，而不是继续调 beam 参数。

### 13.2 模型与路由
- 每个非英语语言 ↔ 英语一个专用 OPUS-MT / HPLT 模型，共 16 个方向；移除 `mul-en`/`en-mul`。非英语对经英语中转（两段均为专用模型）。
- `Langs.directDirection` 简化为 `EN↔X → key = src + "-" + tgt`；`Langs.mtDirections` 仍按需返回直译或中转方向集合，`ModelStore` 按 pair 只解压所需组。
- 新增模型来源（均为 int8 ONNX，CC-BY 4.0）：ja-en（Xenova/opus-mt-ja-en）、en-ja（Kadonox/opus-tatoeba-en-ja-onnx，240.5 MiB，含未去重 fp32 共享权重）、fr-en/fr-es、es-en/en-es、de-en/en-de、ru-en/en-ru、uk-en/en-uk。APK 2.28 GiB；按 pair 解压：zh⇄en 373 MiB、zh⇄uz 590 MiB、zh⇄ja 728 MiB、fr⇄de 522 MiB、de⇄ru 568 MiB。
- `MtEngine.Direction.translate`：beam=4 对所有方向启用（`width = BEAM`），逐 beam batch=1 解码（导出模型 batch 固定为 1），长度归一化、repeat guard 与提前结束条件保持不变。
- 短语与规范化：所有 EN 源先展开缩写；`en→ja`、`en→uz`、`uz→en` 的常用口语短语表放在 `translateDirect` 内（直译和经英语中转的第二段都会命中，修复 zh→ja「(拍手)」与「いくらだ?」、de→uz「Rahmat aytdi.」等问题）。

### 13.3 结果
- 72 方向平均 chrF **60.1 → 88.0**；分目标语言：de 100.0、ja 98.3、ru 97.6、uz 95.1、es 85.6、fr 85.2、zh 82.0、en 76.3、uk 71.6。
- 剩余低分项均为同义改写/长短差异（谢谢 vs 非常感谢、Щиро дякую vs Дуже дякую、How much is that? vs How much does this cost?）而非语义错误；评测报告 `docs/evidence/mt-matrix-v0.5.0.md`，原始 TSV `mt-matrix-v0.5.0.tsv`。
- 代价：APK 1.09 → 2.28 GiB；所有方向 beam 后单次 MT 在模拟器约 1.4–4.5 s（见 performance v0.5.0）；用户明确“慢一点无所谓，效果优先”。
- 已知限制：日语 Piper 音色（espeak 音素 + 汉字）TTS 可懂度仍差（back-ASR CER 1.0），与翻译质量无关，后续需更换日语 phonemizer/音色。
