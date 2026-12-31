# LocalInterp

Offline speech-to-speech interpreter for Android. Nine languages are included in the APK, all recognition, translation and synthesis run on the device, and the app requests no network permission.

`AudioRecord 16 kHz -> Silero VAD -> LanguageGate -> TinyASR -> OPUS-MT / HPLT ONNX -> Piper TTS -> AudioTrack`

## Features

- Nine languages: 中文, English, Oʻzbekcha, Русский, Українська, 日本語, Español, Français, Deutsch.
- Three modes: continuous interpretation (同传), face-to-face push-to-talk (面对面对话), and text translation or speech (文本).
- Bidirectional automatic detection in continuous mode: speaking A translates to B and speaking B translates to A. A second-pass script and word-timing coverage check corrects wrong first-pass language decisions.
- Translation between any two languages: 16 dedicated bilingual ONNX models around English, with beam search width 4. Non-English pairs pivot through English using dedicated models on both legs. The 72-direction benchmark averages 88.0 chrF.
- Half-duplex audio: microphone input is ignored during translation, synthesis, playback and a 400 ms tail. Optional barge-in is available only when acoustic echo cancellation is enabled on the device.
- Progressive output: source text appears first, then the translation, then audio synthesis and playback start. Each stage can be cancelled.
- On-demand model extraction: only the models needed for the active language pair are extracted from the APK and loaded into memory.
- Light and dark themes, content descriptions on all controls.

## Screenshots

| 同传 | 同传运行中 | 面对面对话 | 按住说话 | 松开后结果 | 文本 |
|---|---|---|---|---|---|
| ![listen](docs/screenshots/main_listen.png) | ![running](docs/screenshots/main_listen_running.png) | ![talk](docs/screenshots/main_talk.png) | ![talk hold](docs/screenshots/main_talk_holding.png) | ![talk result](docs/screenshots/main_talk_result.png) | ![text](docs/screenshots/main_read.png) |

| 暗色同传 | 暗色对话 | 对话倒置 | 语言选择 | 设置 |
|---|---|---|---|---|
| ![listen dark](docs/screenshots/main_listen_dark.png) | ![talk dark](docs/screenshots/main_talk_dark.png) | ![talk flip](docs/screenshots/talk_flip_dark.png) | ![language](docs/screenshots/language_picker.png) | ![settings](docs/screenshots/settings_sheet.png) |

## Download

The arm64-v8a APK for version 0.5.0 is published on the [GitHub Releases page](https://github.com/shixiuhai/LocalInterp/releases/latest).

- Android 8.0 or later, arm64-v8a.
- APK size: 2,449,723,616 bytes (2.28 GiB).
- SHA-256: `6a7f41d635ca6d1101d1ced3f63f44fa6721c9734fd037e476f7eb3c98a664bf`.
- Reserve about 4 GB of free storage: the APK plus 349 to 728 MiB of extracted models for the first language pair. Models for other pairs are extracted when needed.

GitHub limits a release asset to 2 GiB. The APK is therefore published as two parts:

```bash
cat localinterp-0.5.0-arm64-v8a.apk.part1 localinterp-0.5.0-arm64-v8a.apk.part2 > localinterp-0.5.0-arm64-v8a.apk
sha256sum localinterp-0.5.0-arm64-v8a.apk
# 6a7f41d635ca6d1101d1ced3f63f44fa6721c9734fd037e476f7eb3c98a664bf
```

## Getting started

1. Select the language pair in the top bar. The default is 中文 and English; all nine languages are available from the bottom sheet. The swap button exchanges A and B. The pair applies to all modes and is saved.
2. **同传**: tap the round microphone button. Speak in either language of the pair; the app detects which one was spoken and translates and speaks the other. Results appear as source and translation bubbles. The cancel pill stops the current turn without ending the session. On devices with working acoustic echo cancellation, speech during playback can interrupt it.
3. **面对面对话**: place the phone between two people. The top half belongs to the other person (language B) and can be rotated 180 degrees; the bottom half belongs to you (language A). Hold your side's button to record, and release to recognize, translate, display and speak. The speaker's side shows the recognized text first, followed by the translation on the other side. Slide your finger off the button to cancel a recording; while a round is processing, the active side's button becomes a cancel button. The other side can start a new round at any time.
4. **文本**: choose A to B or B to A, enter text, then use 翻译并朗读 or 仅朗读.
5. **Settings**: language A and B, swap, speech output, barge-in, debug WAV test, and the about dialog. The debug WAV test includes built-in Chinese and English samples, a system file picker, and existing WAV files in the app directory.

## Technology

| Stage | Component | Runtime | Notes |
|---|---|---|---|
| Voice activity | Silero VAD (`silero_vad.onnx`) | ONNX Runtime Java 1.32.0 | 64-sample context plus 512-sample window, state tensor `[2,1,128]`, threshold 0.5 |
| Language identification | tinylid (`tinylid.bin`) and `tinypar.tpar` | TinyASR C API through JNI | 4-bit Whisper-tiny encoder, attention pooling; restricted to the active pair |
| Speech recognition | TinyASR: `zh`, `en-ru-uk`, `uz`, `ja`, `en-es-it-pt`, `fr-de` | TinyASR Rust library through JNI | Streaming partial, commit, replace and EOU events with word timestamps |
| Machine translation | 16 int8 ONNX directions: `zh-en/en-zh`, `uz-en/en-uz` (HPLT), `ja-en/en-ja`, `fr-en/en-fr`, `es-en/en-es`, `de-en/en-de`, `ru-en/en-ru`, `uk-en/en-uk` | ONNX Runtime Java | Beam width 4, length-normalized; contraction expansion; phrase corrections for en-ja, en-uz and uz-en |
| Speech synthesis | Piper VITS int8, 9 voices, `espeak-ng-data`; Chinese uses pinyin lexicon and rule FSTs | sherpa-onnx 1.13.8 | 22.05 kHz |
| Audio I/O | `AudioRecord` 16 kHz mono, `AudioTrack` | Android framework | 200 ms chunks (100 ms in push-to-talk), AudioFocus, echo guard |

Models are packaged as 443 files totaling 2,311.4 MiB uncompressed. `manifest.json` version 2 groups them into `shared`, `asr:<pack>`, `tts:<lang>` and `mt:<direction>`; only the groups required by the active pair are extracted and SHA-256 verified.

See [docs/models.md](docs/models.md) for files, sizes, sources and the translation quality measurement.

## Documentation

| Document | Contents |
|---|---|
| [docs/README.md](docs/README.md) | Documentation map and conventions |
| [docs/requirements.md](docs/requirements.md) | Product requirements and implementation traceability |
| [docs/architecture.md](docs/architecture.md) | Pipeline, language arbitration, half-duplex control, push-to-talk, translation, synthesis, threading |
| [docs/ui.md](docs/ui.md) | Screens, interaction states, visual tokens, accessibility labels |
| [docs/models.md](docs/models.md) | Model inventory, sizes, sources, routing, quality results |
| [docs/build.md](docs/build.md) | Build from source, native library, model preparation, signing, release packaging |
| [docs/testing.md](docs/testing.md) | Test layers, commands, coverage and measured results |
| [docs/licenses.md](docs/licenses.md) | Project license and third-party licenses and attribution |

## Repository layout

```
app/src/main/java/com/shixiuhai/localinterp/
  MainActivity.java        programmatic UI
  Pipeline.java            audio, ASR, MT/TTS workers, AsrStream, push-to-talk, cancellation
  InterpreterService.java  foreground service
  ModelStore.java          manifest v2 extraction and validation
  core/                    Langs, LanguageGate, ScriptCheck, LangArbiter, Vad, Segment
  asr/                     TinyASR JNI wrapper and event model
  mt/                      MtEngine, Tokenizer
  tts/                     TtsEngine
  audio/                   AudioPlayer, WavUtils
  ui/                      Ui theme helpers
native/tinyasr_jni.c       JNI bridge
scripts/                   third-party fetch, native build, asset manifest, model conversion, APK build
tests/                     JVM, emulator and UI tests, fixtures, MT benchmark
docs/                      product and engineering documentation
licenses/                  third-party license texts
third_party/tinyasr_src/   TinyASR source (Apache-2.0)
```

## Build and test

Prerequisites: JDK 17, Android SDK build-tools 36.0.0, platform android-34, NDK r28 for native rebuilds, and Python 3 with Pillow, numpy, onnx, onnxruntime and soundfile for model preparation.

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

Version 0.5.0 results: 36 JVM unit tests, 28 emulator end-to-end tests and 25 UI interaction tests pass. See [docs/build.md](docs/build.md) and [docs/testing.md](docs/testing.md).

## Known limitations

- Japanese TTS uses the espeak frontend in sherpa-onnx 1.13.8 and has low back-recognition accuracy on kanji sentences (CER 1.0). Japanese translation output is correct.
- The universal APK is 2.28 GiB because all languages and 16 translation directions are bundled; only the active pair is extracted at runtime.
- Uzbek long-form translation quality is bounded by the HPLT model. Common conversational phrases are covered by explicit corrections.
- Acoustic echo cancellation, barge-in and real microphone or speaker behavior depend on device audio hardware and have not been verified on physical devices in this repository.
- Translation decoders do not use a KV cache. No conversation history is persisted, and there is no rolling partial-sentence translation.

## License

The source code is licensed under the [MIT License](LICENSE). Third-party models, voices and runtimes retain their own licenses; see [docs/licenses.md](docs/licenses.md) and the license texts in [`licenses/`](licenses/).
