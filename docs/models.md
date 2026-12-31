# 模型与资源清单 · LocalInterp v0.4.0

所有模型打进 APK（`assets/models/`，Stored），首次使用某语言对时按 `manifest.json`（v2，带 group）**按需解压**到 `filesDir/models/` 并做 SHA-256 校验。
`scripts/prepare_assets.py` 生成 **413 个文件，解压后 1,140,110,150 B（1087.3 MiB）**；APK 约 1.1 GiB。

按组体积（MiB）：`shared` 24.3（tinylid/vad/tinypar/espeak-ng-data）· ASR `zh`47.5 / `en-ru-uk`36.5 / `uz`37.3 / `ja`41.3 / `en-es-it-pt`35.2 / `fr-de`35.3 · MT `zh-en`113.6 / `en-zh`113.6 / `uz-en`107.7 / `en-uz`107.7 / `mul-en`112.5 / `en-mul`112.4 · TTS 每个音色 17.8（zh 20.0 含词典/规则，en 20.0 含 token 表）。

| 语言对 | 解压体积（MiB） | MT 方向 |
|---|---:|---|
| zh ⇄ en（默认） | 373.3 | zh-en, en-zh |
| zh ⇄ uz | 589.5 | zh-en, en-zh, uz-en, en-uz |
| en ⇄ uz | 349.1 | uz-en, en-uz |
| en ⇄ ru / ja / de | 321–363 | mul-en, en-mul |
| fr ⇄ de | 320.1 | mul-en, en-mul |

## 1. 语音识别（TinyASR，Apache-2.0）

| 输出文件 | 解压后 | 语言代码 | 来源 |
|---|---:|---|---|
| `tinyasr/zh.tzf` | 47.5 MiB | zh-Hans, zh-Hant（无 EOU head） | HF `TelegramMessenger/TinyASR/models/zh.tzf.gz` |
| `tinyasr/en-ru-uk.tzf` | 36.5 MiB | en, ru, uk（含 EOU head） | `models/en-ru-uk.tzf.gz` |
| `tinyasr/uz.tzf` | 37.3 MiB | en, uz-Latn, uz-Latin-Russian, uz-Cyrl | `models/uz.tzf.gz`（v0.2 新增） |
| `tinyasr/ja.tzf` | 41.3 MiB | ja, ja-Hira, ja-Kana | `models/ja.tzf.gz`（v0.2 新增） |
| `tinyasr/en-es-it-pt.tzf` | 35.2 MiB | en, es, it, pt | `models/en-es-it-pt.tzf.gz`（v0.2 新增） |
| `tinyasr/fr-de.tzf` | 35.3 MiB | fr, de | `models/fr-de.tzf.gz`（v0.2 新增） |
| `tinyasr/tinylid.bin` | 4.2 MiB | 79 语种 LID（含 uz/ja/uk 等） | `models/tinylid.bin.gz` |
| `tinyasr/silero_vad.onnx` | 2.1 MiB | Silero VAD（TinyASR 同款；v0.2 起由 App 直接经 ORT Java 调用） | `models/silero_vad.onnx.gz`（MIT） |
| `tinyasr/tinypar.tpar` | 0.75 MiB | 段落模型 | `models/tinypar.tpar.gz` |

- App 会话代码：zh→`zh-Hans`、uz→`uz-Latn`，其余用 2 字母码；语言包按组懒加载，切换语言对时释放不用的包。
- 中文包无 EOU head，静音 0.9 s 切句；其余语言 1.2 s 静音兜底；无文本 3.5 s 自动放弃会话。

## 2. 机器翻译（int8 ONNX，ONNX Runtime Java）

| 输出目录 | 方向 | 每方向大小（encoder/decoder/tokenizer） | 来源 |
|---|---|---:|---|
| `opus/zh-en`, `opus/en-zh` | 中↔英直译 | encoder 50.4 MiB + decoder 57.1 MiB + tok 6.1 MiB | HF `Xenova/opus-mt-zh-en`、`Xenova/opus-mt-en-zh`（OPUS-MT，CC-BY 4.0） |
| `opus/mul-en`, `opus/en-mul` | 120 语 ↔ 英语（含 ru/uk/ja/es/fr/de/zh/uz 等目标标记；韩语不在 mul 表内） | encoder 50.0 MiB + decoder 56.7 MiB + tok 5.8 MiB | HF `Xenova/opus-mt-mul-en`、`Xenova/opus-mt-en-mul`（OPUS-MT，CC-BY 4.0） |
| `opus/uz-en`, `opus/en-uz` | 乌兹别克语 ↔ 英语直译 | encoder 49.9 MiB + decoder 56.3 MiB + tok 1.5 MiB | HF `HPLT/translate-uz-en-v2.0-hplt_opus` / `translate-en-uz-v2.0-hplt_opus`（Marian npz + spm/vocab，CC-BY 4.0），用 `scripts/convert_marian_to_onnx.py` 转 ONNX、int8 量化、`lm_head` 与共享 embedding 去重（decoder 92 MB → 59 MB） |

路由：`zh↔en`、`uz↔en` 走专用方向；`en↔其他` 走 `en-mul`/`mul-en`（`en-mul` 在 encoder 前注入目标语言标记如 `>>rus<<`、`>>jpn<<`、`>>uzb_Latn<<`）；其他语言对一律经英语中转（如 zh→uz = zh-en + en-uz）。`MtEngine.retainForPair()` 在切换语言对时释放不用的方向。

说明：`tokenizer.json` 的 `normalizer=Precompiled` 在旧版 `tokenizers` 库中无法解析；App 用自写纯 Java 解析 + NFKC（`mt/Tokenizer.java`），并已在 host 校验 HPLT / mul 词表 id 一致。`decoder_model_merged` 在空 past 下报 Reshape 错误，未使用 KV cache。

## 3. 语音合成（Piper VITS int8，sherpa-onnx 1.13.8）

| 目录 | 音色文件 | 来源与许可（MODEL_CARD 随 APK 分发） |
|---|---|---|
| `piper/zh` | `zh_CN-chaowen-medium.onnx` 17.8 MiB + tokens/lexicon/phone/date/number.fst | rhasspy/piper-voices（2026-12 当前版，pinyin）；录音 CC0 + hifi_tts_92 CC-BY 4.0 |
| `piper/en` | `en_US-joe-medium.onnx` 17.8 MiB + tokens | rhasspy/piper-voices（当前版，espeak）；CC0（rdh 基座 CC0） |
| `piper/uz` | `uz_UZ-cv30fd02-medium.onnx` 17.8 MiB + tokens | 已退役音色，从 piper-voices 旧 revision `fec14c5593` 获取；Common Voice 27 乌兹别克语 CC0（1 人 22.4 h，Latin） |
| `piper/ru` | `ru_RU-denis-medium.onnx` 17.8 MiB + tokens | rhasspy/piper-voices `ru_RU/denis/medium`；数据集 OHF-Voice/voice-datasets CC0 |
| `piper/uk` | `uk_UA-lada-medium.onnx` 17.8 MiB + tokens | `uk_UA/lada/medium`；speech-uk/opentts-lada Apache-2.0 |
| `piper/ja` | `ja_JP-kokoro-medium.onnx` 17.8 MiB + tokens | `ja_JP/kokoro/medium`；Kokoro-Speech-Dataset CC0（LibriVox 公版朗读） |
| `piper/es` | `es_ES-carlfm-medium.onnx` 17.8 MiB + tokens | `es_ES/carlfm/medium`；LibriVox 公版录音（Tux of Galdós） |
| `piper/fr` | `fr_FR-siwis-medium.onnx` 17.8 MiB + tokens | `fr_FR/siwis/medium`；数据集 CC-BY 4.0 |
| `piper/de` | `de_DE-kerstin-medium.onnx` 17.8 MiB + tokens | `de_DE/kerstin/medium`；OHF-Voice/voice-datasets CC0 |
| `piper/espeak-ng-data` | 19 MiB（几百个文件） | eSpeak NG 1.50/1.52 数据（GPL-3.0-or-later）；sherpa-onnx 1.13.8 用 espeak 前端做音素化 |

- 全部音色：fp32 63.2 MB → 动态量化 int8 ≈17.8 MiB，注入 metadata（`model_type=vits/comment=piper/has_espeak=1/sample_rate=22050`）；`tokens.txt` 仅保留单码点符号（sherpa 解析要求）。
- **为什么用 sherpa-onnx 1.13.8**：2.0.4 移除了 espeak-ng 前端，多语种 Piper 音色需要音素词典；1.13.8 仍内置 espeak-ng（`vits.data_dir`），测试 9 语种发音 + TinyASR 回环通过；zh 继续用 pinyin 词典 + `phone/date/number.fst` 规则。
- 英文音色 v0.2 重新改为 espeak 前端（此前 2.0.4 的 `lexicon-en-us.txt` 在 1.13.8 下只合成 4096 样本，已弃用该词典）。

## 4. 运行时

| 组件 | 版本 | 来源 | 许可 |
|---|---|---|---|
| ONNX Runtime Android | 1.32.0 | Maven Central AAR | MIT |
| sherpa-onnx | 1.13.8 | GitHub release `sherpa-onnx-jvm-1.13.8.jar` + `sherpa-onnx-v1.13.8-android-static-link-onnxruntime.tar.bz2`（`jniLibs/<abi>/libsherpa-onnx-jni.so`） | Apache-2.0 |
| TinyASR / tinylid | 2026-12-29+ | `dkaraush/tinyasr`（Rust C API → JNI） | Apache-2.0 |
| Silero VAD | v5/v6（随 TinyASR） | `silero_vad.onnx`，App 直接 ORT 推理（需 64 样本上下文 + 512 样本窗） | MIT |

## 5. 校验

- `build/assets/models/manifest.json`：`version=2`，每项 `asset/out/gzip/size/sha256/group`。
- APK SHA-256：arm64 `a39674426b658a5c02d7d9bbebcac02e212a4add3b3fb3a06b2899e356e81e92`；x86_64 `68f890138621f39e8e0078fb996760bb33ca312e4d385c3b0d6c7a681546f31f`。
- 替换模型后重跑 `python3 scripts/prepare_assets.py` 再 `scripts/build_apk.sh <abi>`。
