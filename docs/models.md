# 模型与资源清单

版本 0.5.0

所有模型以不压缩方式存放在 APK 的 `assets/models/` 中。首次使用某个语言对时，`ModelStore` 读取 `manifest.json`（第 2 版），只把需要的分组解压到应用私有目录，并校验每个文件的大小和 SHA-256。

清单共 **443 个文件，解压后合计 2,423,655,858 字节（2,311.4 MiB）**。arm64-v8a APK 大小为 2,449,723,616 字节（2.28 GiB）；x86_64 测试 APK 为 2,461,941,972 字节。

## 1. 各语言对解压体积

| 语言对 | 解压体积 | 翻译方向 |
|---|---:|---|
| zh / en | 373.3 MiB | zh-en、en-zh |
| zh / uz | 589.5 MiB | zh-en、en-zh、uz-en、en-uz |
| en / uz | 349.1 MiB | uz-en、en-uz |
| zh / ja | 727.6 MiB | zh-en、en-ja、ja-en、en-zh |
| ja / en | 487.2 MiB | ja-en、en-ja |
| fr / de | 522.2 MiB | fr-en、en-de、de-en、en-fr |
| zh / fr | 587.1 MiB | zh-en、en-fr、fr-en、en-zh |
| de / ru | 567.5 MiB | de-en、en-ru、ru-en、en-de |

各分组体积（MiB）：

- `shared`：24.3（tinylid、Silero VAD、tinypar、espeak-ng-data）
- 识别包：zh 47.5、en-ru-uk 36.5、uz 37.3、ja 41.3、en-es-it-pt 35.2、fr-de 35.3
- 翻译方向：zh-en 113.6、en-zh 113.6、uz-en 为 49.9 编码器加 56.3 解码器加 1.5 分词器、en-uz 相同、ja-en 109.0、en-ja 240.5、fr-en 107.5、en-fr 107.5、es-en 113.5、en-es 113.5、de-en 106.0、en-de 106.0、ru-en 112.0、en-ru 112.0、uk-en 110.8、en-uk 110.8
- 合成音色：每个 17.8；zh 含词典和规则 FST 为 20.0；en 含词表为 20.0

## 2. 语音识别与语种识别

TinyASR 使用 Apache-2.0 许可。应用内置六个流式语言包、一个语种识别模型和一个段落模型。

| 资源输出路径 | 体积 | 语言与代码 | 来源 |
|---|---:|---|---|
| `tinyasr/zh.tzf` | 47.5 MiB | zh-Hans、zh-Hant（无 EOU 头） | Hugging Face `TelegramMessenger/TinyASR/models/zh.tzf.gz` |
| `tinyasr/en-ru-uk.tzf` | 36.5 MiB | en、ru、uk（含 EOU 头） | `models/en-ru-uk.tzf.gz` |
| `tinyasr/uz.tzf` | 37.3 MiB | en、uz-Latn、uz-Latin-Russian、uz-Cyrl | `models/uz.tzf.gz` |
| `tinyasr/ja.tzf` | 41.3 MiB | ja、ja-Hira、ja-Kana | `models/ja.tzf.gz` |
| `tinyasr/en-es-it-pt.tzf` | 35.2 MiB | en、es、it、pt | `models/en-es-it-pt.tzf.gz` |
| `tinyasr/fr-de.tzf` | 35.3 MiB | fr、de | `models/fr-de.tzf.gz` |
| `tinyasr/tinylid.bin` | 4.2 MiB | 79 个语种类别 | `models/tinylid.bin.gz` |
| `tinyasr/silero_vad.onnx` | 2.1 MiB | 人声检测 | `models/silero_vad.onnx.gz` |
| `tinyasr/tinypar.tpar` | 0.75 MiB | 段落模型 | `models/tinypar.tpar.gz` |

会话映射：`zh` 使用 `zh-Hans`，`uz` 使用 `uz-Latn`，其余语言使用两字母代码。语言包按需加载，当前语言对不再使用后释放。中文包没有 EOU 头，因此中文靠 0.9 秒静音结束；其他语言使用 1.2 秒静音作为兜底。

## 3. 机器翻译

所有翻译模型都是 int8 ONNX 编码器和解码器，由 ONNX Runtime Java 运行。应用内置 16 个以英语为中心的专用方向：

| 目录 | 方向 | 每方向体积 | 来源与许可 |
|---|---|---:|---|
| `opus/zh-en`、`opus/en-zh` | 中文 ↔ 英语 | 113.6 MiB | Hugging Face `Xenova/opus-mt-zh-en`、`Xenova/opus-mt-en-zh`；OPUS-MT，CC-BY 4.0 |
| `opus/uz-en`、`opus/en-uz` | 乌兹别克语 ↔ 英语 | 107.7 MiB | Hugging Face `HPLT/translate-uz-en-v2.0-hplt_opus`、`HPLT/translate-en-uz-v2.0-hplt_opus`；Marian npz 由 `scripts/convert_marian_to_onnx.py` 转换，CC-BY 4.0 |
| `opus/ja-en` | 日语 → 英语 | 109.0 MiB | Hugging Face `Xenova/opus-mt-ja-en`；OPUS-MT，CC-BY 4.0 |
| `opus/en-ja` | 英语 → 日语 | 240.5 MiB | Hugging Face `Kadonox/opus-tatoeba-en-ja-onnx`，由 `Helsinki-NLP/opus-tatoeba-en-ja` 转换；OPUS-MT，CC-BY 4.0 |
| `opus/fr-en`、`opus/en-fr` | 法语 ↔ 英语 | 107.5 MiB | Hugging Face `Xenova/opus-mt-fr-en`、`Xenova/opus-mt-en-fr`；OPUS-MT，CC-BY 4.0 |
| `opus/es-en`、`opus/en-es` | 西班牙语 ↔ 英语 | 113.5 MiB | Hugging Face `Xenova/opus-mt-es-en`、`Xenova/opus-mt-en-es`；OPUS-MT，CC-BY 4.0 |
| `opus/de-en`、`opus/en-de` | 德语 ↔ 英语 | 106.0 MiB | Hugging Face `Xenova/opus-mt-de-en`、`Xenova/opus-mt-en-de`；OPUS-MT，CC-BY 4.0 |
| `opus/ru-en`、`opus/en-ru` | 俄语 ↔ 英语 | 112.0 MiB | Hugging Face `Xenova/opus-mt-ru-en`、`Xenova/opus-mt-en-ru`；OPUS-MT，CC-BY 4.0 |
| `opus/uk-en`、`opus/en-uk` | 乌克兰语 ↔ 英语 | 110.8 MiB | Hugging Face `Xenova/opus-mt-uk-en`、`Xenova/opus-mt-en-uk`；OPUS-MT，CC-BY 4.0 |

每个目录包含 `encoder_model_quantized.onnx`、`decoder_model_quantized.onnx` 和 `tokenizer.json`。

路由：语言对中包含英语时使用一个模型；两种非英语语言之间通过英语使用两个模型（例如 zh 到 fr 使用 zh-en 再接 en-fr，fr 到 de 使用 fr-en 再接 en-de）。`MtEngine.retainForPair` 会释放当前语言对之外的方向。

解码：所有方向使用 beam 宽度 4；导出的解码器 batch 固定为 1，因此每个 beam 单独调用；分数按长度归一化，并带重复 token 保护。英文源文本在分词前展开缩写。`en-ja`、`en-uz`、`uz-en` 的常用短语表放在 `translateDirect` 内，直译调用和经英语中转的第二段都能生效。分词器是纯 Java 实现的 Unigram，支持 NFKC 和 Metaspace 预处理，可读取 `normalizer=Precompiled` 的 `tokenizer.json`。

`decoder_model_merged` 导出在空的 past 状态下会出现 Reshape 错误，因此没有使用；解码器不启用 KV cache。

### 翻译质量评测方法

- 语料：`tests/mt_eval_corpus.tsv`，九种语言各三句，共 27 个源句。
- 执行：`Pipeline.runMtMatrixEval` 使用生产引擎把每个源句翻译到其余八种语言，共产生 216 条译文和一份 TSV 日志。
- 评分：`tests/score_mt_eval.py`，chrF 使用字符 1 至 6 元组，beta 为 2，先按有向语言对求平均，再对全部 72 个方向求平均。

0.5.0 的评测结果如下（上一版使用共享多语模型和贪心解码，平均分为 60.1）：

| 目标语言 | 平均 chrF | 说明 |
|---|---:|---|
| 德语 | 100.0 | 剩余差异为同义表达或礼貌程度不同 |
| 日语 | 98.3 | 使用 en-ja 专用模型和短语校正 |
| 俄语 | 97.6 | |
| 乌兹别克语 | 95.1 | HPLT 模型、beam 搜索、短语校正 |
| 西班牙语 | 85.6 | |
| 法语 | 85.2 | |
| 中文 | 82.0 | 例如「多少钱?」对「这个多少钱?」 |
| 英语 | 76.3 | 例如 How much is that? 对 How much does this cost? |
| 乌克兰语 | 71.6 | 例如 Щиро дякую 对 Дуже дякую |
| **全部 72 个方向** | **88.0** | |

最低分来自同一含义的不同说法，216 条译文中没有发现方向错误或完全无关的输出。

## 4. 语音合成

九个 Piper VITS 音色量化为 int8，由 sherpa-onnx 1.13.8 运行。中文音色使用拼音词典和规则 FST，其余音色使用 espeak-ng 前端。

| 目录 | 音色 | 体积 | 来源与许可 |
|---|---|---:|---|
| `piper/zh` | `zh_CN-chaowen-medium` | 20.0 MiB | rhasspy/piper-voices；数据集 CC0，基于 Hi-Fi TTS 第 92 位朗读者（CC BY 4.0）微调；拼音前端 |
| `piper/en` | `en_US-joe-medium` | 20.0 MiB | rhasspy/piper-voices；CC0（rdh 基座模型 CC0） |
| `piper/uz` | `uz_UZ-cv30fd02-medium` | 17.8 MiB | rhasspy/piper-voices 修订版 `fec14c5593`；Mozilla Common Voice 27 乌兹别克语 CC0；该音色在上游已退役 |
| `piper/ru` | `ru_RU-denis-medium` | 17.8 MiB | rhasspy/piper-voices；OHF-Voice/voice-datasets CC0 |
| `piper/uk` | `uk_UA-lada-medium` | 17.8 MiB | rhasspy/piper-voices；speech-uk/opentts-lada Apache-2.0 |
| `piper/ja` | `ja_JP-kokoro-medium` | 17.8 MiB | rhasspy/piper-voices；Kokoro-Speech-Dataset CC0，LibriVox 公版朗读 |
| `piper/es` | `es_ES-carlfm-medium` | 17.8 MiB | rhasspy/piper-voices；LibriVox 公版录音 |
| `piper/fr` | `fr_FR-siwis-medium` | 17.8 MiB | rhasspy/piper-voices；数据集 CC-BY 4.0 |
| `piper/de` | `de_DE-kerstin-medium` | 17.8 MiB | rhasspy/piper-voices；OHF-Voice/voice-datasets CC0 |
| `piper/espeak-ng-data` | eSpeak NG 数据 | 19 MiB | eSpeak NG 1.50/1.52，GPL-3.0-or-later |

所有音色都从 fp32 转为动态 int8，并写入元数据（`model_type=vits`、`comment=piper`、`has_espeak=1`、`sample_rate=22050`）。`tokens.txt` 按 sherpa-onnx 要求只保留单码点符号。`MODEL_CARD` 随音色文件一起打包进 APK。

使用 sherpa-onnx 1.13.8 是因为 2.0.4 移除了多语种 Piper 音色依赖的 espeak-ng 前端。中文音色保留拼音词典和 `phone.fst`、`date.fst`、`number.fst` 规则。英文音色同样使用 espeak 前端；早期的 `lexicon-en-us.txt` 在 1.13.8 下只合成 4096 个样本，已经移除。

TTS 回识别检查（`tests/tts_roundtrip.py`：合成后重采样到 16 kHz，用 TinyASR 识别）：

| 语言 | CER | 语言 | CER |
|---|---:|---|---:|
| 中文 | 0.000 | 德语 | 0.000 |
| 英语 | 0.091 | 法语 | 0.000 |
| 乌兹别克语 | 0.105 | 西班牙语 | 0.000 |
| 俄语 | 0.077 | 日语 | 1.000 |
| 乌克兰语 | 0.000 | | |

九种语言中有八种 CER 不高于 0.105。日语回识别失败，原因是 espeak 前端处理汉字效果很差；这是音色和前端的限制，不影响翻译文本。

## 5. 运行库与原生库

| 组件 | 版本 | 来源 | 许可 |
|---|---|---|---|
| ONNX Runtime Android | 1.32.0 | Maven Central AAR | MIT |
| sherpa-onnx | 1.13.8 | GitHub 发布包 `sherpa-onnx-jvm-1.13.8.jar` 和 `sherpa-onnx-v1.13.8-android-static-link-onnxruntime.tar.bz2` | Apache-2.0 |
| TinyASR / tinylid | 源码位于 `third_party/tinyasr_src` | `dkaraush/tinyasr`，通过 `native/tinyasr_jni.c` 调用 Rust 的 C 接口 | Apache-2.0 |
| Silero VAD | 随 TinyASR 分发 | `silero_vad.onnx`，由 ONNX Runtime 直接推理 | MIT |

## 6. 校验与重新生成

- `build/assets/models/manifest.json` 的 `version=2`，每条记录包含 `asset`、`out`、`gzip`、`size`、`sha256` 和 `group`。
- APK SHA-256：arm64-v8a 为 `6a7f41d635ca6d1101d1ced3f63f44fa6721c9734fd037e476f7eb3c98a664bf`；x86_64 为 `a30c34289ed316eb0eb1f022412a89416e0e432ff7210383681cb81530fbeecf`。
- 替换模型文件后，运行 `python3 scripts/prepare_assets.py` 重新生成清单，再用 `scripts/build_apk.sh <abi>` 构建。Piper 音色和 HPLT 模型的转换脚本分别是 `scripts/prepare_piper_voice.py` 和 `scripts/convert_marian_to_onnx.py`。
