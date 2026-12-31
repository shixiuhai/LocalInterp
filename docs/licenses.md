# Licenses and attribution

Version 0.5.0

## 1. Project license

The LocalInterp source code (`app/`, `native/`, `scripts/`, `tests/`) is released under the MIT License. The full text is in [LICENSE](../LICENSE).

Third-party models, voices and runtimes keep their own licenses. License texts for the third-party components are in [`licenses/`](../licenses/): Apache-2.0, GPL-3.0, CC-BY-4.0 and CC0-1.0.

## 2. Third-party components

### TinyASR and language identification

| Item | License | Attribution and notes |
|---|---|---|
| TinyASR library source (`third_party/tinyasr_src`) | Apache-2.0 | Copyright dkaraush/tinyasr. The source and `LICENSE` are included in this repository. |
| TinyASR model packs: `zh.tzf`, `en-ru-uk.tzf`, `uz.tzf`, `ja.tzf`, `en-es-it-pt.tzf`, `fr-de.tzf` | Apache-2.0 | Models from `TelegramMessenger/TinyASR`. Training data is primarily YODAS v3 (ESPnet, CC BY 3.0, https://huggingface.co/datasets/espnet/yodas3); see the dataset card for per-source attribution. The Uzbek model was trained in collaboration with kotib.ai. |
| `tinylid.bin` language identification model | Apache-2.0 | Distributed with TinyASR. |
| `tinypar.tpar` paragraph model | Apache-2.0 | Distributed with TinyASR. |
| Silero VAD (`silero_vad.onnx`) | MIT | Copyright Silero Team (https://github.com/snakers4/silero-vad). Copyright and license text retained. |

### Machine translation models

| Direction / model | Upstream | License | Notes |
|---|---|---|---|
| `zh-en`, `en-zh` | `Xenova/opus-mt-zh-en`, `Xenova/opus-mt-en-zh` | CC-BY 4.0 | OPUS-MT models from the University of Helsinki NLP group (Helsinki-NLP); ONNX conversion by Xenova. |
| `ja-en` | `Xenova/opus-mt-ja-en` | CC-BY 4.0 | OPUS-MT, Helsinki-NLP; ONNX conversion by Xenova. |
| `en-ja` | `Kadonox/opus-tatoeba-en-ja-onnx` | CC-BY 4.0 | ONNX conversion of `Helsinki-NLP/opus-tatoeba-en-ja` (OPUS-MT). |
| `fr-en`, `en-fr` | `Xenova/opus-mt-fr-en`, `Xenova/opus-mt-en-fr` | CC-BY 4.0 | OPUS-MT, Helsinki-NLP; ONNX conversion by Xenova. |
| `es-en`, `en-es` | `Xenova/opus-mt-es-en`, `Xenova/opus-mt-en-es` | CC-BY 4.0 | OPUS-MT, Helsinki-NLP; ONNX conversion by Xenova. |
| `de-en`, `en-de` | `Xenova/opus-mt-de-en`, `Xenova/opus-mt-en-de` | CC-BY 4.0 | OPUS-MT, Helsinki-NLP; ONNX conversion by Xenova. |
| `ru-en`, `en-ru` | `Xenova/opus-mt-ru-en`, `Xenova/opus-mt-en-ru` | CC-BY 4.0 | OPUS-MT, Helsinki-NLP; ONNX conversion by Xenova. |
| `uk-en`, `en-uk` | `Xenova/opus-mt-uk-en`, `Xenova/opus-mt-en-uk` | CC-BY 4.0 | OPUS-MT, Helsinki-NLP; ONNX conversion by Xenova. |
| `uz-en`, `en-uz` | `HPLT/translate-uz-en-v2.0-hplt_opus`, `HPLT/translate-en-uz-v2.0-hplt_opus` | CC-BY 4.0 | HPLT v2.0 project (https://hplt-project.org/). Converted from Marian npz to int8 ONNX with `scripts/convert_marian_to_onnx.py`, including `lm_head` deduplication and tokenizer generation. |

### Speech synthesis

All nine voices are from `rhasspy/piper-voices`, converted from fp32 to dynamic int8 with sherpa-onnx metadata. Each voice directory in the APK includes its `MODEL_CARD`.

| Voice | Dataset license | Base model attribution |
|---|---|---|
| `zh_CN-chaowen-medium` | Dataset CC0 (OHF-Voice/voice-datasets) | Fine-tuned from Hi-Fi TTS reader 92 (Cori Samuel, CC BY 4.0) |
| `en_US-joe-medium` | Dataset CC0 (OHF-Voice/voice-datasets) | Fine-tuned from the CC0 `rdh` base model |
| `uz_UZ-cv30fd02-medium` | Mozilla Common Voice 27 Uzbek, CC0 1.0 | Fine-tuned from Hi-Fi TTS reader 92 (Cori Samuel, CC BY 4.0) |
| `ru_RU-denis-medium` | Dataset CC0 (OHF-Voice/voice-datasets) | Fine-tuned from the CC0 `rdh` base model |
| `uk_UA-lada-medium` | speech-uk/opentts-lada, Apache-2.0 | Fine-tuned from Hi-Fi TTS reader 92 (Cori Samuel, CC BY 4.0) |
| `ja_JP-kokoro-medium` | Kokoro-Speech-Dataset CC0; readings from LibriVox (public domain) | Fine-tuned from the CC0 `rdh` base model |
| `es_ES-carlfm-medium` | Public domain LibriVox recordings | Fine-tuned from the CC0 `rdh` base model |
| `fr_FR-siwis-medium` | Dataset CC-BY 4.0 (datashare.ed.ac.uk/handle/10283/2353) | Fine-tuned from Hi-Fi TTS reader 92 (Cori Samuel, CC BY 4.0) |
| `de_DE-kerstin-medium` | Dataset CC0 (OHF-Voice/voice-datasets) | Fine-tuned from Hi-Fi TTS reader 92 (Cori Samuel, CC BY 4.0) |

| Item | License | Notes |
|---|---|---|
| `espeak-ng-data` | GPL-3.0-or-later | eSpeak NG data files version 1.50/1.52, distributed unmodified with the APK. Source code: https://github.com/espeak-ng/espeak-ng. The GPL-3.0 text is in `licenses/GPL-3.0.txt`. |

### Runtimes

| Component | Version | License | Attribution |
|---|---|---|---|
| ONNX Runtime Android | 1.32.0 | MIT | Copyright Microsoft Corporation |
| sherpa-onnx JVM and JNI | 1.13.8 | Apache-2.0 | Copyright k2-fsa/sherpa-onnx contributors |
| Android SDK and platform libraries | API 34 | Android SDK terms | Used as build and system components |

## 3. Attribution in the app

`设置 → 关于本地同传` shows the technology stack and model license summary. Piper `MODEL_CARD` files are included in the APK assets under `models/piper/`.

## 4. Redistribution requirements

If you redistribute the APK or model files:

- Keep the MIT copyright and permission notice for the LocalInterp code.
- Keep `docs/licenses.md`, the `licenses/` texts and the bundled `MODEL_CARD` files.
- Preserve attribution for the CC-BY 4.0 OPUS-MT and HPLT models and for the Hi-Fi TTS-derived Piper voices.
- For the unmodified eSpeak NG data distributed under GPL-3.0-or-later, provide the license text and source availability as described above.
