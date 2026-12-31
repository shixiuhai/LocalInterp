# 许可证与署名

版本 0.5.0

## 1. 项目许可证

LocalInterp 源码（`app/`、`native/`、`scripts/`、`tests/`）采用 MIT 许可证，全文见 [LICENSE](../LICENSE)。

第三方模型、音色和运行库保留各自许可证。第三方许可全文存放在 [`licenses/`](../licenses/) 目录，包括 Apache-2.0、GPL-3.0、CC-BY-4.0 和 CC0-1.0。

## 2. 第三方组件

### TinyASR 与语种识别

| 组件 | 许可证 | 署名与说明 |
|---|---|---|
| TinyASR 库源码（`third_party/tinyasr_src`） | Apache-2.0 | 版权归 dkaraush/tinyasr。源码和 `LICENSE` 已包含在本仓库中。 |
| TinyASR 语言包：`zh.tzf`、`en-ru-uk.tzf`、`uz.tzf`、`ja.tzf`、`en-es-it-pt.tzf`、`fr-de.tzf` | Apache-2.0 | 模型来自 `TelegramMessenger/TinyASR`。训练数据主要来自 YODAS v3（ESPnet，CC BY 3.0，https://huggingface.co/datasets/espnet/yodas3），各来源署名见数据集说明。乌兹别克语模型与 kotib.ai 合作训练。 |
| `tinylid.bin` 语种识别模型 | Apache-2.0 | 随 TinyASR 分发。 |
| `tinypar.tpar` 段落模型 | Apache-2.0 | 随 TinyASR 分发。 |
| Silero VAD（`silero_vad.onnx`） | MIT | 版权归 Silero Team（https://github.com/snakers4/silero-vad），保留版权和许可文本。 |

### 机器翻译模型

| 方向 / 模型 | 上游来源 | 许可证 | 说明 |
|---|---|---|---|
| `zh-en`、`en-zh` | `Xenova/opus-mt-zh-en`、`Xenova/opus-mt-en-zh` | CC-BY 4.0 | 赫尔辛基大学 NLP 组（Helsinki-NLP）的 OPUS-MT 模型，由 Xenova 转换为 ONNX。 |
| `ja-en` | `Xenova/opus-mt-ja-en` | CC-BY 4.0 | OPUS-MT，Helsinki-NLP；Xenova 转换。 |
| `en-ja` | `Kadonox/opus-tatoeba-en-ja-onnx` | CC-BY 4.0 | 由 `Helsinki-NLP/opus-tatoeba-en-ja` 转换的 ONNX 模型（OPUS-MT）。 |
| `fr-en`、`en-fr` | `Xenova/opus-mt-fr-en`、`Xenova/opus-mt-en-fr` | CC-BY 4.0 | OPUS-MT，Helsinki-NLP；Xenova 转换。 |
| `es-en`、`en-es` | `Xenova/opus-mt-es-en`、`Xenova/opus-mt-en-es` | CC-BY 4.0 | OPUS-MT，Helsinki-NLP；Xenova 转换。 |
| `de-en`、`en-de` | `Xenova/opus-mt-de-en`、`Xenova/opus-mt-en-de` | CC-BY 4.0 | OPUS-MT，Helsinki-NLP；Xenova 转换。 |
| `ru-en`、`en-ru` | `Xenova/opus-mt-ru-en`、`Xenova/opus-mt-en-ru` | CC-BY 4.0 | OPUS-MT，Helsinki-NLP；Xenova 转换。 |
| `uk-en`、`en-uk` | `Xenova/opus-mt-uk-en`、`Xenova/opus-mt-en-uk` | CC-BY 4.0 | OPUS-MT，Helsinki-NLP；Xenova 转换。 |
| `uz-en`、`en-uz` | `HPLT/translate-uz-en-v2.0-hplt_opus`、`HPLT/translate-en-uz-v2.0-hplt_opus` | CC-BY 4.0 | HPLT v2.0 项目（https://hplt-project.org/）。使用 `scripts/convert_marian_to_onnx.py` 从 Marian npz 转换为 int8 ONNX，包含 `lm_head` 去重和分词器生成。 |

### 语音合成

九个音色均来自 `rhasspy/piper-voices`，使用 sherpa-onnx 元数据从 fp32 转换为动态 int8。APK 中每个音色目录都包含对应的 `MODEL_CARD`。

| 音色 | 数据集许可 | 基座模型署名 |
|---|---|---|
| `zh_CN-chaowen-medium` | 数据集 CC0（OHF-Voice/voice-datasets） | 基于 Hi-Fi TTS 第 92 位朗读者（Cori Samuel，CC BY 4.0）微调 |
| `en_US-joe-medium` | 数据集 CC0（OHF-Voice/voice-datasets） | 基于 CC0 的 `rdh` 基座模型微调 |
| `uz_UZ-cv30fd02-medium` | Mozilla Common Voice 27 乌兹别克语，CC0 1.0 | 基于 Hi-Fi TTS 第 92 位朗读者（Cori Samuel，CC BY 4.0）微调 |
| `ru_RU-denis-medium` | 数据集 CC0（OHF-Voice/voice-datasets） | 基于 CC0 的 `rdh` 基座模型微调 |
| `uk_UA-lada-medium` | speech-uk/opentts-lada，Apache-2.0 | 基于 Hi-Fi TTS 第 92 位朗读者（Cori Samuel，CC BY 4.0）微调 |
| `ja_JP-kokoro-medium` | Kokoro-Speech-Dataset CC0；朗读来自 LibriVox（公版） | 基于 CC0 的 `rdh` 基座模型微调 |
| `es_ES-carlfm-medium` | LibriVox 公版录音 | 基于 CC0 的 `rdh` 基座模型微调 |
| `fr_FR-siwis-medium` | 数据集 CC-BY 4.0（datashare.ed.ac.uk/handle/10283/2353） | 基于 Hi-Fi TTS 第 92 位朗读者（Cori Samuel，CC BY 4.0）微调 |
| `de_DE-kerstin-medium` | 数据集 CC0（OHF-Voice/voice-datasets） | 基于 Hi-Fi TTS 第 92 位朗读者（Cori Samuel，CC BY 4.0）微调 |

| 组件 | 许可证 | 说明 |
|---|---|---|
| `espeak-ng-data` | GPL-3.0-or-later | eSpeak NG 1.50/1.52 的数据文件，随 APK 原样分发，未做修改。源码地址：https://github.com/espeak-ng/espeak-ng。GPL-3.0 全文见 `licenses/GPL-3.0.txt`。 |

### 运行库

| 组件 | 版本 | 许可证 | 署名 |
|---|---|---|---|
| ONNX Runtime Android | 1.32.0 | MIT | 版权归 Microsoft Corporation |
| sherpa-onnx JVM 和 JNI | 1.13.8 | Apache-2.0 | 版权归 k2-fsa/sherpa-onnx 贡献者 |
| Android SDK 和平台库 | API 34 | Android SDK 条款 | 作为构建和系统组件使用 |

## 3. 应用内署名

`设置 → 关于本地同传` 显示技术栈和模型许可摘要。Piper 的 `MODEL_CARD` 文件随 APK 资源一起分发，位于 `models/piper/` 下。

## 4. 再分发要求

再分发 APK 或模型文件时：

- 保留 LocalInterp 代码的 MIT 版权和许可声明。
- 保留 `docs/licenses.md`、`licenses/` 下的许可全文以及随 APK 打包的 `MODEL_CARD`。
- 保留 CC-BY 4.0 的 OPUS-MT、HPLT 模型以及基于 Hi-Fi TTS 微调的 Piper 音色的署名。
- 对于按 GPL-3.0-or-later 分发的未修改 eSpeak NG 数据，提供许可全文和上述源码获取方式。
