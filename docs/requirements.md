# Product requirements

Version 0.5.0 (versionCode 8)

This document is the product specification and traceability reference for LocalInterp. Each functional requirement states the behavior, where it is implemented, and how it is verified.

## 1. Scope

LocalInterp is an offline speech-to-speech interpreter for Android. All models are bundled in the APK and the app declares no network permission.

- Languages (9): Chinese (`zh`), English (`en`), Uzbek (`uz`), Russian (`ru`), Ukrainian (`uk`), Japanese (`ja`), Spanish (`es`), French (`fr`), German (`de`).
- One global ordered pair A and B shared by all modes; default `zh` and `en`; persisted in `SharedPreferences`.
- Modes: continuous interpretation (同传), face-to-face push-to-talk (面对面对话), text translation and speech (文本).
- On-device ASR, machine translation and speech synthesis with on-demand model extraction.

## 2. Functional requirements

### FR-01 Language pair and persistence

Requirement: the user can select any of the nine languages for A and B, swap A and B, and the selection applies to every mode and survives app restarts.

Implementation: `core/Langs` defines the ordered language list, display names, LID codes, ASR sessions and TTS voices. `MainActivity.showLanguagePicker`, `changePair` and `refreshPairUi` update the UI; `Pipeline.setPair` updates the engine; the pair is stored as `pairA` and `pairB`.

Verification: UI tests cover the nine-language list, selection by name, swap through the picker, the top swap button, and label updates in the conversation tab.

### FR-02 Bidirectional automatic language detection

Requirement: in continuous mode, speech in A is translated into B and speech in B is translated into A, without a manual direction switch. Short utterances and wrong first-pass detections must recover.

Implementation: `LanguageGate` buffers speech and classifies it with tinylid restricted to `{A, B}`. `Pipeline.AsrStream` keeps up to 15 s of utterance audio and word end times. On empty text, script mismatch, word-timing coverage below 0.45, or an uncertain gate decision, the utterance is replayed with the other language pack and `core/LangArbiter` selects the result by script and coverage. The corrected language becomes the gate's previous language. `core/ScriptCheck` defines expected scripts.

Verification: JVM tests `LanguageGateTest` (11), `ScriptCheckTest` (11), `LangArbiterTest` (9). Emulator tests cover Chinese to English, English to Chinese, mixed-language two-turn audio in both orders, four alternating turns, a short English utterance after Chinese, and forced wrong gate decisions in both directions.

### FR-03 Face-to-face push-to-talk

Requirement: pressing one side of the conversation screen records that side's language; releasing stops recording and runs recognition, translation, display and synthesis. Pressing one side must never activate or visually highlight the other.

Implementation: `Pipeline.startPushToTalk`, `finishPushToTalk`, `pttCaptureLoop` and `pttWorkerLoop`; `AsrStream` with `ptt=true` bypasses the language gate. `MainActivity.buildTalkPanel`, `talkHoldButton` and `refreshTalkUi` handle per-side touch state; `Listener.onPttState` reports holding and busy state.

Verification: emulator tests cover English to Chinese, Chinese to English, Chinese to Uzbek and Uzbek to Chinese through the PTT path with event-order checks. UI tests hold each side and assert that only the pressed side becomes active and the other is disabled.

### FR-04 Text translation and speech

Requirement: choose A to B or B to A, enter text, and either translate and speak it or speak it only. Output is saved as a WAV file for tests.

Implementation: `Pipeline.runTextTest`, `MtEngine.translate`, `TtsEngine.synthesize`, `MainActivity.runRead`, `audio/WavUtils`.

Verification: emulator tests cover text translation for all nine languages in both directions where applicable.

### FR-05 Progressive display

Requirement: recognized source text appears first, then the translation, then synthesis and playback begin. The user should not wait for audio before seeing text.

Implementation: `Pipeline.Listener.onRecognized` and `onTranslated`; `Pipeline.deliverSegment` runs in the order recognized, translation, translated callback, synthesis, segment post, playback. `MainActivity` updates the matching side for each callback.

Verification: PTT emulator tests assert the callback order `recognized,translated,segment`. UI states are checked on the same callbacks.

### FR-06 Cancellation at each stage

Requirement: the user can cancel a recording by sliding off the button, cancel an active round during recognition, translation, synthesis or playback, and cancel the current continuous-mode turn without closing the session. Cancelled output is neither displayed nor played.

Implementation: `Pipeline.cancelPushToTalk` aborts the capture and creates no job. `cancelCurrentPtt` increments `pttGeneration`, drains the queue and stops playback. `cancelCurrentTurn` increments `listenTurnGen`, drains the translation queue, resumes listening and applies a 300 ms guard. `deliverSegment` checks the generation before translation, synthesis, posting and playback. `MainActivity` implements the 18 dp slide-out threshold, the busy-side cancel button and the listen cancel pill.

Verification: UI tests verify slide-off cancellation and state reset. Generation checks are exercised by the pipeline paths; an explicit emulator test for cancelling after synthesis is not present.

### FR-07 Language pair changes during operation

Requirement: changing or swapping the pair from the top control updates all tabs and stops any active continuous session or PTT round.

Implementation: `MainActivity.changePair` stops the listen session, calls `pipeline.stopPtt`, clears talk state, persists the pair, calls `pipeline.setPair` and rebuilds the panel.

Verification: UI tests cover swapping through the picker, swapping back with the button, selecting Uzbek and switching the pair while listening.

### FR-08 Debug WAV test

Requirement: the debug WAV test must always have a usable input. It provides bundled samples, a system file picker, files already copied into the app directory, and explicit error messages.

Implementation: `res/raw/demo_zh_16k.wav` and `demo_en_16k.wav`; `MainActivity.showDebugDialog`, `loadDemoWav`, `onActivityResult` with `ACTION_OPEN_DOCUMENT`, validation in `runFileTest`, results shown in the dialog.

Verification: UI test opens the debug dialog, loads the built-in Chinese sample, runs the file test and checks for `segments=1` without a missing-file error.

### FR-09 Voice activity detection and segmentation

Requirement: speech detection works in background noise, does not create segments from noise alone, and ends utterances reliably.

Implementation: `core/Vad` runs Silero VAD through ONNX Runtime with the required context and state. `LanguageGate` uses VAD decisions. `AsrStream` ends a session on EOU above 0.5, silence of 0.9 s for Chinese or 1.2 s for others, 120 characters, 8 s with text, or a 3.5 s no-text watchdog that goes through the replay path.

Verification: emulator tests cover a two-turn file with background noise, 10 dB noisy Chinese and English files, and a five-second noise-only file that must produce zero segments.

### FR-10 Half-duplex playback and echo control

Requirement: the app must not recognize its own speech output. Voice barge-in is allowed only when acoustic echo cancellation is available.

Implementation: `Pipeline.audioLoop` and `asrLoop` manage `muteMic`, clear the capture queue at segment emission and before playback, apply a 400 ms echo guard after playback, and keep the microphone muted while segments are queued. Barge-in requires `bargeInEnabled`, `aecEnabled` and a separate VAD; it needs two consecutive 200 ms blocks with VAD at least 0.80 and RMS above `max(0.055, echo baseline * 2.2)`, and it never replays buffered audio.

Verification: emulator regression runs cover continuous and multi-segment playback. Real AEC, echo and barge-in behavior depends on the device audio stack and requires validation on target hardware.

### FR-11 Playback focus and background service

Requirement: playback responds to audio focus changes, completion callbacks fire on every path, and the session can continue in the foreground with a stop action.

Implementation: `audio/AudioPlayer` requests `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, stops on focus loss, uses a per-playback cancel token and calls `onDone` in `finally`. `InterpreterService` runs as a foreground service with notification stop.

Verification: build and emulator tests; service start and stop are observed during listen UI tests. Focus behavior requires a device with competing audio.

### FR-12 On-demand model extraction and memory release

Requirement: only the models needed for the active pair are extracted and kept in memory.

Implementation: `manifest.json` v2 groups files as `shared`, `asr:<pack>`, `tts:<lang>` and `mt:<direction>`. `ModelStore.ensureForPair` extracts missing files with size and SHA-256 validation. `Pipeline` calls `asr.retain`, `mt.retainForPair` and `tts.retain`.

Verification: manifest check reports 443 files and 2,311.4 MiB. Emulator tests switch across multiple pairs including zh/en, zh/uz, en/uz, en/ru, en/ja, en/de, en/es and en/fr. Memory is measured at 989 MB PSS for zh/en and 1,263 MB for zh/ja.

### FR-13 Translation quality across all pairs

Requirement: any two of the nine languages should produce usable translations. Slower inference is acceptable if quality improves.

Implementation: 16 dedicated bilingual models around English. Non-English pairs pivot through English using dedicated models on both legs. `MtEngine` uses beam width 4 for every direction, length-normalized scoring, English contraction expansion, phrase correction tables for en-ja, en-uz and uz-en, and output cleanup.

Verification: benchmark of 72 language pairs from a 27-sentence corpus (three sentences in each of nine languages), scored with chrF. Average 88.0, up from 60.1 with the previous shared-model, greedy-decoding configuration. Per-target averages: de 100.0, ja 98.3, ru 97.6, uz 95.1, es 85.6, fr 85.2, zh 82.0, en 76.3, uk 71.6.

### FR-14 Interface and accessibility

Requirement: a modern, consistent interface in light and dark themes, with readable labels and accessible descriptions for controls.

Implementation: programmatic views in `MainActivity` and `ui/Ui`; bottom navigation for the three modes; circular microphone control with a pulse ring; split conversation screen; bottom sheets; vector icons; ripple feedback; `contentDescription` on actionable controls; system night mode selection.

Verification: UI tests locate controls by content description and assert state transitions. Screenshots of light and dark themes are in `docs/screenshots/`.

### FR-15 Reproducible build and packaging

Requirement: the app builds without Gradle and produces aligned, signed APKs for arm64 and x86_64.

Implementation: `scripts/build_apk.sh` runs `aapt2`, `javac`, `d8`, stored-asset packaging, `zipalign -P 16` and `apksigner` v1/v2/v3. `scripts/build_native.sh` builds the JNI library; `scripts/prepare_assets.py` builds the manifest.

Verification: both ABI builds complete; `zipalign -c -P 16` and `apksigner verify` pass.

## 3. Non-functional requirements

| Area | Requirement | Implementation |
|---|---|---|
| Offline operation | No network permission and no network calls | Manifest permissions: `RECORD_AUDIO`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK` |
| Model integrity | Detects truncated or corrupted extracted files | Size and SHA-256 validation in `ModelStore`; failed files are removed and re-extracted |
| Reliability | No stalled worker or stuck playback state | State reset in `finally`; bounded queues drop instead of block; `AudioPlayer.onDone` always runs |
| Compatibility | Android 8.0+ (API 26), target API 34 | `minSdkVersion 26`, `targetSdkVersion 34`; arm64-v8a and x86_64 |
| Size | All languages included in one APK | 2.28 GiB APK; 2,311.4 MiB models; 349–728 MiB extracted per pair |
| Latency | Acceptable for conversation on target hardware | Measured on an x86_64 Android 13 emulator: MT median 2.59 s, TTS median 4.04 s, end-of-utterance to ready median 8.57 s |
| Memory | Runs within the budget of an 8 GB phone | Measured PSS 989 MB (zh/en) and 1,263 MB (zh/ja) on the emulator |

## 4. Implementation map

| Area | Main files |
|---|---|
| Audio capture and echo control | `Pipeline.java`, `audio/AudioPlayer.java`, `core/Vad.java` |
| Language gate and arbitration | `core/LanguageGate.java`, `core/ScriptCheck.java`, `core/LangArbiter.java` |
| Streaming recognition | `Pipeline.java`, `asr/*`, `native/tinyasr_jni.c` |
| Translation | `mt/MtEngine.java`, `mt/Tokenizer.java`, `core/Langs.java` |
| Speech synthesis | `tts/TtsEngine.java` |
| Push-to-talk | `Pipeline.java`, `MainActivity.java` |
| Cancellation | `Pipeline.java`, `audio/AudioPlayer.java`, `MainActivity.java` |
| Model packaging | `ModelStore.java`, `scripts/prepare_assets.py` |
| Interface | `MainActivity.java`, `ui/Ui.java`, `res/drawable/*` |
| Background execution | `InterpreterService.java` |
| Tests | `tests/run_unit_tests.sh`, `tests/run_emulator_tests.sh`, `tests/run_ui_tests.py`, `tests/tts_roundtrip.py`, `tests/make_fixtures.py`, `tests/score_mt_eval.py` |

## 5. Known constraints

- AEC, echo suppression and barge-in depend on the device audio hardware and are not verified on physical devices in this repository.
- The Japanese TTS voice has low back-recognition accuracy because of the espeak frontend; translation text is unaffected.
- MT decoders do not use a KV cache, so each beam step re-runs the decoder. This is a latency cost accepted for translation quality in 0.5.0.
- Uzbek long-form translation quality is bounded by the HPLT model; common conversational phrases are corrected by explicit tables.
