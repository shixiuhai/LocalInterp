# 许可与署名 · LocalInterp v0.2.1

## 本项目

LocalInterp 应用代码（`app/`、`native/`、`scripts/`、`tests/`）采用 **MIT License**（见项目根 `LICENSE`）。第三方模型与运行时保留各自许可，见下。

## 第三方组件

| 组件 | 许可 | 署名 / 义务 |
|---|---|---|
| **TinyASR**（代码 + `zh/en-ru-uk/uz/ja/en-es-it-pt/fr-de.tzf` + `tinylid.bin` + `tinypar.tpar`） | **Apache-2.0**（2026-12-29 起） | 随附 LICENSE/NOTICE；训练数据含 **YODAS v3（CC BY 3.0）**，应用「关于」注明来源与许可 |
| **Silero VAD**（`silero_vad.onnx`） | **MIT** | 保留版权与许可文本 |
| **OPUS-MT**（`zh-en`、`en-zh`、`mul-en`、`en-mul`，经 Xenova ONNX 导出） | **CC-BY 4.0** | 注明 Helsinki-NLP / OPUS-MT 项目与许可链接 |
| **HPLT v2.0 MT**（`translate-uz-en-v2.0-hplt_opus`、`translate-en-uz-v2.0-hplt_opus`，转 ONNX） | **CC-BY 4.0** | 注明 HPLT 项目（arXiv:2503.10267）与许可链接；转换脚本在 `scripts/convert_marian_to_onnx.py` |
| **Piper 音色 zh_CN-chaowen-medium** | CC0 录音 + hifi_tts_92（CC BY 4.0） | 署名 Hi-Fi TTS（Cori Samuel, reader 92）；随附 `MODEL_CARD` |
| **Piper 音色 en_US-joe-medium** | CC0（rdh 基座 CC0） | 随附 `MODEL_CARD` |
| **Piper 音色 uz_UZ-cv30fd02-medium** | CC0（Mozilla Common Voice 27, 乌兹别克语） | 随附旧 revision `MODEL_CARD`；该音色已被上游退役，仅本地研究使用 |
| **Piper 音色 ru_RU-denis-medium / de_DE-kerstin-medium** | CC0（OHF-Voice/voice-datasets） | 随附 `MODEL_CARD` |
| **Piper 音色 uk_UA-lada-medium** | Apache-2.0（speech-uk/opentts-lada） | 保留许可与署名；随附 `MODEL_CARD` |
| **Piper 音色 ja_JP-kokoro-medium** | CC0（Kokoro-Speech-Dataset；LibriVox 公版） | 随附 `MODEL_CARD` |
| **Piper 音色 es_ES-carlfm-medium** | Public domain（LibriVox） | 随附 `MODEL_CARD` |
| **Piper 音色 fr_FR-siwis-medium** | CC-BY 4.0 | 注明来源；随附 `MODEL_CARD` |
| **eSpeak NG 数据**（`espeak-ng-data/`，19 MiB） | **GPL-3.0-or-later**（eSpeak NG 1.50/1.52） | 原样随 APK 分发，未修改；按 GPL 要求随附许可文本与对应源码获取方式（<https://github.com/espeak-ng/espeak-ng>）。若需纯宽松许可发行版，应改为每语言离线词典/自己实现音素化 |
| **sherpa-onnx 1.13.8** | **Apache-2.0** | 保留 NOTICE/LICENSE |
| **ONNX Runtime 1.32.0** | **MIT** | 保留 NOTICE |
| **Android SDK / 系统库** | 系统组件 | 常规 |

## 明确未使用

- **NLLB-200**（CC-BY-NC）、**OmniVoice**（CC-BY-NC）、**MOSS-TTS-Nano**（再分发未确认）
- **edge-tts / Azure**（在线服务）
- **旧版 Piper tarball 权重**（BZNSYP/lessac 非商用训练链）：未进 APK，仅留在 `models/piper/vits-*` 作对照
- **俄语 `ru_RU-irina-medium`**（数据集 RHVoice 许可 Unknown）：v0.2 已改用 CC0 的 `ru_RU-denis-medium`
- **英文 `lexicon-en-us.txt`**（来自 sherpa tts-models release，许可未单独核对）：v0.2 改用 espeak-ng-data，不再随包分发

## 应用内展示

主界面右上角「设置 → 关于本地同传」列出技术栈、模型与许可概览；`piper/*/MODEL_CARD` 随 APK 分发。
