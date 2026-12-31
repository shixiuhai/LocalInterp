# Testing

This document describes the test layers, how to run them, and the results measured for version 0.5.0.

## 1. Environment

- JVM unit tests run on the development host with JDK 17.
- End-to-end and UI tests run on an Android 13 x86_64 emulator (`emulator-5554`). The emulator has no physical microphone or speaker, so audio paths are exercised with WAV fixtures and the app's deterministic test entry points.
- Performance and memory figures come from the same x86_64 emulator, whose CPU is slower than a phone.

## 2. JVM unit tests (36/36 passing)

Command:

```bash
bash tests/run_unit_tests.sh
```

| Test class | Cases | Coverage |
|---|---:|---|
| `LanguageGateTest` | 11 | Wait-window timing, LID decisions within a pair, low-confidence pause fallback, short-utterance LID, long-silence discard, forced flush, two-candidate ratio rule |
| `ScriptCheckTest` | 11 | Script matching for zh, en, ru, ja and uz; mixed digits; empty text |
| `LangArbiterTest` | 9 | Correct high-coverage Chinese against a longer English hallucination; low-coverage English hallucination switched to Chinese; script mismatch; coverage gap threshold 0.15; empty text; both mismatched; close coverage |
| `TokenizerTest` | 5 | OPUS-MT vocabulary, prefix token `>>cmn_Hans<<`, Viterbi encode and decode, 128-token truncation |

The host also has a TinyASR CLI check (`tests/asr_cli.c`) that verifies the language codes of all six packs and confirms that tinylid includes `uz`, `ja`, `uk` and the other required classes. During model preparation, tokenizers were compared with Python `tokenizers` / SentencePiece outputs.

## 3. Emulator end-to-end tests (28/28 passing)

Command:

```bash
bash tests/run_emulator_tests.sh
```

The script installs `dist/test/localinterp-0.5.0-x86_64.apk` (override with `APK=...`), pushes WAV fixtures and starts `MainActivity` with `autotest` extras. File tests require the expected language direction, source or translation substrings, a `ttsOutSec=` log line and an output WAV larger than 10,000 bytes. PTT tests additionally require `events=recognized,translated,segment` and at least 1,000 synthesized samples. Text tests require the expected substring, a `ttsOut=` log line and an output WAV larger than 10,000 bytes.

| Case | Input | Pair | Assertion |
|---|---|---|---|
| `zh_to_en` | `test_zh_16k.wav` | zh/en | `lang=zh->en`, Chinese source text |
| `en_to_zh` | `test_en_16k.wav` | zh/en | `lang=en->zh`, `Hello, how are you today?` |
| `mixed_auto_switch` | `test_zh_en_mix_16k.wav` | zh/en | `segments=2`, includes `zh->en` and `en->zh` |
| `en_zh_auto_switch` | `test_en_zh_mix_16k.wav` | zh/en | `segments=2` in English-first order |
| `short_b_after_a` | `test_zh_short_en_16k.wav` | zh/en | `segments=2`, short second utterance detected as English |
| `noisy_two_turns` | `test_zh_noisy_zh_en_16k.wav` | zh/en | `segments=2`, includes `en->zh` |
| `wrong_gate_zh_as_en` | `test_zh_16k.wav`, forced `lock=en` | zh/en | Arbitration returns `lang=zh->en` with Chinese source |
| `wrong_gate_en_as_zh` | `test_en_16k.wav`, forced `lock=zh` | zh/en | Arbitration returns `lang=en->zh` with English source |
| `four_turns_zh_en` | `test_zh_en_zh_en_16k.wav` | zh/en | `segments=4`, sequence `zh->en,en->zh,zh->en,en->zh` |
| `zh_noisy10` | `test_zh_noisy10_16k.wav` | zh/en | `lang=zh->en`, Chinese source substring |
| `en_noisy10` | `test_en_noisy10_16k.wav` | zh/en | `lang=en->zh`, English source substring |
| `noise_only_silence` | `test_noise_only_5s_16k.wav` | zh/en | `segments=0` and no `lang=` line |
| `ptt_en_to_zh` | `test_en_16k.wav`, PTT `src=en` | zh/en | `src=en tgt=zh`, translation `你好`, callback order |
| `ptt_zh_to_en` | `test_zh_16k.wav`, PTT `src=zh` | zh/en | `src=zh tgt=en`, translation `It's a nice day`, callback order |
| `ptt_zh_to_uz` | `test_zh_16k.wav`, PTT `src=zh` | zh/uz | Translation starts with `Bu juda yaxshi kun`, callback order |
| `ptt_uz_to_zh` | `test_uz_16k.wav`, PTT `src=uz` | zh/uz | `src=uz tgt=zh`, translation `你好`, callback order |
| `zh_to_uz` | `test_zh_16k.wav` | zh/uz | `lang=zh->uz`, translation starts with `Bu juda yaxshi kun` (zh-en + en-uz) |
| `uz_to_zh` | `test_uz_16k.wav` | zh/uz | `lang=uz->zh`, source `Salom, qalaysiz?`, translation `你好` |
| `text_en_to_zh` | Where is the nearest hospital? | zh/en | Translation contains `最近的医院` |
| `text_zh_to_en` | 请问最近的地铁站在哪里？ | zh/en | Translation contains `subway station` |
| `text_zh_to_uz` | 今天天气很好，我们出去走走吧。 | zh/uz | Translation contains `yaxshi kun` |
| `text_en_to_uz` | Where is the train station? | en/uz | Translation contains `Temir yo'l` |
| `text_uz_to_zh` | Salom, qalaysiz? | zh/uz | Source `uz`, translation contains `你好` |
| `text_en_to_ru` | Hello, how are you today? | en/ru | Translation contains `как дела` |
| `text_en_to_ja` | Hello, how are you today? | en/ja | Translation contains `こんにちは` |
| `text_en_to_de` | Where is the train station? | en/de | Translation contains `Bahnhof` |
| `text_en_to_es` | Where is the nearest hospital? | en/es | Translation contains `hospital` |
| `text_en_to_fr` | Where is the nearest hospital? | en/fr | Translation contains `hôpital` |

Fixtures are generated by `tests/make_fixtures.py`. The set includes a four-turn alternating file, 10 dB white-noise variants, a two-turn noisy file, a short English segment after Chinese, and a five-second background-noise-only file.

## 4. Emulator UI tests (25/25 passing)

Command:

```bash
python3 tests/run_ui_tests.py
```

The script uses `uiautomator dump` and `input motionevent` with content descriptions instead of hard-coded coordinates. System animation scales are set to zero so the continuous pulse animation does not prevent uiautomator from reaching the idle state.

| Area | Checks |
|---|---|
| Continuous mode | Start button exists; running state changes to stop; stop returns to idle |
| Conversation PTT | Holding the upper button activates only the upper side and disables the other; sliding off arms cancel and resets to idle; holding the lower side activates only the lower side; releasing without speech returns to idle |
| Settings | Bottom sheet opens and shows language A and speech output controls |
| Language picker | Lists nine languages including Oʻzbekcha; selection, picker swap, swap button, label updates in the conversation tab, and restore |
| Switching while active | Changing the pair while continuous mode is running stops the session and returns to idle |
| Text mode | Translate and speak actions are present |
| Debug WAV | Dialog offers the built-in demo; loading it produces a real path; running the test completes with a result and no missing-file error |

## 5. Translation quality benchmark

Files: `tests/mt_eval_corpus.tsv`, `tests/score_mt_eval.py`, and `Pipeline.runMtMatrixEval`.

Method: three sentences in each of the nine languages (27 source sentences) are translated into each of the other eight languages on the emulator, producing 216 translations. The score is chrF with character n-grams 1 to 6 and beta 2, averaged per directed pair and then over all 72 directions.

Result for 0.5.0: **88.0** average, compared with **60.1** for the previous configuration using shared multilingual models and greedy decoding.

| Target | Average chrF | Target | Average chrF |
|---|---:|---|---:|
| de | 100.0 | fr | 85.2 |
| ja | 98.3 | zh | 82.0 |
| ru | 97.6 | en | 76.3 |
| uz | 95.1 | uk | 71.6 |
| es | 85.6 | | |

The lowest scores come from alternative phrasings with the same meaning, for example `多少钱?` vs `这个多少钱?`, `How much is that?` vs `How much does this cost?`, and `Щиро дякую` vs `Дуже дякую`. No direction errors or unrelated outputs appeared in the 216 translations.

## 6. TTS intelligibility

Command: `python3 tests/tts_roundtrip.py` (requires the test APK on the emulator and the host `build/host/asr_cli`).

Method: synthesize a native sentence with each Piper voice in the installed APK, pull the WAV, resample to 16 kHz, recognize with TinyASR on the host, and compute normalized character error rate (CER).

| Language | CER | Language | CER |
|---|---:|---|---:|
| zh | 0.000 | es | 0.000 |
| en | 0.091 | fr | 0.000 |
| uz | 0.105 | de | 0.000 |
| ru | 0.077 | ja | 1.000 |
| uk | 0.000 | | |

Eight of nine voices are at or below 0.105 CER. Japanese is a known limitation of the espeak frontend in sherpa-onnx 1.13.8 and does not affect translation.

## 7. Performance and memory

Measured on the x86_64 Android 13 emulator with `dumpsys meminfo` and pipeline timings. `mtMs` is translation, `ttsMs` is synthesis excluding playback, and `e2eAfterEouMs` is the time from end of utterance to text and audio ready, excluding playback.

| Metric | Samples | Mean | Median | P90 | Max |
|---|---:|---:|---:|---:|---:|
| Translation `mtMs` | 34 | 3,077 ms | 2,590 ms | 4,825 ms | 6,946 ms |
| Synthesis `ttsMs` | 34 | 4,124 ms | 4,038 ms | 5,405 ms | 6,041 ms |
| End of utterance to ready `e2eAfterEouMs` | 20 | 8,631 ms | 8,568 ms | 11,832 ms | 13,676 ms |

| Pair | Extracted models | Total PSS | Total RSS |
|---|---:|---:|---:|
| zh / en | zh-en, en-zh, ASR zh and en-ru-uk, TTS zh and en | 989 MB | 1,045 MB |
| zh / ja | Adds en-ja (240.5 MiB), ja-en, ASR ja, TTS ja | 1,263 MB | 1,319 MB |

Version 0.5.0 uses beam width 4 on every direction and 16 dedicated models. An earlier greedy configuration had a translation median of 1,114 ms; the higher latency in 0.5.0 is the trade-off for translation accuracy. Emulator timings are not directly comparable to phone timings.

## 8. APK static checks

- `zipalign -c -P 16` passes for both arm64-v8a and x86_64 APKs.
- `apksigner verify` passes with v1, v2 and v3 signatures.
- Manifest permissions are limited to microphone, notifications, foreground service types and wake lock; there is no `INTERNET` permission.

## 9. Not covered by automated tests

- Real microphone and speaker behavior, acoustic echo cancellation quality, barge-in accuracy, and audio focus interactions require a physical device with the target audio hardware.
- Long-running sessions, background execution, lock-screen behavior and sustained memory use are not covered by the emulator suite.
- A dedicated emulator test for cancelling a round after synthesis has started is not present; the generation checks are covered by code inspection and by the shared delivery path used in other tests.
- Subjective listening quality of the nine voices has not been evaluated beyond back-recognition CER.
- Device memory below 4 GB was not measured. The largest pair uses about 1.26 GB PSS on the emulator.
- VAD threshold 0.5, gate window 1.0 s and silence limits of 0.9 s / 1.2 s were tuned on WAV fixtures and synthesized speech and may need adjustment for different microphone hardware.
