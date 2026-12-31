# Architecture

This document describes the design of LocalInterp 0.5.0: how audio moves through the app, where language decisions are made, how the three modes differ, and how resources and threads are managed.

## 1. System overview

The app is a single Android process with one `Activity` (`MainActivity`) and one foreground `Service` (`InterpreterService`). All recognition, translation and synthesis run on the device using models stored inside the APK.

```
AudioRecord (16 kHz, mono, PCM16)
  -> Silero VAD
  -> LanguageGate
  -> TinyASR streaming session
  -> LangArbiter (replay with the other language pack when needed)
  -> MtEngine (ONNX Runtime Java)
  -> TtsEngine (sherpa-onnx, Piper VITS int8)
  -> AudioTrack
```

The same pipeline serves all three modes. They differ in how the source language and utterance boundaries are chosen:

| Mode | Source language | Utterance boundaries | Playback |
|---|---|---|---|
| Continuous interpretation (同传) | Automatic, restricted to the selected pair A/B | VAD, end-of-utterance model, silence and length limits | Half-duplex with echo guard; optional AEC-gated barge-in |
| Face-to-face conversation (面对面对话) | Fixed by the pressed side | Button press starts capture; release ends it; VAD trims silence | The microphone is closed before synthesis and playback |
| Text (文本) | Explicit A to B or B to A | None | Optional, on a worker thread |

## 2. Source layout

| Path | Contents |
|---|---|
| `app/src/main/java/com/shixiuhai/localinterp/MainActivity.java` | UI construction, touch handling, state rendering, language picker, settings sheet, debug WAV dialog, test entry points |
| `app/src/main/java/com/shixiuhai/localinterp/Pipeline.java` | Capture, ASR, translation, synthesis and playback workers; `AsrStream`; half-duplex state; cancellation; test runners |
| `app/src/main/java/com/shixiuhai/localinterp/InterpreterService.java` | Foreground service with microphone and media playback types, plus a stop action in the notification |
| `app/src/main/java/com/shixiuhai/localinterp/ModelStore.java` | Reads `manifest.json`, plans per-pair extraction, validates size and SHA-256 |
| `core/` | `Langs` (language registry and routing), `LanguageGate`, `ScriptCheck`, `LangArbiter`, `Vad`, `Segment` |
| `asr/` | TinyASR JNI wrapper, model/session loading, event parsing |
| `mt/` | `MtEngine` (model cache, beam search, pivot, text normalization), `Tokenizer` |
| `tts/` | `TtsEngine` (sherpa-onnx `OfflineTts` per voice) |
| `audio/` | `AudioPlayer` (AudioFocus, cancellation, completion callback), `WavUtils` |
| `ui/` | Light/dark palette, drawables, typography and icons |
| `native/tinyasr_jni.c` | JNI bridge to TinyASR and tinylid |
| `scripts/` | Third-party fetch, native build, asset manifest, model conversion, APK build |
| `tests/` | JVM unit tests, emulator end-to-end tests, UI tests, fixtures, MT benchmark corpus and scorer |

## 3. Audio capture and voice activity detection

Continuous capture uses `AudioRecord` with `VOICE_RECOGNITION`, 16 kHz, mono, PCM16, and a buffer of at least two seconds. Audio is processed in 200 ms blocks (3200 samples). `AcousticEchoCanceler` is created from the audio session and enabled when the device provides it; its availability is recorded in `aecEnabled`.

`core/Vad` runs Silero VAD through ONNX Runtime. Each inference consumes 64 samples of retained context followed by a 512-sample window, together with the persistent state tensor (`[2, 1, 128]`) and the sample-rate scalar. A block is treated as speech when the maximum probability is at least 0.5.

The capture queue holds 64 blocks. If the consumer falls behind, new blocks are dropped rather than blocking the audio thread.

## 4. Language selection and arbitration

Continuous mode must decide between the two languages of the global pair. This is done in two stages.

### 4.1 LanguageGate

`LanguageGate` buffers incoming audio while the session is idle and collects VAD speech decisions. A decision is made when one of these conditions is met:

- at least 1.0 s of speech has been buffered;
- a pause follows at least 150 ms of speech;
- 2.5 s have elapsed.

`tinylid` is evaluated only for the two candidates A and B. A language is accepted when its probability is at least 0.30, or when it is at least 0.05 and the other candidate is below 0.75 times that value. Short utterances (150–450 ms of speech) still go through LID with a stricter rule (at least 0.10 and the same 0.75 ratio); otherwise the gate falls back to the previous language or the default language A. The decision records an `uncertain` flag when it is a fallback or the winning probability is below 0.60.

The buffered audio is passed to the first TinyASR session so no speech is lost while the decision is made.

### 4.2 Streaming session and replay

`Pipeline.AsrStream` owns the TinyASR session. TinyASR emits partial, commit, replace and end-of-utterance events; the stream tracks committed text, partial text and the latest word end time. A session ends when any of the following occurs:

- EOU probability exceeds 0.5;
- silence reaches 0.9 s for Chinese or 1.2 s for other languages after text exists;
- committed text reaches 120 characters;
- the session reaches 8 s with text;
- 3.5 s pass with no text;
- the stream is flushed on stop.

Up to 15 s of utterance audio is retained. Word-timing coverage is defined as the last word end time divided by the utterance duration. Correct recognition typically covers 0.7–0.95 of the utterance, while a wrong language pack usually produces a short hallucination with coverage below 0.3.

When the primary result is empty, fails the script check, has coverage below 0.45, or came from an uncertain gate decision, the buffered utterance is transcribed again with a fresh session in the other language pack. `LangArbiter` then chooses between the two results:

1. If one result is empty, use the other.
2. If only one result matches the expected script, use that result.
3. If neither matches, use the higher coverage.
4. If both match, switch to the alternate only when its coverage exceeds the primary by at least 0.15.

The selected language is written back to the gate as the previous language. Text length is intentionally not used as a selection criterion. All session fields are reset in `finally` blocks, including on exceptions and flush errors.

`ScriptCheck` defines the expected script per language: Han characters for Chinese; Han and kana for Japanese; Cyrillic for Russian and Ukrainian; Latin or Cyrillic for Uzbek; Latin for the remaining languages. Numerals are accepted in every script.

## 5. Half-duplex playback and barge-in

Playback and recognition do not run at the same time by default.

- When `AsrStream` finishes a segment, the ASR loop sets `muteMic`, clears the capture queue and queues the segment for translation and synthesis.
- While `muteMic` is set, captured blocks are discarded. The microphone stays closed while translated segments remain queued, and for 400 ms after playback finishes.
- Before playback starts, the capture queue is cleared again.

Barge-in is opt-in and requires a working AEC. `maybeBargeIn` runs on a separate VAD instance while the microphone is muted and TTS is playing. It skips the first block, maintains an exponential moving average of the echo energy, and triggers only after two consecutive 200 ms blocks with VAD at least 0.80 and RMS at least `max(0.055, baseline * 2.2)`. When it triggers, playback stops, queues are cleared, a 320 ms guard is applied, and the buffered audio is not fed back into recognition.

## 6. Cancellation and generations

Every listen turn has a generation number (`listenTurnGen`) and every push-to-talk round has one (`pttGeneration`). Starting a new turn or round increments the corresponding value.

`deliverSegment` checks the generation after recognition, after translation, after synthesis and before posting or playing a segment. A cancelled turn therefore stops before any further model work, UI update or playback. `cancelCurrentTurn` clears the translation queue, stops playback, re-enables the microphone after a 300 ms guard, and leaves the session running. `AudioPlayer` uses a per-playback cancel token; its completion callback runs in `finally` so waiting workers are released on cancellation or error.

## 7. Push-to-talk

The conversation screen is split into two halves: the top half belongs to the other speaker (language B) and can be rotated 180 degrees; the bottom half belongs to the user (language A).

Pressing a side's button calls `startPushToTalk(srcLang)`:

- any continuous session and current playback are stopped;
- `pttGeneration` is incremented and `pttHolding` becomes true;
- a capture thread records 100 ms chunks with AEC when available;
- VAD marks the first and last voiced chunks.

Releasing calls `finishPushToTalk()`. The capture loop trims the recording to the voiced range and enqueues a job if at least 100 ms of speech was detected; otherwise it reports that no speech was heard. Capture stops automatically after 30 s.

A single worker thread processes jobs. It uses `AsrStream` with `ptt=true`, which bypasses the language gate and silence segmentation, then calls the same `deliverSegment` path as continuous mode. Because the source language is fixed by the button, recognition does not depend on LID.

Interaction details:

- Moving the finger at least 18 dp outside the pressed button arms cancellation; releasing then calls `cancelPushToTalk()` and no job is created.
- While a round is recognizing, translating, synthesizing or speaking, the initiating side's button becomes a cancel button that calls `cancelCurrentPtt()`. The opposite side can still be pressed to start a new round; the old generation is invalidated.
- Busy and holding state is reported to the UI through `Listener.onPttState(holding, busy, lang)`, so only the active side is highlighted.

## 8. Delivery order

`deliverSegment` produces output in this order:

1. `Listener.onRecognized(src, text)`: the speaking side displays the recognized source text.
2. Translation.
3. `Listener.onTranslated(src, tgt, source, translation)`: the other side displays the translation.
4. Speech synthesis, if enabled.
5. `Segment` posted to the transcript, including timings and sample count.
6. Playback, if enabled.

The same order is used by continuous mode and PTT, so the UI shows text before audio is ready.

## 9. Translation

### 9.1 Routing

The nine languages form a star around English. Each non-English language has a dedicated model in both directions, giving 16 directions:

`zh-en`, `en-zh`, `uz-en`, `en-uz`, `ja-en`, `en-ja`, `fr-en`, `en-fr`, `es-en`, `en-es`, `de-en`, `en-de`, `ru-en`, `en-ru`, `uk-en`, `en-uk`.

A translation between English and another language uses one model. A translation between two non-English languages runs `src -> en -> tgt`, using dedicated models on both legs. `Langs.mtDirections(a, b)` returns the directions needed for the current pair, and `MtEngine.retainForPair` releases directions that are no longer needed.

### 9.2 Decoding

All directions use beam search with width 4. The exported decoders have a fixed batch size of 1, so each beam is decoded separately. Scores are length-normalized. A hypothesis finishes at EOS; search stops when four hypotheses are complete and the best finished score is at least the best active score. A repeated-token guard prevents loops. The encoder input is truncated at 128 tokens and the output is capped at 96 new tokens.

### 9.3 Text normalization

- English contractions are expanded for every English-source direction.
- Phrase tables correct common conversational expressions for `en-ja`, `en-uz` and `uz-en`. They are applied inside `translateDirect`, so they also apply to the second leg of a pivot translation.
- Output cleanup removes wrapping quotes and collapses duplicated comma-separated phrases.

### 9.4 Tokenizer

`mt/Tokenizer` is a pure Java Unigram tokenizer. It applies NFKC normalization, Metaspace preprocessing and Viterbi segmentation, and reads `tokenizer.json` files whose normalizer is recorded as `Precompiled`, which older tokenizer libraries cannot parse. Token IDs are checked against the exported vocabularies by the JVM tests.

## 10. Speech synthesis

`TtsEngine` uses sherpa-onnx 1.13.8 `OfflineTts` with one Piper VITS int8 voice per language. Chinese uses a pinyin lexicon and rule FSTs (`phone.fst`, `date.fst`, `number.fst`). The other eight voices use the bundled `espeak-ng-data` frontend and `tokens.txt`. Text is split into chunks of at most 80 characters; synthesized chunks are joined with about 83 ms of silence. Output is mono float PCM at 22.05 kHz.

The Japanese voice is known to have poor intelligibility because sherpa-onnx 1.13.8 routes it through the espeak frontend. Translation into Japanese is not affected.

## 11. Model packaging and lifetime

`manifest.json` version 2 lists every asset with its output path, size, SHA-256 and group:

- `shared`: tinylid, Silero VAD, tinypar, espeak-ng-data;
- `asr:<pack>`: six TinyASR packs;
- `tts:<lang>`: nine voices and their support files;
- `mt:<direction>`: sixteen translation directions.

The manifest covers 443 files and 2,311.4 MiB uncompressed. Assets are stored uncompressed in the APK. `ModelStore.ensureForPair` extracts only the groups required by the active pair into app-private storage, writes to a temporary file, checks size and SHA-256, and renames on success. Existing files are checked by size; corrupted files are removed and extracted again.

`Pipeline` retains only the ASR packs, TTS voices and MT directions needed by the current pair. `ModelStore.planForPair` reports the extraction size before the first use of a pair.

## 12. UI architecture

The UI is built programmatically without XML layouts, AndroidX or Gradle. `ui/Ui` provides light and dark palettes based on the system night mode. `MainActivity` builds the top bar, the global language-pair control, the three mode panels and the bottom navigation, and renders pipeline state on the main thread.

Details of screen structure, interaction states and accessibility labels are in [docs/ui.md](ui.md).

## 13. Threads and lifecycle

| Thread | Role |
|---|---|
| `audio-capture` | Reads `AudioRecord`, applies mute/echo guard, feeds VAD and gate or barge-in detector |
| `asr-worker` | Runs `AsrStream` and emits segments |
| `mt-tts-worker` | Translates, synthesizes, posts segments and plays audio for continuous mode |
| `ptt-capture` | One thread per button press; records and trims audio |
| `ptt-worker` | Single daemon thread processing PTT jobs |
| `tts-player` | One thread per playback with its own cancel token |
| `auto-*` | Deterministic test runners started by `am start` extras |

Shared flags are `volatile`: `running`, `stopRequested`, `muteMic`, `ttsPlaying`, `pttHolding`, `pttAbort`, `aecEnabled`, and the generation counters. Queues are bounded `ArrayBlockingQueue`s. Stopping the pipeline uses a poison sentinel and joins the workers.

`InterpreterService` runs in the foreground with `microphone` and `mediaPlayback` service types. Its notification includes a stop action that sends `ACTION_STOP` back to the service.

## 14. Test interface

`MainActivity` accepts `am start` string extras for deterministic runs without a microphone:

| Extra | Function |
|---|---|
| `autotest=file` | Run a WAV file through gate, ASR, arbitration, MT and TTS; write a log and output WAV |
| `autotest=ptt` | Run a WAV file through the fixed-language PTT path |
| `autotest=text` | Translate and optionally synthesize text |
| `autotest=tts` | Synthesize source text only |
| `autotest=mteval` | Translate the evaluation corpus across all 72 language pairs and write a TSV |

`pairA`, `pairB`, `wav`, `src`, `text`, `lock` and `tts` extras select the inputs. These paths exercise the same production engines used by the interactive UI and are used by `tests/run_emulator_tests.sh`.
