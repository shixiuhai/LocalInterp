# 架构设计

本文档说明 LocalInterp 0.5.0 的设计：音频如何在应用中流动，语种判断在哪里完成，三种模式有什么区别，以及线程和模型资源如何管理。

## 1. 系统总览

应用是一个 Android 进程，包含一个 `Activity`（`MainActivity`）和一个前台 `Service`（`InterpreterService`）。识别、翻译和合成都使用 APK 内置模型在本机完成。

```
AudioRecord（16 kHz，单声道，PCM16）
  → Silero VAD
  → LanguageGate
  → TinyASR 流式会话
  → LangArbiter（需要时用另一种语言包重放）
  → MtEngine（ONNX Runtime Java）
  → TtsEngine（sherpa-onnx，Piper VITS int8）
  → AudioTrack
```

三种模式共用同一条处理链路，区别在于源语言的确定方式和话语边界：

| 模式 | 源语言 | 话语边界 | 播放 |
|---|---|---|---|
| 同传收听 | 自动判断，只在当前语言对 A/B 中选择 | VAD、句末模型、静音时长和长度限制 | 半双工加回声保护；可选 AEC 门控的语音打断 |
| 面对面对话 | 由按下的按钮侧固定 | 按下开始采集，松开结束；VAD 裁剪首尾静音 | 合成和播放前麦克风已经关闭 |
| 文本 | 明确指定 A 到 B 或 B 到 A | 无 | 可选，在工作线程执行 |

## 2. 源码结构

| 路径 | 内容 |
|---|---|
| `app/src/main/java/com/shixiuhai/localinterp/MainActivity.java` | 界面构建、触摸处理、状态显示、语言选择、设置弹层、调试 WAV 弹窗、测试入口 |
| `app/src/main/java/com/shixiuhai/localinterp/Pipeline.java` | 采集、识别、翻译、合成、播放线程；`AsrStream`；半双工状态；取消逻辑；测试运行器 |
| `app/src/main/java/com/shixiuhai/localinterp/InterpreterService.java` | 前台服务，声明麦克风和媒体播放类型，通知中带停止操作 |
| `app/src/main/java/com/shixiuhai/localinterp/ModelStore.java` | 读取 `manifest.json`，计算语言对需要的文件，解压并校验大小和 SHA-256 |
| `core/` | `Langs`（语言注册与路由）、`LanguageGate`、`ScriptCheck`、`LangArbiter`、`Vad`、`Segment` |
| `asr/` | TinyASR JNI 封装、模型和会话加载、事件解析 |
| `mt/` | `MtEngine`（模型缓存、beam 搜索、中转、文本规范化）、`Tokenizer` |
| `tts/` | `TtsEngine`（每个音色一个 sherpa-onnx `OfflineTts`） |
| `audio/` | `AudioPlayer`（音频焦点、取消、完成回调）、`WavUtils` |
| `ui/` | 亮暗色主题、图形、字体和图标 |
| `native/tinyasr_jni.c` | TinyASR 和 tinylid 的 JNI 桥接 |
| `scripts/` | 第三方依赖下载、原生库构建、资源清单、模型转换、APK 构建 |
| `tests/` | JVM 单测、模拟器端到端测试、UI 测试、测试音频、翻译评测语料和评分脚本 |

## 3. 音频采集与人声检测

同传采集使用 `AudioRecord`，参数为 `VOICE_RECOGNITION`、16 kHz、单声道、PCM16，缓冲区不少于两秒。音频按 200 ms 一块处理，每块 3200 个样本。创建录音会话后尝试启用 `AcousticEchoCanceler`，设备是否支持记录在 `aecEnabled` 中。

`core/Vad` 通过 ONNX Runtime 运行 Silero VAD。每次推理输入 64 个样本的保留上下文加 512 个样本的新窗口，同时传入持久状态张量（`[2, 1, 128]`）和采样率标量。一个块的最大语音概率不低于 0.5 时视为语音。

采集队列容量为 64 块。消费速度跟不上时，新块直接丢弃，不阻塞音频线程。

## 4. 语种判断与仲裁

同传模式要在全局语言对的两个语言之间选择。判断分两步完成。

### 4.1 LanguageGate

会话空闲时，`LanguageGate` 缓存输入音频，同时收集 VAD 的语音判断。满足以下任一条件时触发判断：

- 已缓存至少 1.0 秒语音；
- 至少 150 ms 语音之后出现停顿；
- 已经过去 2.5 秒。

tinylid 只评估当前语言对的两个候选 A 和 B。某语言概率不低于 0.30，或者不低于 0.05 且另一候选低于它的 0.75 倍时，接受该语言。短话语（语音时长 150 至 450 ms）同样送进语种识别，但采用更严格的条件（概率至少 0.10，且保持 0.75 的比例）；否则回退到上一句语言或默认语言 A。回退、或者胜出概率低于 0.60 时，记录 `uncertain` 标记。

缓存的音频会一并送入第一个 TinyASR 会话，判断语种期间不会丢失开头语音。

### 4.2 流式会话与重放

`Pipeline.AsrStream` 管理 TinyASR 会话。TinyASR 发出 partial、commit、replace 和句末事件，流式对象维护已确认文本、临时文本和最新的词结束时间。满足以下任一条件时会话结束：

- 句末概率大于 0.5；
- 有文本后静音达到 0.9 秒（中文）或 1.2 秒（其他语言）；
- 已确认文本达到 120 个字符；
- 有文本且会话达到 8 秒；
- 3.5 秒内没有任何文本；
- 停止时刷新流。

每句话最多保留 15 秒音频。词时间覆盖率的定义是：最后一个词的结束时间除以整段话语的时长。正确识别的覆盖率通常在 0.7 至 0.95，错误语言包往往只识别出开头一点内容，覆盖率低于 0.3。

当首轮结果为空、脚本校验不通过、覆盖率低于 0.45，或者语种判断不确定时，把缓存的音频用另一种语言包重新建会话识别一次。随后由 `LangArbiter` 在两个结果中选择：

1. 一方为空，取另一方；
2. 只有一方符合预期文字脚本，取该方；
3. 双方都不符合脚本，取覆盖率较高的一方；
4. 双方都符合脚本，只有候选覆盖率比首选高出至少 0.15 时才切换。

最终选定的语言会写回门控，作为下一句的上一句语言。仲裁过程不使用文本长度。所有会话字段都在 `finally` 中复位，包括异常和刷新失败的情况。

`ScriptCheck` 定义各语言的预期文字：中文为汉字；日语为汉字和假名；俄语和乌克兰语为西里尔字母；乌兹别克语接受拉丁字母或西里尔字母；其余语言为拉丁字母。数字在任何脚本下都视为合法。

## 5. 半双工播放与语音打断

默认情况下，播放和识别不会同时进行。

- `AsrStream` 生成片段时，识别线程置 `muteMic`，清空采集队列，并把片段交给翻译和合成队列。
- `muteMic` 为真时，采集到的块直接丢弃。翻译队列里还有内容时麦克风保持关闭，播放结束后再保持 400 ms。
- 播放开始前会再次清空采集队列。

语音打断默认关闭，且要求回声消除可用。`maybeBargeIn` 在麦克风被静音、TTS 正在播放时使用独立的 VAD 实例。它跳过第一个块，维护回声能量的指数移动平均，只有连续两个 200 ms 块同时满足 VAD 不低于 0.80、RMS 不低于 `max(0.055, 基线 × 2.2)` 才触发。触发后停止播放、清空队列、增加 320 ms 保护时间，并且不会把缓存音频送回识别。

## 6. 取消与代际号

每个同传轮次有一个代际号 `listenTurnGen`，每轮按住说话有一个代际号 `pttGeneration`。开始新一轮或新回合时，对应的代际号递增。

`deliverSegment` 在识别后、翻译后、合成后、提交和播放前各检查一次代际号。被取消的轮次不会继续做模型计算，也不会更新界面或播放。`cancelCurrentTurn` 清空翻译队列，停止播放，经过 300 ms 保护后重新打开麦克风，同传会话本身保持运行。`AudioPlayer` 每次播放使用独立的取消令牌，完成回调在 `finally` 中执行，因此取消或异常时等待的线程都能被唤醒。

## 7. 按住说话

对话页分为上下两半：上半屏属于对方（语言 B），可以旋转 180°；下半屏属于自己（语言 A）。

按下某一侧按钮时调用 `startPushToTalk(srcLang)`：

- 停止正在运行的同传会话和当前播放；
- 递增 `pttGeneration`，把 `pttHolding` 置为真；
- 启动采集线程，每 100 ms 一块，设备支持时启用回声消除；
- 用 VAD 标记第一块和最后一块有声音的音频。

松开时调用 `finishPushToTalk()`。采集线程只保留有声区间；语音不足 100 ms 时提示没有听到声音，否则生成任务进入队列。单次录音最长 30 秒，超时自动结束。

按住说话只有一个工作线程处理任务。它使用 `ptt=true` 的 `AsrStream`，跳过语种门控和静音切句，然后走与同传相同的 `deliverSegment` 路径。源语言由按钮决定，识别不依赖语种识别结果。

交互细节：

- 手指移出按钮边界 18 dp 后进入取消预备状态，松开时调用 `cancelPushToTalk()`，不创建任务。
- 一轮任务处于识别、翻译、合成或播放阶段时，发起侧按钮变为取消按钮，点击调用 `cancelCurrentPtt()`。另一侧仍然可以按下开始新一轮，旧代际号随之失效。
- 按住和忙碌状态通过 `Listener.onPttState(holding, busy, lang)` 上报界面，只有当前一侧会高亮。

## 8. 输出顺序

`deliverSegment` 按以下顺序产生输出：

1. `Listener.onRecognized(src, text)`：说话侧显示识别原文。
2. 翻译。
3. `Listener.onTranslated(src, tgt, source, translation)`：另一侧显示译文。
4. 如果启用语音播报，进行合成。
5. 提交 `Segment` 到记录区，附带耗时和样本数。
6. 如果启用语音播报，开始播放。

同传和按住说话使用同一顺序，因此文字总是先于音频出现。

## 9. 机器翻译

### 9.1 路由

九种语言以英语为中心组成星形结构。每种非英语语言与英语之间都有双向专用模型，共 16 个方向：

`zh-en`、`en-zh`、`uz-en`、`en-uz`、`ja-en`、`en-ja`、`fr-en`、`en-fr`、`es-en`、`en-es`、`de-en`、`en-de`、`ru-en`、`en-ru`、`uk-en`、`en-uk`。

英语与另一种语言互译使用一个模型。两种非英语语言互译时执行 `src → en → tgt`，两段都使用专用模型。`Langs.mtDirections(a, b)` 返回当前语言对需要加载的方向，`MtEngine.retainForPair` 释放不再使用的方向。

### 9.2 解码

所有方向都使用宽度为 4 的 beam 搜索。导出的解码器 batch 固定为 1，因此每个 beam 单独调用一次解码器。分数按长度归一化。候选遇到 EOS 即完成；当完成候选达到 4 个且最优完成候选分数不低于最优活跃候选时停止搜索。重复 token 保护用于防止循环。编码输入截断为 128 个 token，输出最多生成 96 个 token。

### 9.3 文本规范化

- 所有英文源方向都会在分词前展开英文缩写。
- `en-ja`、`en-uz`、`uz-en` 使用短语表修正常用口语表达。短语表放在 `translateDirect` 内，因此经英语中转的第二段同样会命中。
- 输出清理会去掉包裹的引号，并合并重复的逗号分隔短语。

### 9.4 分词器

`mt/Tokenizer` 是纯 Java 实现的 Unigram 分词器，执行 NFKC 规范化、Metaspace 预处理和 Viterbi 切分，并读取 `tokenizer.json` 中标记为 `Precompiled` 的规范化器；旧版分词库无法解析这种格式。JVM 测试会对导出的词表检查 token ID。

## 10. 语音合成

`TtsEngine` 使用 sherpa-onnx 1.13.8 的 `OfflineTts`，每种语言一个 Piper VITS int8 音色。中文使用拼音词典和规则 FST（`phone.fst`、`date.fst`、`number.fst`）。其余八种语言使用内置的 `espeak-ng-data` 前端和 `tokens.txt`。文本按不超过 80 个字符分块，合成后的音频块之间加入约 83 ms 静音。输出为 22.05 kHz 单声道浮点 PCM。

日语音色在 sherpa-onnx 1.13.8 下走 espeak 前端，可懂度较差。翻译成日语的文本不受影响。

## 11. 模型打包与生命周期

`manifest.json` 第 2 版记录每个资源文件的输出路径、大小、SHA-256 和分组：

- `shared`：tinylid、Silero VAD、tinypar、espeak-ng-data；
- `asr:<pack>`：六个 TinyASR 语言包；
- `tts:<lang>`：九个音色及其支持文件；
- `mt:<direction>`：十六个翻译方向。

清单共 443 个文件，解压后 2,311.4 MiB。资源在 APK 中以不压缩方式存储。`ModelStore.ensureForPair` 只把当前语言对需要的分组解压到应用私有目录，先写临时文件，校验大小和 SHA-256 后再改名。已存在的文件按大小检查，损坏的文件删除后重新解压。

`Pipeline` 只保留当前语言对需要的识别包、合成音色和翻译方向。`ModelStore.planForPair` 可以在首次使用某个语言对之前给出解压体积。

## 12. 界面架构

界面全部由代码构建，不使用 XML 布局、AndroidX 或 Gradle。`ui/Ui` 根据系统夜间模式提供亮色和暗色两套颜色变量。`MainActivity` 构建顶部标题栏、全局语言对控件、三个模式面板和底部导航，并在主线程渲染管线状态。

页面结构、交互状态和无障碍描述的详细说明见 [ui.md](ui.md)。

## 13. 线程与生命周期

| 线程 | 职责 |
|---|---|
| `audio-capture` | 读取 `AudioRecord`，执行静音和回声保护，送入 VAD、语言门控或打断检测器 |
| `asr-worker` | 运行 `AsrStream` 并生成片段 |
| `mt-tts-worker` | 同传模式下负责翻译、合成、提交记录和播放 |
| `ptt-capture` | 每次按下按钮启动一个线程，负责录音和裁剪 |
| `ptt-worker` | 单个守护线程，按顺序处理按住说话任务 |
| `tts-player` | 每次播放启动一个线程，持有独立取消令牌 |
| `auto-*` | 由 `am start` 参数启动的确定性测试线程 |

共享标志均声明为 `volatile`：`running`、`stopRequested`、`muteMic`、`ttsPlaying`、`pttHolding`、`pttAbort`、`aecEnabled` 以及各代际号。队列使用有界的 `ArrayBlockingQueue`。停止管线时放入毒丸对象并等待线程退出。

`InterpreterService` 以前台服务运行，服务类型为麦克风和媒体播放。通知中的停止操作会向服务发送 `ACTION_STOP`。

## 14. 测试入口

`MainActivity` 接收 `am start` 传入的字符串参数，用于在没有麦克风的情况下执行确定性流程：

| 参数 | 功能 |
|---|---|
| `autotest=file` | 让 WAV 文件经过门控、识别、仲裁、翻译和合成，写出日志和输出 WAV |
| `autotest=ptt` | 让 WAV 文件走固定语言的按住说话路径 |
| `autotest=text` | 翻译文本并可选合成 |
| `autotest=tts` | 只合成原文 |
| `autotest=mteval` | 将评测语料翻译到全部 72 个语言对，写出 TSV |

`pairA`、`pairB`、`wav`、`src`、`text`、`lock`、`tts` 等参数用于选择输入。这些路径调用与交互界面相同的生产引擎，`tests/run_emulator_tests.sh` 使用它们完成端到端测试。
