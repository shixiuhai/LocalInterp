# 产品需求

版本 0.5.0（versionCode 8）

本文档是 LocalInterp 的产品规格和需求追溯表。每条功能需求给出行为要求、实现位置和验证方式。

## 1. 适用范围

LocalInterp 是运行在 Android 上的离线语音同传应用。全部模型内置在 APK 中，应用不声明网络权限。

- 语言（9 种）：中文（`zh`）、英语（`en`）、乌兹别克语（`uz`）、俄语（`ru`）、乌克兰语（`uk`）、日语（`ja`）、西班牙语（`es`）、法语（`fr`）、德语（`de`）。
- 一组全局有序语言对 A 和 B，由三种模式共用；默认 `zh` 和 `en`；保存在 `SharedPreferences` 中。
- 三种模式：同传收听、面对面对话、文本翻译与朗读。
- 语音识别、机器翻译和语音合成全部在本机完成，模型按语言对解压。

## 2. 功能需求

### FR-01 语言对选择与持久化

需求：用户可以为 A 和 B 选择九种语言中的任意两种，可以对调 A 和 B；选择对所有模式生效，并在应用重启后保留。

实现：`core/Langs` 定义语言顺序、显示名、语种识别代码、识别会话和合成音色。`MainActivity.showLanguagePicker`、`changePair`、`refreshPairUi` 更新界面；`Pipeline.setPair` 更新引擎；语言对保存为 `pairA` 和 `pairB`。

验证：UI 测试覆盖九种语言列表、按名称选择、通过选择器交换、顶部交换按钮，以及对话页按钮文字随语言对更新。

### FR-02 双向自动语种识别

需求：同传模式下，说 A 自动翻译成 B，说 B 自动翻译成 A，不需要手动切换方向。短句和第一轮判断错误都要能纠正。

实现：`LanguageGate` 缓存语音，用 tinylid 在当前语言对的两个候选中判断。`Pipeline.AsrStream` 最多保留 15 秒当前话语音频和词结束时间。识别结果为空、脚本不匹配、词时间覆盖率低于 0.45 或语种判断不确定时，用另一种语言的识别包重跑同一段音频，再由 `core/LangArbiter` 按脚本匹配和覆盖率选择结果。纠正后的语言写回门控作为上一句语言。`core/ScriptCheck` 定义各语言应使用的文字脚本。

验证：JVM 测试 `LanguageGateTest`（11 项）、`ScriptCheckTest`（11 项）、`LangArbiterTest`（9 项）。模拟器测试覆盖中译英、英译中、中英混合双句的两种顺序、四轮交替、中文后的短英文，以及两个方向强制写错语种。

### FR-03 面对面对话按住说话

需求：按住对话页某一侧按钮时，按该侧固定语言录音；松开后停止录音并完成识别、翻译、显示和合成。按下一侧不能激活或高亮另一侧。

实现：`Pipeline.startPushToTalk`、`finishPushToTalk`、`pttCaptureLoop`、`pttWorkerLoop`；`AsrStream` 在 `ptt=true` 时跳过语种门控。`MainActivity.buildTalkPanel`、`talkHoldButton`、`refreshTalkUi` 处理单侧触摸状态；`Listener.onPttState` 上报按住和忙碌状态。

验证：模拟器测试覆盖按住说话路径下的英译中、中译英、中译乌兹别克语、乌兹别克语译中，并检查事件顺序。UI 测试分别按住两侧，确认只有被按的一侧激活，另一侧禁用。

### FR-04 文本翻译与朗读

需求：选择 A 到 B 或 B 到 A，输入文本后可以翻译并朗读，也可以只朗读。测试路径会把合成音频保存为 WAV 文件。

实现：`Pipeline.runTextTest`、`MtEngine.translate`、`TtsEngine.synthesize`、`MainActivity.runRead`、`audio/WavUtils`。

验证：模拟器测试覆盖九种语言适用的双向文本翻译用例。

### FR-05 渐进式显示

需求：先显示识别原文，再显示译文，最后才开始合成和播放。用户不必等到音频生成后才看到文字。

实现：`Pipeline.Listener.onRecognized` 和 `onTranslated`；`Pipeline.deliverSegment` 的顺序为识别、翻译、译文回调、合成、提交记录、播放。`MainActivity` 按回调更新对应一侧。

验证：按住说话模拟器测试断言回调顺序为 `recognized,translated,segment`；UI 测试在同一组回调上检查状态。

### FR-06 各阶段取消

需求：录音时滑出按钮可以取消；识别、翻译、合成或播放阶段可以取消本轮；同传模式下可以取消当前轮而不结束会话。被取消的内容不显示也不播放。

实现：`Pipeline.cancelPushToTalk` 终止录音并且不创建任务。`cancelCurrentPtt` 递增 `pttGeneration`，清空队列并停止播放。`cancelCurrentTurn` 递增 `listenTurnGen`，清空翻译队列，恢复监听并加 300 ms 保护。`deliverSegment` 在翻译、合成、提交和播放前检查代际号。`MainActivity` 实现 18 dp 滑出阈值、忙碌侧取消按钮和同传取消药丸。

验证：UI 测试验证滑出取消和状态复位。代际号检查由管线路径覆盖；仓库目前没有针对合成开始后取消的单独模拟器用例。

### FR-07 运行中切换语言对

需求：从顶部修改或交换语言对时，所有标签页同步更新，并停止正在运行的同传或按住说话任务。

实现：`MainActivity.changePair` 停止同传会话，调用 `pipeline.stopPtt`，清空对话状态，保存语言对，调用 `pipeline.setPair`，然后重建面板。

验证：UI 测试覆盖通过选择器交换、用按钮换回、选择乌兹别克语，以及同传运行中切换语言对。

### FR-08 调试 WAV 测试

需求：调试 WAV 测试必须始终有可用的输入来源，包括内置示例、系统文件选择、应用目录中已有的文件，并在出错时给出明确提示。

实现：`res/raw/demo_zh_16k.wav` 和 `demo_en_16k.wav`；`MainActivity.showDebugDialog`、`loadDemoWav`、`onActivityResult`（`ACTION_OPEN_DOCUMENT`）、`runFileTest` 校验和结果区提示。

验证：UI 测试打开调试弹窗，载入内置中文示例，运行文件测试并确认输出包含 `segments=1`，不出现找不到文件的提示。

### FR-09 人声检测与切句

需求：在背景噪声下仍能检测人声，纯噪声不产生片段，话语能可靠结束。

实现：`core/Vad` 通过 ONNX Runtime 运行 Silero VAD，使用规定的上下文和状态张量。`LanguageGate` 使用 VAD 结果。`AsrStream` 的结束条件包括 EOU 概率大于 0.5、静音达到 0.9 秒（中文）或 1.2 秒（其他语言）、已识别 120 个字符、有文本且达到 8 秒，以及 3.5 秒没有文本时进入重试路径。

验证：模拟器测试覆盖带背景噪声的双句音频、10 dB 噪声下的中文和英文音频，以及五秒纯噪声音频必须输出零片段。

### FR-10 半双工播放与回声控制

需求：应用不能把自己播放的语音重新识别进来。只有设备支持回声消除时才允许语音打断。

实现：`Pipeline.audioLoop` 和 `asrLoop` 管理 `muteMic`，在片段生成和播放前清空采集队列，播放结束后加 400 ms 回声保护，翻译队列未清空时保持麦克风关闭。语音打断要求同时满足 `bargeInEnabled`、`aecEnabled` 和独立 VAD 可用；需要连续两个 200 ms 块 VAD 不低于 0.80，且 RMS 高于 `max(0.055, 回声基线 × 2.2)`；触发后不回放已缓存音频。

验证：模拟器回归覆盖同传和多片段连续播放。真实回声消除、回声和打断效果依赖设备音频栈，需要在目标硬件上验证。

### FR-11 播放焦点与后台服务

需求：播放响应音频焦点变化，所有路径都要回调完成事件；会话可以在前台持续运行，并提供停止操作。

实现：`audio/AudioPlayer` 请求 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`，焦点丢失时停止播放，每次播放使用独立取消令牌，并在 `finally` 中调用 `onDone`。`InterpreterService` 作为前台服务运行，通知中带停止操作。

验证：构建和模拟器测试；同传 UI 测试观察服务的启动和停止。音频焦点竞争需要带其他音频设备的真机验证。

### FR-12 模型按需解压与内存释放

需求：只解压并保留当前语言对需要的模型。

实现：`manifest.json` 第 2 版将文件分为 `shared`、`asr:<pack>`、`tts:<lang>`、`mt:<direction>`。`ModelStore.ensureForPair` 解压缺失文件并校验大小和 SHA-256。`Pipeline` 调用 `asr.retain`、`mt.retainForPair`、`tts.retain`。

验证：资源清单检查结果为 443 个文件、2,311.4 MiB。模拟器测试覆盖 zh/en、zh/uz、en/uz、en/ru、en/ja、en/de、en/es、en/fr 等多组语言对切换。内存测量结果为 zh/en 989 MB PSS、zh/ja 1,263 MB。

### FR-13 任意两种语言之间的翻译质量

需求：九种语言中任意两种都能得到可用的翻译结果。为了质量可以接受更慢的推理速度。

实现：围绕英语配置 16 个专用双语模型。非英语语言之间经英语中转，两段都使用专用模型。`MtEngine` 所有方向使用 beam 宽度 4 和长度归一化评分，展开英文缩写，为 en-ja、en-uz、uz-en 应用口语短语校正，并清理模型输出中的包裹引号和重复短语。

验证：使用 27 句语料（九种语言各 3 句）评测 72 个语言方向，以 chrF 评分。平均分 88.0，之前使用共享模型和贪心解码时为 60.1。各目标语言平均分：德语 100.0、日语 98.3、俄语 97.6、乌兹别克语 95.1、西班牙语 85.6、法语 85.2、中文 82.0、英语 76.3、乌克兰语 71.6。

### FR-14 界面与无障碍

需求：亮色和暗色主题下界面一致，文字清晰，可操作控件带无障碍描述。

实现：`MainActivity` 和 `ui/Ui` 使用程序化视图；底部导航切换三种模式；同传页使用带脉冲环的圆形麦克风；对话页使用上下分屏；设置和语言选择使用底部弹层；使用矢量图标和点击波纹；可操作控件设置 `contentDescription`；主题跟随系统夜间模式。

验证：UI 测试通过无障碍描述定位控件并检查状态切换。亮色和暗色主题截图位于 `docs/screenshots/`。

### FR-15 可复现构建与打包

需求：不依赖 Gradle 也能构建应用，并输出对齐、签名的 arm64 和 x86_64 APK。

实现：`scripts/build_apk.sh` 依次调用 `aapt2`、`javac`、`d8`、以存储方式打包资源、`zipalign -P 16`、`apksigner` v1/v2/v3。`scripts/build_native.sh` 构建 JNI 库；`scripts/prepare_assets.py` 生成资源清单和 manifest。

验证：两个 ABI 都能完成构建；`zipalign -c -P 16` 和 `apksigner verify` 通过。

## 3. 非功能需求

| 方面 | 要求 | 实现方式 |
|---|---|---|
| 离线运行 | 不申请网络权限，不发起网络请求 | 清单权限：`RECORD_AUDIO`、`POST_NOTIFICATIONS`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MICROPHONE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK`、`WAKE_LOCK` |
| 模型完整性 | 能发现截断或损坏的解压文件 | `ModelStore` 校验大小和 SHA-256；失败文件删除并重新解压 |
| 可靠性 | 线程不卡死，播放状态不错乱 | 在 `finally` 中复位状态；有界队列满时丢弃新块而不是阻塞；`AudioPlayer.onDone` 必定回调 |
| 兼容性 | 支持 Android 8.0 及以上，目标 API 34 | `minSdkVersion 26`，`targetSdkVersion 34`；提供 arm64-v8a 和 x86_64 |
| 体积 | 一个 APK 包含全部语言 | APK 2.28 GiB；模型 2,311.4 MiB；每个语言对解压 349 至 728 MiB |
| 时延 | 在目标硬件上满足对话使用 | x86_64 Android 13 模拟器实测：翻译中位 2.59 秒，合成中位 4.04 秒，句末到就绪中位 8.57 秒 |
| 内存 | 能在 8 GB 内存手机中运行 | 模拟器实测 PSS：zh/en 989 MB，zh/ja 1,263 MB |

## 4. 实现位置

| 模块 | 主要文件 |
|---|---|
| 音频采集与回声控制 | `Pipeline.java`、`audio/AudioPlayer.java`、`core/Vad.java` |
| 语种门控与仲裁 | `core/LanguageGate.java`、`core/ScriptCheck.java`、`core/LangArbiter.java` |
| 流式语音识别 | `Pipeline.java`、`asr/*`、`native/tinyasr_jni.c` |
| 机器翻译 | `mt/MtEngine.java`、`mt/Tokenizer.java`、`core/Langs.java` |
| 语音合成 | `tts/TtsEngine.java` |
| 按住说话 | `Pipeline.java`、`MainActivity.java` |
| 取消逻辑 | `Pipeline.java`、`audio/AudioPlayer.java`、`MainActivity.java` |
| 模型打包 | `ModelStore.java`、`scripts/prepare_assets.py` |
| 界面 | `MainActivity.java`、`ui/Ui.java`、`res/drawable/*` |
| 后台运行 | `InterpreterService.java` |
| 测试 | `tests/run_unit_tests.sh`、`tests/run_emulator_tests.sh`、`tests/run_ui_tests.py`、`tests/tts_roundtrip.py`、`tests/make_fixtures.py`、`tests/score_mt_eval.py` |

## 5. 已知约束

- 回声消除、回声抑制和语音打断依赖设备音频硬件，本仓库未在实体手机上验证。
- 日语 TTS 音色受 espeak 前端影响，回识别准确率很低；翻译文本不受影响。
- 翻译解码器没有使用 KV cache，每个 beam 的每一步都要重新运行解码器。这是 0.5.0 为翻译质量接受的时延代价。
- 乌兹别克语长句翻译质量受 HPLT 模型能力限制，常用口语句式通过显式短语表修正。
