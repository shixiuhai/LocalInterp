# 测试说明

本文档说明测试分层、运行方式和 0.5.0 版本的实测结果。

## 1. 测试环境

- JVM 单元测试在开发机主机上用 JDK 17 运行。
- 端到端测试和 UI 测试在 Android 13 x86_64 模拟器（`emulator-5554`）上运行。模拟器没有物理麦克风和扬声器，音频路径通过 WAV 测试文件和应用的确定性测试入口覆盖。
- 性能和内存数据同样来自该 x86_64 模拟器，其 CPU 比手机慢。

## 2. JVM 单元测试（36/36 通过）

命令：

```bash
bash tests/run_unit_tests.sh
```

| 测试类 | 用例数 | 覆盖内容 |
|---|---:|---|
| `LanguageGateTest` | 11 | 等待窗时长、语言对内的 LID 判断、低置信度停顿回退、短句送 LID、长静音丢弃、强制刷新、双候选比例规则 |
| `ScriptCheckTest` | 11 | zh、en、ru、ja、uz 的文字脚本匹配，混合数字，空文本 |
| `LangArbiterTest` | 9 | 高覆盖率中文对比更长的英文幻觉；低覆盖率英文幻觉切回中文；脚本不匹配；覆盖率差值阈值 0.15；空文本；双方脚本都不匹配；覆盖率接近 |
| `TokenizerTest` | 5 | OPUS-MT 词表、前缀 token `>>cmn_Hans<<`、Viterbi 编解码、128 token 截断 |

主机上还有 TinyASR 命令行检查（`tests/asr_cli.c`），用于确认六个语言包的语言代码，以及 tinylid 是否包含 `uz`、`ja`、`uk` 等需要的类别。模型准备阶段还会把分词结果与 Python `tokenizers`、SentencePiece 的输出进行对比。

## 3. 模拟器端到端测试（28/28 通过）

命令：

```bash
bash tests/run_emulator_tests.sh
```

脚本会安装 `dist/test/localinterp-0.5.0-x86_64.apk`（可用 `APK=...` 覆盖），推送 WAV 测试文件，并用 `autotest` 参数启动 `MainActivity`。文件测试要求出现预期的语言方向、原文或译文子串、`ttsOutSec=` 日志行，且输出 WAV 大于 10,000 字节。按住说话测试还要求回调顺序为 `events=recognized,translated,segment`，并且合成样本数超过 1,000。文本测试要求出现预期子串、`ttsOut=` 日志行，且输出 WAV 大于 10,000 字节。

| 用例 | 输入 | 语言对 | 断言 |
|---|---|---|---|
| `zh_to_en` | `test_zh_16k.wav` | zh/en | `lang=zh->en`，中文原文正确 |
| `en_to_zh` | `test_en_16k.wav` | zh/en | `lang=en->zh`，原文为 `Hello, how are you today?` |
| `mixed_auto_switch` | `test_zh_en_mix_16k.wav` | zh/en | `segments=2`，包含 `zh->en` 和 `en->zh` |
| `en_zh_auto_switch` | `test_en_zh_mix_16k.wav` | zh/en | `segments=2`，英文在前 |
| `short_b_after_a` | `test_zh_short_en_16k.wav` | zh/en | `segments=2`，后面的短句识别为英文 |
| `noisy_two_turns` | `test_zh_noisy_zh_en_16k.wav` | zh/en | `segments=2`，包含 `en->zh` |
| `wrong_gate_zh_as_en` | `test_zh_16k.wav`，强制 `lock=en` | zh/en | 仲裁恢复为 `lang=zh->en`，原文为中文 |
| `wrong_gate_en_as_zh` | `test_en_16k.wav`，强制 `lock=zh` | zh/en | 仲裁恢复为 `lang=en->zh`，原文为英文 |
| `four_turns_zh_en` | `test_zh_en_zh_en_16k.wav` | zh/en | `segments=4`，顺序为 `zh->en,en->zh,zh->en,en->zh` |
| `zh_noisy10` | `test_zh_noisy10_16k.wav` | zh/en | `lang=zh->en`，中文原文子串 |
| `en_noisy10` | `test_en_noisy10_16k.wav` | zh/en | `lang=en->zh`，英文原文子串 |
| `noise_only_silence` | `test_noise_only_5s_16k.wav` | zh/en | `segments=0`，且没有 `lang=` 行 |
| `ptt_en_to_zh` | `test_en_16k.wav`，按住说话 `src=en` | zh/en | `src=en tgt=zh`，译文 `你好`，回调顺序正确 |
| `ptt_zh_to_en` | `test_zh_16k.wav`，按住说话 `src=zh` | zh/en | `src=zh tgt=en`，译文 `It's a nice day`，回调顺序正确 |
| `ptt_zh_to_uz` | `test_zh_16k.wav`，按住说话 `src=zh` | zh/uz | 译文以 `Bu juda yaxshi kun` 开头，回调顺序正确 |
| `ptt_uz_to_zh` | `test_uz_16k.wav`，按住说话 `src=uz` | zh/uz | `src=uz tgt=zh`，译文 `你好`，回调顺序正确 |
| `zh_to_uz` | `test_zh_16k.wav` | zh/uz | `lang=zh->uz`，译文以 `Bu juda yaxshi kun` 开头（zh-en 接 en-uz） |
| `uz_to_zh` | `test_uz_16k.wav` | zh/uz | `lang=uz->zh`，原文 `Salom, qalaysiz?`，译文 `你好` |
| `text_en_to_zh` | Where is the nearest hospital? | zh/en | 译文包含 `最近的医院` |
| `text_zh_to_en` | 请问最近的地铁站在哪里？ | zh/en | 译文包含 `subway station` |
| `text_zh_to_uz` | 今天天气很好，我们出去走走吧。 | zh/uz | 译文包含 `yaxshi kun` |
| `text_en_to_uz` | Where is the train station? | en/uz | 译文包含 `Temir yo'l` |
| `text_uz_to_zh` | Salom, qalaysiz? | zh/uz | 源语言 `uz`，译文包含 `你好` |
| `text_en_to_ru` | Hello, how are you today? | en/ru | 译文包含 `как дела` |
| `text_en_to_ja` | Hello, how are you today? | en/ja | 译文包含 `こんにちは` |
| `text_en_to_de` | Where is the train station? | en/de | 译文包含 `Bahnhof` |
| `text_en_to_es` | Where is the nearest hospital? | en/es | 译文包含 `hospital` |
| `text_en_to_fr` | Where is the nearest hospital? | en/fr | 译文包含 `hôpital` |

测试音频由 `tests/make_fixtures.py` 生成，包括四轮交替文件、10 dB 白噪声版本、带噪双句、中文后的短英文，以及五秒纯背景噪声文件。

## 4. 模拟器 UI 测试（25/25 通过）

命令：

```bash
python3 tests/run_ui_tests.py
```

脚本使用 `uiautomator dump` 和 `input motionevent`，根据无障碍描述定位控件，不依赖固定坐标。测试前会把系统动画缩放设为 0，避免持续的脉冲动画导致 uiautomator 无法进入空闲状态。

| 区域 | 检查项 |
|---|---|
| 同传模式 | 初始按钮存在；运行后变为停止按钮；停止后回到空闲状态 |
| 对话按住说话 | 按住上方按钮只激活上方并禁用下方；滑出按钮进入取消状态并复位；按住下方只激活下方；没有语音时松开回到空闲状态 |
| 设置 | 底部弹层打开，显示语言 A 和语音播报控件 |
| 语言选择 | 列出九种语言，包含 Oʻzbekcha；选择、选择器交换、交换按钮、对话页标签同步、恢复语言 |
| 运行中切换 | 同传运行中切换语言对会停止会话并回到空闲状态 |
| 文本模式 | 显示翻译并朗读和仅朗读操作 |
| 调试 WAV | 弹窗提供内置示例；载入后得到真实路径；运行测试完成并给出结果，不出现找不到文件的提示 |

## 5. 翻译质量评测

文件：`tests/mt_eval_corpus.tsv`、`tests/score_mt_eval.py` 和 `Pipeline.runMtMatrixEval`。

方法：九种语言每种三句，共 27 个源句，在模拟器上翻译到其余八种语言，产生 216 条译文。评分使用 chrF，字符元组长度为 1 至 6，beta 为 2，先按有向语言对求平均，再对 72 个方向求平均。

0.5.0 结果：平均 **88.0**；上一版使用共享多语模型和贪心解码时平均 **60.1**。

| 目标语言 | 平均 chrF | 目标语言 | 平均 chrF |
|---|---:|---|---:|
| 德语 | 100.0 | 法语 | 85.2 |
| 日语 | 98.3 | 中文 | 82.0 |
| 俄语 | 97.6 | 英语 | 76.3 |
| 乌兹别克语 | 95.1 | 乌克兰语 | 71.6 |
| 西班牙语 | 85.6 | | |

最低分来自同一含义的不同说法，例如「多少钱?」对「这个多少钱?」、`How much is that?` 对 `How much does this cost?`、`Щиро дякую` 对 `Дуже дякую`。216 条译文中没有出现方向错误或完全无关的输出。

## 6. TTS 可懂度

命令：`python3 tests/tts_roundtrip.py`，需要模拟器上安装测试 APK，并在主机上构建 `build/host/asr_cli`。

方法：在 APK 中用每个 Piper 音色合成一句母语文本，拉回 WAV，重采样到 16 kHz，再由主机上的 TinyASR 识别，计算归一化字错率（CER）。

| 语言 | CER | 语言 | CER |
|---|---:|---|---:|
| 中文 | 0.000 | 西班牙语 | 0.000 |
| 英语 | 0.091 | 法语 | 0.000 |
| 乌兹别克语 | 0.105 | 德语 | 0.000 |
| 俄语 | 0.077 | 日语 | 1.000 |
| 乌克兰语 | 0.000 | | |

九种音色中有八种 CER 不高于 0.105。日语受 sherpa-onnx 1.13.8 的 espeak 前端限制，不影响翻译。

## 7. 性能与内存

在 x86_64 Android 13 模拟器上使用 `dumpsys meminfo` 和管线计时得到。`mtMs` 是翻译耗时，`ttsMs` 是合成耗时（不含播放），`e2eAfterEouMs` 是句末到文字和音频就绪的耗时（不含播放）。

| 指标 | 样本数 | 平均 | 中位 | P90 | 最大 |
|---|---:|---:|---:|---:|---:|
| 翻译 `mtMs` | 34 | 3,077 ms | 2,590 ms | 4,825 ms | 6,946 ms |
| 合成 `ttsMs` | 34 | 4,124 ms | 4,038 ms | 5,405 ms | 6,041 ms |
| 句末到就绪 `e2eAfterEouMs` | 20 | 8,631 ms | 8,568 ms | 11,832 ms | 13,676 ms |

| 语言对 | 解压模型 | PSS 总量 | RSS 总量 |
|---|---:|---:|---:|
| zh / en | zh-en、en-zh、识别 zh 和 en-ru-uk、合成 zh 和 en | 989 MB | 1,045 MB |
| zh / ja | 增加 en-ja（240.5 MiB）、ja-en、识别 ja、合成 ja | 1,263 MB | 1,319 MB |

0.5.0 所有方向都使用 beam 宽度 4 和 16 个专用模型。翻译时延高于之前的贪心配置（上一版翻译中位约 1,114 ms），这是为了翻译质量接受的代价。模拟器计时不能直接等同于手机计时。

## 8. APK 静态检查

- arm64-v8a 和 x86_64 APK 均通过 `zipalign -c -P 16`。
- 均通过 `apksigner verify` 的 v1、v2、v3 签名校验。
- 清单权限只包含麦克风、通知、前台服务类型和唤醒锁，没有 `INTERNET` 权限。

## 9. 自动化测试未覆盖的内容

- 真实麦克风和扬声器表现、回声消除效果、语音打断准确率以及音频焦点交互，需要在具备目标音频硬件的实体设备上验证。
- 长时间运行、后台执行、锁屏行为和持续内存占用不在模拟器测试范围内。
- 仓库没有针对合成开始后取消的单独模拟器用例；代际号检查通过代码检查和共享投递路径上的其他用例覆盖。
- 九种音色的主观听感没有超出回识别 CER 的评估。
- 4 GB 以下内存设备没有测量；模拟器上最大的语言对占用约 1.26 GB PSS。
- VAD 阈值 0.5、门控等待窗 1.0 秒和静音切句阈值 0.9 秒 / 1.2 秒基于 WAV 测试文件和合成音调整，不同麦克风硬件上可能需要微调。
