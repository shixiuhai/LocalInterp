# LocalInterp

Android 离线语音同传应用。九种语言全部内置在 APK 中，语音识别、翻译和语音合成都在本机完成，应用不申请网络权限。

`AudioRecord 16 kHz → Silero VAD → LanguageGate → TinyASR → OPUS-MT / HPLT ONNX → Piper TTS → AudioTrack`

## 功能

- 九种语言：中文、English、Oʻzbekcha（乌兹别克语）、Русский、Українська、日本語、Español、Français、Deutsch。
- 三种模式：同传收听、面对面对话、文本翻译与朗读。
- 同传双向自动识别：说 A 自动译成 B，说 B 自动译成 A。第一轮语种判断出错时，用脚本校验和词时间覆盖率做第二轮仲裁。
- 任意两种语言互译：围绕英语配置 16 个专用双语 ONNX 模型，统一使用宽度为 4 的 beam 搜索；非英语语言之间经英语中转，两段都使用专用模型。72 个翻译方向的 chrF 平均分为 88.0。
- 半双工音频：翻译、合成、播放期间以及播放结束后 400 ms 内，麦克风输入不进入识别。只有设备启用了回声消除（AEC）时才开放语音打断。
- 渐进式输出：先显示识别原文，再显示译文，随后才开始合成与播放；每个阶段都可以取消。
- 模型按需解压：只解压当前语言对需要的模型，切换语言对时释放不用的模型。
- 支持亮色和暗色主题，所有可操作控件都带无障碍描述。

## 界面截图

| 同传 | 同传运行中 | 面对面对话 | 按住说话 | 松开后结果 | 文本 |
|---|---|---|---|---|---|
| ![同传](docs/screenshots/main_listen.png) | ![同传运行中](docs/screenshots/main_listen_running.png) | ![面对面对话](docs/screenshots/main_talk.png) | ![按住说话](docs/screenshots/main_talk_holding.png) | ![松开后结果](docs/screenshots/main_talk_result.png) | ![文本](docs/screenshots/main_read.png) |

| 暗色同传 | 暗色对话 | 对话倒置 | 语言选择 | 设置 |
|---|---|---|---|---|
| ![暗色同传](docs/screenshots/main_listen_dark.png) | ![暗色对话](docs/screenshots/main_talk_dark.png) | ![对话倒置](docs/screenshots/talk_flip_dark.png) | ![语言选择](docs/screenshots/language_picker.png) | ![设置](docs/screenshots/settings_sheet.png) |

## 下载

0.5.0 版本的 arm64-v8a APK 发布在 [GitHub Releases 页面](https://github.com/shixiuhai/LocalInterp/releases/latest)。

- 系统要求：Android 8.0 及以上，arm64-v8a。
- APK 大小：2,449,723,616 字节（2.28 GiB）。
- SHA-256：`6a7f41d635ca6d1101d1ced3f63f44fa6721c9734fd037e476f7eb3c98a664bf`。
- 首次安装建议预留约 4 GB 空间：APK 本身加上首个语言对解压出的 349 至 728 MiB 模型。其他语言对的模型在首次使用时解压。

GitHub 单个发布附件上限为 2 GiB，因此 APK 分成两段发布：

```bash
cat localinterp-0.5.0-arm64-v8a.apk.part1 localinterp-0.5.0-arm64-v8a.apk.part2 > localinterp-0.5.0-arm64-v8a.apk
sha256sum localinterp-0.5.0-arm64-v8a.apk
# 6a7f41d635ca6d1101d1ced3f63f44fa6721c9734fd037e476f7eb3c98a664bf
```

## 快速开始

1. 在顶部语言对栏选择两种语言。默认是中文和 English，九种语言都能从底部弹层选择；中间的交换按钮用于对调 A 和 B。语言对由三种模式共用，并会保存到本地。
2. **同传**：点击底部圆形麦克风开始。说话时任选语言对中的一种，应用自动判断语种，翻译并朗读另一种语言。结果以原文和译文气泡显示。点击「取消本轮」只结束当前这一轮，会话继续监听。设备支持回声消除时，播放期间说话可以打断播报。
3. **面对面对话**：把手机放在两个人中间。上半屏属于对方（语言 B），可以旋转 180°；下半屏属于自己（语言 A）。按住自己一侧的按钮开始录音，松开后依次识别、翻译、上屏和朗读。说话侧先显示识别原文，另一侧再显示译文。录音时手指滑出按钮即可取消；识别、翻译或播报进行中，发起侧按钮变成「取消本轮」。另一侧可以随时按下开始新一轮。
4. **文本**：选择 A → B 或 B → A，输入文字，然后点击「翻译并朗读」或「仅朗读」。
5. **设置**：可修改语言 A、语言 B、交换语言对、开关语音播报、开关语音打断、运行调试 WAV 测试、查看关于信息。调试 WAV 测试内置中文和英文示例，也支持系统文件选择和读取应用目录中已有的 WAV 文件。

## 技术栈与模型

| 环节 | 组件 | 运行库 | 说明 |
|---|---|---|---|
| 人声检测 | Silero VAD（`silero_vad.onnx`） | ONNX Runtime Java 1.32.0 | 64 样本上下文加 512 样本窗口，状态张量 `[2,1,128]`，阈值 0.5 |
| 语种识别 | tinylid（`tinylid.bin`）和 `tinypar.tpar` | 通过 JNI 调用 TinyASR C 接口 | 4-bit Whisper-tiny 编码器加注意力池化，只在当前语言对的两个候选里判断 |
| 语音识别 | TinyASR 六个语言包：`zh`、`en-ru-uk`、`uz`、`ja`、`en-es-it-pt`、`fr-de` | 通过 JNI 调用 TinyASR Rust 库 | 流式输出 partial、commit、replace、eou 事件，词级时间戳 |
| 机器翻译 | 16 个 int8 ONNX 方向：`zh-en/en-zh`、`uz-en/en-uz`（HPLT）、`ja-en/en-ja`、`fr-en/en-fr`、`es-en/en-es`、`de-en/en-de`、`ru-en/en-ru`、`uk-en/en-uk` | ONNX Runtime Java | beam 宽度 4，长度归一化；展开英文缩写；为 en→ja、en→uz、uz→en 提供口语短语校正 |
| 语音合成 | Piper VITS int8，九个音色加 `espeak-ng-data`；中文使用拼音词典和规则 FST | sherpa-onnx 1.13.8 | 22.05 kHz |
| 音频输入输出 | `AudioRecord` 16 kHz 单声道、`AudioTrack` | Android 框架 | 同传 200 ms 一块，按住说话 100 ms 一块；AudioFocus 和回声保护 |

模型共 443 个文件，解压后合计 2,311.4 MiB。`manifest.json` 第 2 版把它们分成 `shared`、`asr:<pack>`、`tts:<lang>`、`mt:<direction>` 四类；应用只解压当前语言对需要的分组，并在解压后校验大小和 SHA-256。

文件清单、大小、来源和翻译质量评测方法见 [docs/models.md](docs/models.md)。

## 文档

| 文档 | 内容 |
|---|---|
| [docs/README.md](docs/README.md) | 文档地图和编写约定 |
| [docs/requirements.md](docs/requirements.md) | 产品需求、实现位置和验证方式对照 |
| [docs/architecture.md](docs/architecture.md) | 处理链路、语种仲裁、半双工控制、按住说话、翻译、合成和线程模型 |
| [docs/ui.md](docs/ui.md) | 页面结构、交互状态、视觉规范和控件无障碍描述 |
| [docs/models.md](docs/models.md) | 模型清单、体积、来源、翻译路由、解码策略和质量评测结果 |
| [docs/build.md](docs/build.md) | 源码构建、原生库、模型准备、签名和发布分包 |
| [docs/testing.md](docs/testing.md) | 测试分层、运行命令、用例覆盖和实测数据 |
| [docs/licenses.md](docs/licenses.md) | 项目许可、第三方模型和运行库许可及署名 |

## 仓库结构

```
app/src/main/java/com/shixiuhai/localinterp/
  MainActivity.java        程序化界面
  Pipeline.java            音频、识别、翻译和合成线程，AsrStream，按住说话，取消逻辑
  InterpreterService.java  前台服务
  ModelStore.java          manifest v2 模型解压与校验
  core/                    Langs、LanguageGate、ScriptCheck、LangArbiter、Vad、Segment
  asr/                     TinyASR JNI 封装和事件解析
  mt/                      MtEngine、Tokenizer
  tts/                     TtsEngine
  audio/                   AudioPlayer、WavUtils
  ui/                      主题与绘制辅助
native/tinyasr_jni.c       JNI 桥接
scripts/                   第三方依赖下载、原生库构建、资源清单、模型转换、APK 构建
tests/                     JVM 单测、模拟器端到端测试、UI 测试、测试音频、翻译评测
docs/                      产品与工程文档
licenses/                  第三方许可全文
third_party/tinyasr_src/   TinyASR 源码（Apache-2.0）
```

## 构建与测试

依赖：JDK 17、Android SDK build-tools 36.0.0、platform android-34；重新编译原生库还需要 NDK r28；模型准备需要 Python 3 以及 Pillow、numpy、onnx、onnxruntime、soundfile。

```bash
bash scripts/fetch_third_party.sh
python3 scripts/prepare_assets.py
bash scripts/build_native.sh
bash scripts/build_apk.sh arm64-v8a
bash scripts/build_apk.sh x86_64

bash tests/run_unit_tests.sh
bash tests/run_emulator_tests.sh
python3 tests/run_ui_tests.py
python3 tests/tts_roundtrip.py
```

0.5.0 的测试结果：36 个 JVM 单元测试、28 个模拟器端到端用例和 25 个 UI 交互用例全部通过。详见 [docs/build.md](docs/build.md) 和 [docs/testing.md](docs/testing.md)。

## 已知限制

- 日语 TTS 使用 sherpa-onnx 1.13.8 的 espeak 前端，遇到含汉字的句子时可懂度很差，回识别 CER 为 1.0；日语翻译文本本身正确。
- 通用 APK 为 2.28 GiB，因为内置了全部九种语言和 16 个翻译方向；运行时只解压当前语言对。
- 乌兹别克语长句翻译质量受 HPLT 模型能力限制，常用口语由短语表补充。
- 回声消除、语音打断以及真实麦克风和扬声器表现依赖设备音频硬件，本仓库只在模拟器上验证了状态机和回归路径。
- 翻译解码器没有使用 KV cache；应用不保存历史对话，也不支持滚动句子的实时翻译。

## 许可证

源码使用 [MIT 许可证](LICENSE)。第三方模型、音色和运行库保留各自许可，详见 [docs/licenses.md](docs/licenses.md) 以及 [`licenses/`](licenses/) 中的许可全文。
