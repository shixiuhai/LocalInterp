# Models and assets

Version 0.5.0

All models are stored in `assets/models/` inside the APK without compression. On first use of a language pair, `ModelStore` reads `manifest.json` (version 2) and extracts only the required groups into app-private storage. Every extracted file is checked against its size and SHA-256 digest.

The manifest contains **443 files totaling 2,423,655,858 bytes (2,311.4 MiB)** uncompressed. The arm64-v8a APK is 2,449,723,616 bytes (2.28 GiB); the x86_64 test APK is 2,461,941,972 bytes.

## 1. Extraction size by language pair

| Pair | Extracted size | MT directions |
|---|---:|---|
| zh / en | 373.3 MiB | zh-en, en-zh |
| zh / uz | 589.5 MiB | zh-en, en-zh, uz-en, en-uz |
| en / uz | 349.1 MiB | uz-en, en-uz |
| zh / ja | 727.6 MiB | zh-en, en-ja, ja-en, en-zh |
| ja / en | 487.2 MiB | ja-en, en-ja |
| fr / de | 522.2 MiB | fr-en, en-de, de-en, en-fr |
| zh / fr | 587.1 MiB | zh-en, en-fr, fr-en, en-zh |
| de / ru | 567.5 MiB | de-en, en-ru, ru-en, en-de |

Group sizes in MiB:

- `shared`: 24.3 (tinylid, Silero VAD, tinypar, espeak-ng-data)
- ASR: zh 47.5, en-ru-uk 36.5, uz 37.3, ja 41.3, en-es-it-pt 35.2, fr-de 35.3
- MT: zh-en 113.6, en-zh 113.6, uz-en 49.9 encoder plus 56.3 decoder plus 1.5 tokenizer, en-uz the same, ja-en 109.0, en-ja 240.5, fr-en 107.5, en-fr 107.5, es-en 113.5, en-es 113.5, de-en 106.0, en-de 106.0, ru-en 112.0, en-ru 112.0, uk-en 110.8, en-uk 110.8
- TTS: 17.8 per voice, 20.0 for zh with lexicon and rule FSTs, 20.0 for en with token table

## 2. Speech recognition and language identification

TinyASR is Apache-2.0. The app bundles six streaming packs plus a language identification model and a paragraph model.

| Asset output | Size | Languages / codes | Source |
|---|---:|---|---|
| `tinyasr/zh.tzf` | 47.5 MiB | zh-Hans, zh-Hant (no EOU head) | Hugging Face `TelegramMessenger/TinyASR/models/zh.tzf.gz` |
| `tinyasr/en-ru-uk.tzf` | 36.5 MiB | en, ru, uk (EOU head) | `models/en-ru-uk.tzf.gz` |
| `tinyasr/uz.tzf` | 37.3 MiB | en, uz-Latn, uz-Latin-Russian, uz-Cyrl | `models/uz.tzf.gz` |
| `tinyasr/ja.tzf` | 41.3 MiB | ja, ja-Hira, ja-Kana | `models/ja.tzf.gz` |
| `tinyasr/en-es-it-pt.tzf` | 35.2 MiB | en, es, it, pt | `models/en-es-it-pt.tzf.gz` |
| `tinyasr/fr-de.tzf` | 35.3 MiB | fr, de | `models/fr-de.tzf.gz` |
| `tinyasr/tinylid.bin` | 4.2 MiB | 79 language classes | `models/tinylid.bin.gz` |
| `tinyasr/silero_vad.onnx` | 2.1 MiB | Voice activity detection | `models/silero_vad.onnx.gz` |
| `tinyasr/tinypar.tpar` | 0.75 MiB | Paragraph model | `models/tinypar.tpar.gz` |

Session mapping: `zh` uses `zh-Hans`, `uz` uses `uz-Latn`, and the other languages use their two-letter code. Packs are loaded lazily and released when no longer used by the active pair. The Chinese pack has no EOU head, so Chinese relies on a 0.9 s silence limit; other languages use 1.2 s as a fallback.

## 3. Machine translation

All translation models are int8 ONNX encoder/decoder pairs run by ONNX Runtime Java. The app ships 16 dedicated directions centered on English:

| Directories | Direction | Size per direction | Source and license |
|---|---|---:|---|
| `opus/zh-en`, `opus/en-zh` | Chinese / English | 113.6 MiB | Hugging Face `Xenova/opus-mt-zh-en`, `Xenova/opus-mt-en-zh`; OPUS-MT, CC-BY 4.0 |
| `opus/uz-en`, `opus/en-uz` | Uzbek / English | 107.7 MiB | Hugging Face `HPLT/translate-uz-en-v2.0-hplt_opus`, `HPLT/translate-en-uz-v2.0-hplt_opus`; Marian npz converted by `scripts/convert_marian_to_onnx.py`, CC-BY 4.0 |
| `opus/ja-en` | Japanese to English | 109.0 MiB | Hugging Face `Xenova/opus-mt-ja-en`; OPUS-MT, CC-BY 4.0 |
| `opus/en-ja` | English to Japanese | 240.5 MiB | Hugging Face `Kadonox/opus-tatoeba-en-ja-onnx`, converted from `Helsinki-NLP/opus-tatoeba-en-ja`; OPUS-MT, CC-BY 4.0 |
| `opus/fr-en`, `opus/en-fr` | French / English | 107.5 MiB | Hugging Face `Xenova/opus-mt-fr-en`, `Xenova/opus-mt-en-fr`; OPUS-MT, CC-BY 4.0 |
| `opus/es-en`, `opus/en-es` | Spanish / English | 113.5 MiB | Hugging Face `Xenova/opus-mt-es-en`, `Xenova/opus-mt-en-es`; OPUS-MT, CC-BY 4.0 |
| `opus/de-en`, `opus/en-de` | German / English | 106.0 MiB | Hugging Face `Xenova/opus-mt-de-en`, `Xenova/opus-mt-en-de`; OPUS-MT, CC-BY 4.0 |
| `opus/ru-en`, `opus/en-ru` | Russian / English | 112.0 MiB | Hugging Face `Xenova/opus-mt-ru-en`, `Xenova/opus-mt-en-ru`; OPUS-MT, CC-BY 4.0 |
| `opus/uk-en`, `opus/en-uk` | Ukrainian / English | 110.8 MiB | Hugging Face `Xenova/opus-mt-uk-en`, `Xenova/opus-mt-en-uk`; OPUS-MT, CC-BY 4.0 |

Each directory contains `encoder_model_quantized.onnx`, `decoder_model_quantized.onnx` and `tokenizer.json`.

Routing: a pair that includes English uses one model. A pair between two non-English languages uses two models through English (for example zh to fr uses zh-en then en-fr; fr to de uses fr-en then en-de). `MtEngine.retainForPair` releases directions outside the active pair.

Decoding: beam width 4 for every direction, one decoder call per beam because exported decoders have a fixed batch size of 1, length-normalized scores, and a repeated-token guard. English-source text has contractions expanded before tokenization. Phrase tables for common expressions are applied to `en-ja`, `en-uz` and `uz-en` inside `translateDirect`, so they apply both to direct calls and to the second leg of a pivot translation. The tokenizer is a pure Java Unigram implementation with NFKC and Metaspace preprocessing; it reads `normalizer=Precompiled` tokenizer files.

The `decoder_model_merged` exports were not used because they fail with a Reshape error on an empty past state; decoders run without KV cache.

### Translation quality measurement

- Corpus: `tests/mt_eval_corpus.tsv`, three sentences in each of the nine languages (27 source sentences).
- Runner: `Pipeline.runMtMatrixEval` translates every source sentence into the other eight languages with the production engines, producing 216 translations and a TSV log.
- Scorer: `tests/score_mt_eval.py`, chrF with character n-grams 1–6 and beta 2, averaged per directed pair, then across all 72 directions.

Results for 0.5.0 (the previous configuration used shared multilingual models and greedy decoding and averaged 60.1):

| Target language | Average chrF | Notes |
|---|---:|---|
| de | 100.0 | Remaining differences are synonyms or politeness variants |
| ja | 98.3 | Dedicated en-ja model and phrase corrections |
| ru | 97.6 | |
| uz | 95.1 | HPLT model, beam search, phrase corrections |
| es | 85.6 | |
| fr | 85.2 | |
| zh | 82.0 | Variants such as 多少钱? vs 这个多少钱? |
| en | 76.3 | Variants such as How much is that? vs How much does this cost? |
| uk | 71.6 | Variants such as Щиро дякую vs Дуже дякую |
| **All 72 directions** | **88.0** | |

The lowest-scoring outputs are alternative phrasings of the same meaning. No direction errors or unrelated outputs were found in the 216 translations.

## 4. Speech synthesis

Nine Piper VITS voices are quantized to int8 and run by sherpa-onnx 1.13.8. The zh voice uses a pinyin lexicon and rule FSTs; the other voices use the espeak-ng frontend.

| Directory | Voice | Size | Source and license |
|---|---|---:|---|
| `piper/zh` | `zh_CN-chaowen-medium` | 20.0 MiB | rhasspy/piper-voices; dataset CC0, fine-tuned from Hi-Fi TTS reader 92 (CC BY 4.0); pinyin frontend |
| `piper/en` | `en_US-joe-medium` | 20.0 MiB | rhasspy/piper-voices; CC0 (rdh base model CC0) |
| `piper/uz` | `uz_UZ-cv30fd02-medium` | 17.8 MiB | rhasspy/piper-voices, revision `fec14c5593`; Mozilla Common Voice 27 Uzbek CC0; voice was retired upstream after this release |
| `piper/ru` | `ru_RU-denis-medium` | 17.8 MiB | rhasspy/piper-voices; OHF-Voice/voice-datasets CC0 |
| `piper/uk` | `uk_UA-lada-medium` | 17.8 MiB | rhasspy/piper-voices; speech-uk/opentts-lada Apache-2.0 |
| `piper/ja` | `ja_JP-kokoro-medium` | 17.8 MiB | rhasspy/piper-voices; Kokoro-Speech-Dataset CC0, LibriVox public-domain readings |
| `piper/es` | `es_ES-carlfm-medium` | 17.8 MiB | rhasspy/piper-voices; LibriVox public-domain recordings |
| `piper/fr` | `fr_FR-siwis-medium` | 17.8 MiB | rhasspy/piper-voices; dataset CC-BY 4.0 |
| `piper/de` | `de_DE-kerstin-medium` | 17.8 MiB | rhasspy/piper-voices; OHF-Voice/voice-datasets CC0 |
| `piper/espeak-ng-data` | eSpeak NG data | 19 MiB | eSpeak NG 1.50/1.52, GPL-3.0-or-later |

All voices were converted from fp32 to dynamic int8 with metadata (`model_type=vits`, `comment=piper`, `has_espeak=1`, `sample_rate=22050`). `tokens.txt` keeps single-code-point symbols as required by sherpa-onnx. `MODEL_CARD` files are bundled with the voices and are included in the APK assets.

sherpa-onnx 1.13.8 is used because version 2.0.4 removed the espeak-ng frontend that these multilingual Piper voices require. The zh voice keeps its pinyin lexicon and `phone.fst`, `date.fst` and `number.fst` rules. The English voice also uses the espeak frontend; the earlier `lexicon-en-us.txt` was removed because it produced only 4096 samples with 1.13.8.

TTS back-recognition check (`tests/tts_roundtrip.py`: synthesize, resample to 16 kHz, recognize with TinyASR):

| Language | CER | Language | CER |
|---|---:|---|---:|
| zh | 0.000 | de | 0.000 |
| en | 0.091 | fr | 0.000 |
| uz | 0.105 | es | 0.000 |
| ru | 0.077 | ja | 1.000 |
| uk | 0.000 | | |

Eight of nine languages are at or below 0.105 CER. Japanese fails back-recognition because the espeak frontend handles kanji poorly; this is a voice/frontend limitation, not a translation output issue.

## 5. Runtimes and native libraries

| Component | Version | Source | License |
|---|---|---|---|
| ONNX Runtime Android | 1.32.0 | Maven Central AAR | MIT |
| sherpa-onnx | 1.13.8 | GitHub release `sherpa-onnx-jvm-1.13.8.jar` and `sherpa-onnx-v1.13.8-android-static-link-onnxruntime.tar.bz2` | Apache-2.0 |
| TinyASR / tinylid | Source in `third_party/tinyasr_src` | `dkaraush/tinyasr`, Rust C API through `native/tinyasr_jni.c` | Apache-2.0 |
| Silero VAD | Bundled with TinyASR | `silero_vad.onnx`, run directly through ONNX Runtime | MIT |

## 6. Verification and regeneration

- `build/assets/models/manifest.json` records `version=2` and, for each entry, `asset`, `out`, `gzip`, `size`, `sha256` and `group`.
- APK SHA-256: arm64-v8a `6a7f41d635ca6d1101d1ced3f63f44fa6721c9734fd037e476f7eb3c98a664bf`; x86_64 `a30c34289ed316eb0eb1f022412a89416e0e432ff7210383681cb81530fbeecf`.
- After replacing a model file, run `python3 scripts/prepare_assets.py` and rebuild with `scripts/build_apk.sh <abi>`. Conversion scripts for Piper voices and HPLT models are in `scripts/prepare_piper_voice.py` and `scripts/convert_marian_to_onnx.py`.
