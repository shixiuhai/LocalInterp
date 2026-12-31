package com.shixiuhai.localinterp;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AudioEffect;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.shixiuhai.localinterp.asr.AsrEngine;
import com.shixiuhai.localinterp.asr.AsrEvents;
import com.shixiuhai.localinterp.audio.AudioPlayer;
import com.shixiuhai.localinterp.audio.WavUtils;
import com.shixiuhai.localinterp.core.LanguageGate;
import com.shixiuhai.localinterp.core.Langs;
import com.shixiuhai.localinterp.core.Segment;
import com.shixiuhai.localinterp.core.Vad;
import com.shixiuhai.localinterp.mt.MtEngine;
import com.shixiuhai.localinterp.tts.TtsEngine;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Orchestrates the offline pipeline: LanguageGate -> TinyASR -> OPUS-MT (ONNX Runtime) -> Piper.
 * The active language pair is global (pairA <-> pairB); every utterance is auto-detected between
 * the two languages in that pair and translated into the other one.
 */
public final class Pipeline {

    public interface Listener {
        void onStatus(String status);
        void onPartial(String text, String lang);
        void onSegment(Segment segment);
        void onError(String message);
    }

    public static final int MODE_LISTEN = 0;
    public static final int MODE_CONVERSATION = 1;
    public static final String LOCK_AUTO = "auto";

    private static final int LID_THRESHOLD_MILLI = 300;

    private static Pipeline instance;

    private final Context app;
    private final ModelStore store;
    private final AsrEngine asr;
    private final MtEngine mt;
    private final TtsEngine tts;
    private final AudioPlayer player;
    private Vad vad;
    private boolean vadTried;
    private Vad bargeVad;
    private boolean bargeVadTried;
    private volatile boolean bargeInEnabled = true;
    private volatile boolean aecEnabled;
    private volatile boolean bargeReset = true;
    private volatile long echoGuardUntilMs;
    private int bargeSkip;
    private int bargeSpeechRun;
    private boolean echoInit;
    private float echoRms;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile Listener listener;
    private volatile boolean running;
    private volatile boolean stopRequested;
    private volatile boolean muteMic;
    private volatile boolean ttsPlaying;
    private volatile boolean ttsEnabled = true;
    private volatile boolean playAudio = true;
    private volatile File saveDir;
    private volatile String lockedLang = LOCK_AUTO;
    private volatile int mode = MODE_LISTEN;
    private volatile String pairA = Langs.ZH;
    private volatile String pairB = Langs.EN;

    private Thread audioThread;
    private Thread asrThread;
    private Thread mtThread;
    private final ArrayBlockingQueue<float[]> audioQueue = new ArrayBlockingQueue<>(64);
    private final ArrayBlockingQueue<Pending> mtQueue = new ArrayBlockingQueue<>(8);
    private static final Pending POISON = new Pending(-1, null, null, 0);
    private int nextSegmentId = 0;

    private Pipeline(Context context) {
        this.app = context.getApplicationContext();
        this.store = new ModelStore(this.app);
        this.asr = new AsrEngine(store.getRoot(), 4);
        this.mt = new MtEngine(store.getRoot(), 2);
        this.tts = new TtsEngine(store.getRoot(), 2);
        this.player = new AudioPlayer(this.app);
    }

    public static synchronized Pipeline get(Context context) {
        if (instance == null) instance = new Pipeline(context);
        return instance;
    }

    public ModelStore getStore() {
        return store;
    }

    private synchronized Vad ensureVad() {
        if (!vadTried) {
            vadTried = true;
            File f = new File(store.getRoot(), "tinyasr/silero_vad.onnx");
            if (f.isFile()) {
                try {
                    vad = Vad.load(f);
                } catch (Exception ignored) {
                    vad = null;
                }
            }
        }
        return vad;
    }

    private synchronized Vad ensureBargeVad() {
        if (!bargeVadTried) {
            bargeVadTried = true;
            File f = new File(store.getRoot(), "tinyasr/silero_vad.onnx");
            if (f.isFile()) {
                try {
                    bargeVad = Vad.load(f);
                } catch (Exception ignored) {
                    bargeVad = null;
                }
            }
        }
        return bargeVad;
    }

    /**
     * Voice barge-in while TTS is playing. Playback audio is NEVER forwarded to ASR: this path
     * only inspects the muted microphone stream with a dedicated Silero VAD instance. Barge-in
     * requires a working AcousticEchoCanceler and a chunk that is clearly louder than the residual
     * echo baseline, so speaker output cannot trigger itself and get re-transcribed. On trigger the
     * player is stopped, the queue is cleared and a short echo guard resumes clean listening.
     */
    private void maybeBargeIn(float[] chunk) {
        if (!bargeInEnabled || !aecEnabled || bargeVad == null) return;
        if (bargeReset) {
            bargeVad.reset();
            bargeSkip = 0;
            bargeSpeechRun = 0;
            echoInit = false;
            echoRms = 0f;
            bargeReset = false;
        }
        if (bargeSkip < 1) {  // let the echo canceller / speaker path settle for one 200 ms block
            bargeSkip++;
            return;
        }
        float rms = LanguageGate.rms(chunk, 0, chunk.length);
        float base = echoInit ? echoRms : rms;
        float loudThreshold = Math.max(0.055f, base * 2.2f);
        boolean louderThanEcho = rms >= loudThreshold;
        float prob = bargeVad.add(chunk);
        if (louderThanEcho && prob >= 0.80f) {
            bargeSpeechRun++;
            if (bargeSpeechRun >= 2) {  // 400 ms of speech clearly above the residual echo
                bargeSpeechRun = 0;
                bargeSkip = 0;
                bargeReset = true;
                echoInit = false;
                echoRms = 0f;
                echoGuardUntilMs = SystemClock.uptimeMillis() + 320L;
                ttsPlaying = false;
                muteMic = false;
                audioQueue.clear();
                player.stop();
                postStatus("已打断播报，继续听…");
                return;
            }
        } else {
            bargeSpeechRun = 0;
        }
        if (!echoInit) {
            echoInit = true;
            echoRms = rms;
        } else {
            echoRms = echoRms * 0.85f + rms * 0.15f;
        }
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void setTtsEnabled(boolean enabled) {
        this.ttsEnabled = enabled;
    }

    /** Voice barge-in: speaking while TTS is playing stops playback and resumes listening. */
    public void setBargeInEnabled(boolean enabled) {
        this.bargeInEnabled = enabled;
    }

    public boolean isBargeInEnabled() {
        return bargeInEnabled;
    }

    public boolean isAecEnabled() {
        return aecEnabled;
    }

    public boolean isRunning() {
        return running;
    }

    public String getLockedLang() {
        return lockedLang;
    }

    public int getMode() {
        return mode;
    }

    public String getPairA() {
        return pairA;
    }

    public String getPairB() {
        return pairB;
    }

    public void setPair(String a, String b) {
        if (!Langs.has(a)) a = Langs.ZH;
        if (!Langs.has(b)) b = Langs.EN;
        if (a.equals(b)) b = Langs.other(a, Langs.EN.equals(a) ? Langs.ZH : Langs.EN, a);
        this.pairA = a;
        this.pairB = b;
    }

    private static final class Pending {
        final int id;
        final String lang;
        final String text;
        final long eouAtMs;

        Pending(int id, String lang, String text, long eouAtMs) {
            this.id = id;
            this.lang = lang;
            this.text = text;
            this.eouAtMs = eouAtMs;
        }
    }

    // ---------------------------------------------------------------- microphone session

    public synchronized void startMic(int mode, String lockedLang, boolean ttsOn) {
        startMic(mode, pairA, pairB, lockedLang, ttsOn);
    }

    public synchronized void startMic(int mode, String pairA, String pairB, String lockedLang, boolean ttsOn) {
        if (running) stop();
        setPair(pairA, pairB);
        this.mode = mode;
        this.lockedLang = lockedLang == null ? LOCK_AUTO : lockedLang;
        this.ttsEnabled = ttsOn;
        this.playAudio = true;
        this.saveDir = null;
        this.running = true;
        this.stopRequested = false;
        this.muteMic = false;
        this.ttsPlaying = false;
        this.echoGuardUntilMs = 0L;
        this.nextSegmentId = 0;
        audioQueue.clear();
        mtQueue.clear();
        ensureBargeVad();
        asr.retain(this.pairA, this.pairB);
        mt.retainForPair(this.pairA, this.pairB);
        Set<String> pairLangs = new HashSet<>();
        pairLangs.add(this.pairA);
        pairLangs.add(this.pairB);
        tts.retain(pairLangs);
        audioThread = new Thread(this::audioLoop, "audio-capture");
        asrThread = new Thread(this::asrLoop, "asr-worker");
        mtThread = new Thread(this::mtLoop, "mt-tts-worker");
        audioThread.start();
        asrThread.start();
        mtThread.start();
    }

    private void audioLoop() {
        AudioRecord record = null;
        AcousticEchoCanceler aec = null;
        try {
            int minBuf = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) minBuf = 16000 * 2 * 2;
            record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuf * 4, 16000 * 2 * 2));
            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                postError("麦克风初始化失败（AudioRecord state=" + record.getState() + "）");
                running = false;
                return;
            }
            record.startRecording();
            aecEnabled = false;
            try {
                if (AcousticEchoCanceler.isAvailable()) {
                    aec = AcousticEchoCanceler.create(record.getAudioSessionId());
                    if (aec != null) {
                        aecEnabled = aec.setEnabled(true) == AudioEffect.SUCCESS;
                    }
                }
            } catch (Exception ignored) {
                aecEnabled = false;
            }
            short[] buf = new short[3200];  // 200 ms
            while (running && !stopRequested) {
                int n = record.read(buf, 0, buf.length);
                if (n <= 0) continue;
                float[] chunk = new float[n];
                for (int i = 0; i < n; i++) chunk[i] = buf[i] / 32768.0f;
                if (muteMic) {
                    if (ttsPlaying) maybeBargeIn(chunk);
                    continue;
                }
                if (SystemClock.uptimeMillis() < echoGuardUntilMs) {
                    // Post-playback echo tail: never let the speaker's voice enter ASR.
                    continue;
                }
                if (!audioQueue.offer(chunk)) {
                    // bounded queue full: drop this chunk instead of blocking the recorder
                }
            }
        } catch (SecurityException e) {
            postError("没有麦克风权限: " + e.getMessage());
            running = false;
        } catch (Exception e) {
            postError("录音失败: " + e.getMessage());
            running = false;
        } finally {
            aecEnabled = false;
            if (aec != null) {
                try {
                    aec.release();
                } catch (Exception ignored) {
                }
            }
            if (record != null) {
                try {
                    record.stop();
                } catch (Exception ignored) {
                }
                try {
                    record.release();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void asrLoop() {
        try {
            if (!asr.isLoaded()) {
                postStatus("正在加载识别模型…");
                asr.ensureLoaded();
            }
            postStatus(mode == MODE_CONVERSATION ? "正在听对话…" : "正在听…");
            Vad activeVad = ensureVad();
            if (activeVad != null) activeVad.reset();
            AsrStream stream = new AsrStream(pairA, pairB, lockedLang, activeVad, new AsrSink() {
                @Override
                public void onStatus(String s) {
                    postStatus(s);
                }

                @Override
                public void onPartial(String lang, String text) {
                    postPartial(text, lang);
                }

                @Override
                public void onLanguage(String lang) {
                }

                @Override
                public void onSegment(String lang, String text, long eouAtMs) {
                    // Half-duplex turns: from the end of an utterance through translation, TTS
                    // playback and the echo tail, microphone audio is never fed to ASR. This stops
                    // the app's own voice from being recognized and looping back as new input.
                    muteMic = true;
                    audioQueue.clear();
                    int id = nextSegmentId++;
                    if (!mtQueue.offer(new Pending(id, lang, text, eouAtMs))) {
                        // drop the oldest to keep the newest utterance
                        mtQueue.poll();
                        mtQueue.offer(new Pending(id, lang, text, eouAtMs));
                    }
                }
            });
            while (running && !stopRequested) {
                float[] chunk = audioQueue.poll(100, TimeUnit.MILLISECONDS);
                if (chunk == null) continue;
                try {
                    stream.pushAudio(chunk);
                } catch (Exception e) {
                    postError("识别出错: " + e.getMessage());
                }
            }
            try {
                stream.flush();
            } catch (Exception e) {
                postError("收尾出错: " + e.getMessage());
            }
            mtQueue.offer(POISON);
        } catch (Exception e) {
            postError("识别引擎启动失败: " + e.getMessage());
            mtQueue.offer(POISON);
        }
    }

    private void mtLoop() {
        try {
            while (true) {
                Pending p = mtQueue.take();
                if (p.id < 0) break;
                try {
                    processPending(p);
                } catch (Exception e) {
                    muteMic = false;
                    postError("翻译/播报失败: " + e.getMessage());
                }
            }
        } catch (InterruptedException ignored) {
        }
    }

    private void processPending(Pending p) {
        String a = pairA;
        String b = pairB;
        String src = Langs.has(p.lang) ? p.lang : a;
        String tgt = Langs.other(a, b, src);
        boolean played = false;
        try {
            long t0 = System.currentTimeMillis();
            postStatus("正在翻译…");
            String trans;
            String note = "";
            try {
                trans = mt.translate(p.text, src, tgt);
            } catch (Exception e) {
                trans = p.text;
                note = "mt-error";
            }
            long mtMs = System.currentTimeMillis() - t0;

            long t1 = System.currentTimeMillis();
            TtsEngine.Result audio = null;
            if (ttsEnabled) {
                postStatus("正在合成语音…");
                try {
                    audio = tts.synthesize(trans, tgt, 1.0f);
                } catch (Exception e) {
                    note = note.isEmpty() ? "tts-error" : note + "+tts-error";
                }
            }
            long ttsMs = System.currentTimeMillis() - t1;
            long e2e = System.currentTimeMillis() - p.eouAtMs;
            int samples = audio == null ? 0 : audio.samples.length;

            if (playAudio && audio != null && audio.samples.length > 0) {
                audioQueue.clear();
                bargeReset = true;
                ttsPlaying = true;
                played = true;
                final CountDownLatch latch = new CountDownLatch(1);
                long waitMs = Math.min(20000, (long) (audio.samples.length * 1000L / Math.max(1, audio.sampleRate) + 3000));
                try {
                    player.play(audio.samples, audio.sampleRate, () -> {
                        latch.countDown();
                    });
                    latch.await(waitMs, TimeUnit.MILLISECONDS);
                } catch (InterruptedException ignored) {
                } finally {
                    ttsPlaying = false;
                }
            }
            if (saveDir != null && audio != null && audio.samples.length > 0) {
                try {
                    WavUtils.writeWav(new File(saveDir, "segment_" + p.id + "_" + tgt + ".wav"),
                            audio.samples, audio.sampleRate);
                } catch (IOException ignored) {
                }
            }
            Segment seg = new Segment(p.id, src, tgt, p.text, trans, mtMs, ttsMs, e2e, samples, note);
            postSegment(seg);
        } finally {
            ttsPlaying = false;
            if (played) {
                // Drop the speaker's echo tail before letting the microphone feed ASR again.
                echoGuardUntilMs = SystemClock.uptimeMillis() + 400L;
            }
            // Keep turns half-duplex until every queued segment has been spoken.
            muteMic = !mtQueue.isEmpty();
        }
        if (running && !stopRequested) {
            postStatus(mode == MODE_CONVERSATION ? "正在听对话…" : "正在听…");
        }
    }

    public synchronized void stop() {
        if (!running && audioThread == null && asrThread == null && mtThread == null) {
            player.stop();
            return;
        }
        running = false;
        stopRequested = true;
        player.stop();
        ttsPlaying = false;
        muteMic = false;
        if (audioThread != null) {
            audioThread.interrupt();
            joinQuietly(audioThread, 1500);
            audioThread = null;
        }
        if (asrThread != null) {
            asrThread.interrupt();
            joinQuietly(asrThread, 3000);
            asrThread = null;
        }
        mtQueue.offer(POISON);
        if (mtThread != null) {
            joinQuietly(mtThread, 5000);
            mtThread = null;
        }
        player.stop();
        audioQueue.clear();
        mtQueue.clear();
        ttsPlaying = false;
        muteMic = false;
    }

    private static void joinQuietly(Thread t, long ms) {
        try {
            t.join(ms);
        } catch (InterruptedException ignored) {
        }
    }

    // ---------------------------------------------------------------- ASR stream

    private interface AsrSink {
        void onStatus(String s);
        void onPartial(String lang, String text);
        void onLanguage(String lang);
        void onSegment(String lang, String text, long eouAtMs);
    }

    private final class AsrStream {

        private final String pairA;
        private final String pairB;
        private final String locked;
        private final LanguageGate gate;
        private final AsrSink sink;
        private long session;
        private String lang;
        private final List<AsrEvents.Word> committed = new ArrayList<>();
        private List<AsrEvents.Word> partial;
        private String replaced;
        private long sessionStartMs;
        private long lastTextMs;
        private long eouAtMs;
        private int chunkSamples;
        private final float[] feed = new float[32768];
        private int feedLen;
        private boolean finishing;
        private int silenceRun;
        private int pauseLimitSamples;

        AsrStream(String pairA, String pairB, String locked, Vad activeVad, AsrSink sink) {
            this.pairA = pairA;
            this.pairB = pairB;
            this.locked = locked == null ? LOCK_AUTO : locked;
            this.sink = sink;
            LanguageGate.Speech speech = activeVad == null ? null : activeVad::isSpeech;
            this.gate = new LanguageGate(asr::lidPredict,
                    new String[]{Langs.lidCode(pairA), Langs.lidCode(pairB)},
                    Langs.lidCode(pairA), 0.010f, LID_THRESHOLD_MILLI / 1000f, speech);
        }

        private String decodeLid(String lidCode) {
            if (lidCode == null) return null;
            if (Langs.lidCode(pairA).equals(lidCode)) return pairA;
            if (Langs.lidCode(pairB).equals(lidCode)) return pairB;
            return null;
        }

        void pushAudio(float[] chunk) {
            if (chunk == null || chunk.length == 0) return;
            if (session == 0) {
                if (!LOCK_AUTO.equals(locked) && Langs.has(locked)) {
                    if (!gate.isSpeech(chunk)) return;
                    start(locked);
                    feedSamples(chunk, chunk.length);
                    lastTextMs = System.currentTimeMillis();
                } else {
                    LanguageGate.Decision d = gate.add(chunk);
                    if (d.ready) {
                        String decided = decodeLid(d.lang);
                        if (decided == null) decided = pairA;
                        start(decided);
                        sink.onStatus("检测到 " + Langs.name(decided)
                                + ("fallback".equals(d.reason) ? "（沿用上一句）" : ""));
                        feedSamples(d.audio, d.audio.length);
                        silenceRun = 0;
                    }
                }
            } else {
                boolean speech = gate.isSpeech(chunk);
                feedSamples(chunk, chunk.length);
                if (session != 0) {
                    silenceRun = speech ? 0 : silenceRun + chunk.length;
                    if (hasText()) lastTextMs = System.currentTimeMillis();
                    // Packs without an end-of-turn head end a sentence after a short silence; finish a
                    // little earlier than TinyASR's own 1.6 s silence so translation starts sooner.
                    if (silenceRun >= pauseLimitSamples && hasText()) {
                        finishAndEmit();
                    } else {
                        checkLimits();
                    }
                }
            }
        }

        private void start(String newLang) {
            try {
                this.lang = newLang;
                this.session = asr.newSession(newLang);
            } catch (Exception e) {
                this.session = 0;
                this.lang = null;
                gate.reset();
                throw new RuntimeException(e.getMessage(), e);
            }
            this.chunkSamples = Langs.ZH.equals(newLang) ? 10240 : 5120;  // 640 ms / 320 ms
            this.feedLen = 0;
            this.committed.clear();
            this.partial = null;
            this.replaced = null;
            this.sessionStartMs = System.currentTimeMillis();
            this.lastTextMs = sessionStartMs;
            this.eouAtMs = 0;
            this.finishing = false;
            this.silenceRun = 0;
            this.pauseLimitSamples = Langs.ZH.equals(newLang) ? 14400 : 19200;  // 0.9 s / 1.2 s
            sink.onLanguage(newLang);
        }

        private void feedSamples(float[] data, int len) {
            int off = 0;
            while (off < len && session != 0) {
                int n = Math.min(feed.length - feedLen, len - off);
                System.arraycopy(data, off, feed, feedLen, n);
                feedLen += n;
                off += n;
                while (feedLen >= chunkSamples && session != 0) {
                    pushChunk(chunkSamples);
                }
            }
        }

        private void pushChunk(int n) {
            String json = asr.push(session, feed, n);
            if (feedLen > n) System.arraycopy(feed, n, feed, 0, feedLen - n);
            feedLen -= n;
            handleEvents(json, false);
            checkLimits();
        }

        private void handleEvents(String json, boolean fromFinish) {
            if (json == null || json.length() < 2) return;
            List<AsrEvents.Event> events = AsrEvents.parse(json);
            boolean eou = false;
            for (AsrEvents.Event ev : events) {
                if ("commit".equals(ev.type)) {
                    committed.addAll(ev.words);
                    partial = null;
                    if (!ev.words.isEmpty()) lastTextMs = System.currentTimeMillis();
                } else if ("replace".equals(ev.type)) {
                    replaced = ev.text;
                } else if ("partial".equals(ev.type)) {
                    partial = ev.words;
                } else if ("eou".equals(ev.type)) {
                    if (!fromFinish && ev.eouP > 0.5f) {
                        eou = true;
                        eouAtMs = System.currentTimeMillis();
                    }
                }
            }
            if (!finishing) updatePartial();
            if (eou && !finishing) finishAndEmit();
        }

        private void collectOnly(String json) {
            if (json == null || json.length() < 2) return;
            for (AsrEvents.Event ev : AsrEvents.parse(json)) {
                if ("commit".equals(ev.type)) committed.addAll(ev.words);
                else if ("replace".equals(ev.type)) replaced = ev.text;
                else if ("partial".equals(ev.type) && partial == null) partial = ev.words;
            }
        }

        private boolean hasText() {
            return !AsrEvents.join(committed).trim().isEmpty()
                    || (replaced != null && !replaced.trim().isEmpty())
                    || (partial != null && !AsrEvents.join(partial).trim().isEmpty());
        }

        private void checkLimits() {
            if (session == 0 || finishing) return;
            String t = AsrEvents.join(committed).trim();
            long now = System.currentTimeMillis();
            long elapsed = now - sessionStartMs;
            boolean text = hasText();
            if (text) lastTextMs = now;
            if (text && (t.length() >= 120 || elapsed >= 8000)) {
                finishAndEmit();
            } else if (!text && now - lastTextMs >= 3500) {
                // Language gate picked a wrong language or noise only: release the session and re-arm
                // the gate so the next real utterance is detected instead of being swallowed.
                abortSession();
            }
        }

        private void updatePartial() {
            if (lang == null) return;
            String c = AsrEvents.join(committed);
            String p = partial == null ? "" : AsrEvents.join(partial);
            if (replaced != null && c.isEmpty() && p.isEmpty()) {
                sink.onPartial(lang, replaced);
                return;
            }
            String full;
            if (c.isEmpty()) full = p;
            else if (p.isEmpty()) full = c;
            else full = c + ((isCjk(c.charAt(c.length() - 1)) || (p.length() > 0 && isCjk(p.charAt(0)))) ? "" : " ") + p;
            sink.onPartial(lang, full);
        }

        private void resetState() {
            if (session != 0) {
                asr.freeSession(session);
                session = 0;
            }
            committed.clear();
            partial = null;
            replaced = null;
            lang = null;
            feedLen = 0;
            eouAtMs = 0;
            finishing = false;
            gate.reset();
        }

        private void abortSession() {
            if (session == 0 || finishing) return;
            finishing = true;
            String langOut = lang;
            try {
                resetState();
            } finally {
                finishing = false;
            }
            sink.onPartial(langOut, "");
        }

        private void finishAndEmit() {
            if (session == 0 || finishing) return;
            finishing = true;
            long eou = eouAtMs == 0 ? System.currentTimeMillis() : eouAtMs;
            String langOut = lang;
            String text = "";
            try {
                try {
                    if (feedLen > 0) {
                        String j = asr.push(session, feed, feedLen);
                        feedLen = 0;
                        collectOnly(j);
                    }
                    String fin = asr.finish(session);
                    collectOnly(fin);
                    text = (replaced != null && !replaced.trim().isEmpty() ? replaced : AsrEvents.join(committed)).trim();
                } catch (Exception ignored) {
                    text = (replaced != null && !replaced.trim().isEmpty() ? replaced : AsrEvents.join(committed)).trim();
                }
            } finally {
                resetState();
                finishing = false;
            }
            if (langOut != null) sink.onPartial(langOut, "");
            if (!text.isEmpty() && langOut != null) {
                sink.onSegment(langOut, text, eou);
            }
        }

        void flush() {
            if (session != 0) {
                finishAndEmit();
            } else if (LOCK_AUTO.equals(locked)) {
                LanguageGate.Decision d = gate.force();
                if (d.ready) {
                    String decided = decodeLid(d.lang);
                    if (decided == null) decided = pairA;
                    start(decided);
                    feedSamples(d.audio, d.audio.length);
                    if (session != 0) finishAndEmit();
                }
            }
        }
    }

    private static boolean isCjk(char c) {
        return (c >= 0x4e00 && c <= 0x9fff) || (c >= 0x3000 && c <= 0x303f)
                || (c >= 0xff00 && c <= 0xffef);
    }

    // ---------------------------------------------------------------- deterministic tests

    public String runFileTest(File wav, File outDir, String locked, Listener l) throws Exception {
        return runFileTest(wav, outDir, pairA, pairB, locked, l);
    }

    /**
     * Runs the full ASR -> LanguageGate -> MT -> TTS pipeline on a 16 kHz mono WAV.
     * Used by the emulator/device tests and the debug button.
     */
    public String runFileTest(File wav, File outDir, String pairA, String pairB, String locked, Listener l)
            throws Exception {
        if (running) stop();
        setPair(pairA, pairB);
        if (outDir != null) outDir.mkdirs();
        if (l != null) listener = l;
        ensureBargeVad();
        asr.retain(this.pairA, this.pairB);
        mt.retainForPair(this.pairA, this.pairB);
        Set<String> pairLangs = new HashSet<>();
        pairLangs.add(this.pairA);
        pairLangs.add(this.pairB);
        tts.retain(pairLangs);
        StringBuilder log = new StringBuilder();
        long tStart = System.currentTimeMillis();
        postStatus("加载模型…");
        long tLoad = System.currentTimeMillis();
        asr.ensureLoaded();
        long loadMs = System.currentTimeMillis() - tLoad;
        WavUtils.Wav audio = WavUtils.readWav16k(wav);
        double durationSec = audio.samples.length / 16000.0;
        log.append("LocalInterp file test\n");
        log.append("wav=").append(wav.getAbsolutePath()).append('\n');
        log.append("pair=").append(this.pairA).append("|").append(this.pairB).append('\n');
        log.append("audioSec=").append(String.format("%.2f", durationSec)).append('\n');
        log.append("modelLoadMs=").append(loadMs).append('\n');
        log.append("locked=").append(locked).append('\n');

        final List<Segment> segments = new ArrayList<>();
        final TtsEngine.Result[] lastTts = {null};
        final String pa = this.pairA;
        final String pb = this.pairB;
        Vad activeVad = ensureVad();
        if (activeVad != null) activeVad.reset();
        AsrStream stream = new AsrStream(pa, pb, locked, activeVad, new AsrSink() {
            @Override
            public void onStatus(String s) {
                postStatus(s);
            }

            @Override
            public void onPartial(String lang, String text) {
                postPartial(text, lang);
            }

            @Override
            public void onLanguage(String lang) {
            }

            @Override
            public void onSegment(String lang, String text, long eouAtMs) {
                String tgt = Langs.other(pa, pb, lang);
                long t0 = System.currentTimeMillis();
                String trans;
                String note = "";
                try {
                    trans = mt.translate(text, lang, tgt);
                } catch (Exception e) {
                    trans = text;
                    note = "mt-error:" + e.getMessage();
                }
                long mtMs = System.currentTimeMillis() - t0;
                long t1 = System.currentTimeMillis();
                TtsEngine.Result r = null;
                if (ttsEnabled) {
                    try {
                        r = tts.synthesize(trans, tgt, 1.0f);
                    } catch (Exception e) {
                        note = note.isEmpty() ? "tts-error:" + e.getMessage() : note + "+tts-error";
                    }
                }
                long ttsMs = System.currentTimeMillis() - t1;
                lastTts[0] = r;
                Segment seg = new Segment(segments.size(), lang, tgt, text, trans, mtMs, ttsMs,
                        System.currentTimeMillis() - eouAtMs, r == null ? 0 : r.samples.length, note);
                segments.add(seg);
                postSegment(seg);
            }
        });
        int step = 3200;
        for (int off = 0; off < audio.samples.length; off += step) {
            int n = Math.min(step, audio.samples.length - off);
            float[] chunk = new float[n];
            System.arraycopy(audio.samples, off, chunk, 0, n);
            stream.pushAudio(chunk);
        }
        stream.flush();

        log.append("segments=").append(segments.size()).append('\n');
        for (Segment s : segments) {
            log.append("--- segment ").append(s.id).append('\n');
            log.append("lang=").append(s.srcLang).append("->").append(s.tgtLang).append('\n');
            log.append("source=").append(s.source).append('\n');
            log.append("translation=").append(s.translation).append('\n');
            log.append("mtMs=").append(s.mtMs).append(" ttsMs=").append(s.ttsMs)
                    .append(" e2eAfterEouMs=").append(s.e2eMs).append('\n');
            if (!s.note.isEmpty()) log.append("note=").append(s.note).append('\n');
        }
        if (lastTts[0] != null && lastTts[0].samples.length > 0 && outDir != null) {
            File out = new File(outDir, "file_test_out.wav");
            WavUtils.writeWav(out, lastTts[0].samples, lastTts[0].sampleRate);
            double ttsSec = lastTts[0].samples.length / (double) lastTts[0].sampleRate;
            log.append("ttsOut=").append(out.getAbsolutePath()).append('\n');
            log.append("ttsOutSec=").append(String.format("%.2f", ttsSec)).append('\n');
        }
        log.append("totalMs=").append(System.currentTimeMillis() - tStart).append('\n');
        if (outDir != null) {
            FileOutputStream fos = new FileOutputStream(new File(outDir, "file_test.log"));
            try {
                fos.write(log.toString().getBytes("UTF-8"));
            } finally {
                fos.close();
            }
        }
        return log.toString();
    }

    /** Runs text -> MT -> TTS synchronously using the global pair and an explicit source language. */
    public String runTextTest(String text, String srcLang, boolean translate, boolean play,
                              File outDir, Listener l) throws Exception {
        if (l != null) listener = l;
        if (!Langs.has(srcLang)) srcLang = pairA;
        if (!srcLang.equals(pairA) && !srcLang.equals(pairB)) srcLang = pairA;
        String tgt = Langs.other(pairA, pairB, srcLang);
        String out = text;
        long mtMs = 0;
        if (translate) {
            postStatus("正在翻译…");
            long t0 = System.currentTimeMillis();
            out = mt.translate(text, srcLang, tgt);
            mtMs = System.currentTimeMillis() - t0;
        }
        String speakLang = translate ? tgt : srcLang;
        postStatus("正在合成语音…");
        long t1 = System.currentTimeMillis();
        TtsEngine.Result r = tts.synthesize(out, speakLang, 1.0f);
        long ttsMs = System.currentTimeMillis() - t1;
        StringBuilder log = new StringBuilder();
        log.append("LocalInterp text test\n");
        log.append("pair=").append(pairA).append("|").append(pairB).append('\n');
        log.append("input=").append(text).append('\n');
        log.append("src=").append(srcLang).append(" tgt=").append(translate ? tgt : srcLang).append('\n');
        log.append("output=").append(out).append('\n');
        log.append("mtMs=").append(mtMs).append(" ttsMs=").append(ttsMs)
                .append(" ttsSamples=").append(r.samples.length).append(" sampleRate=").append(r.sampleRate).append('\n');
        if (outDir != null) {
            outDir.mkdirs();
            File wav = new File(outDir, "text_test_out.wav");
            WavUtils.writeWav(wav, r.samples, r.sampleRate);
            log.append("ttsOut=").append(wav.getAbsolutePath()).append('\n');
            FileOutputStream fos = new FileOutputStream(new File(outDir, "text_test.log"));
            try {
                fos.write(log.toString().getBytes("UTF-8"));
            } finally {
                fos.close();
            }
        }
        if (play && r.samples.length > 0) {
            CountDownLatch latch = new CountDownLatch(1);
            player.play(r.samples, r.sampleRate, latch::countDown);
            latch.await(Math.min(20000, r.samples.length * 1000L / Math.max(1, r.sampleRate) + 2000),
                    TimeUnit.MILLISECONDS);
        }
        Segment seg = new Segment(0, srcLang, translate ? tgt : srcLang, text, out, mtMs, ttsMs, mtMs + ttsMs,
                r.samples.length, "");
        postSegment(seg);
        postStatus("完成");
        return log.toString();
    }

    /** Backwards-compatible helper used by older autotests: picks source by script. */
    public String runTextTest(String text, boolean translate, boolean play, File outDir, Listener l)
            throws Exception {
        String src;
        if (containsCjk(text) && (Langs.ZH.equals(pairA) || Langs.ZH.equals(pairB))) {
            src = Langs.ZH;
        } else if (Langs.EN.equals(pairA) || Langs.EN.equals(pairB)) {
            src = containsCjk(text) ? Langs.ZH : Langs.EN;
        } else {
            src = pairA;
        }
        return runTextTest(text, src, translate, play, outDir, l);
    }

    private static boolean containsCjk(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x4e00 && c <= 0x9fff) return true;
        }
        return false;
    }

    public void runAsync(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.start();
    }

    public void shutdown() {
        stop();
        asr.close();
        mt.close();
        tts.close();
        synchronized (this) {
            if (vad != null) {
                vad.close();
                vad = null;
                vadTried = false;
            }
            if (bargeVad != null) {
                bargeVad.close();
                bargeVad = null;
                bargeVadTried = false;
            }
        }
    }

    // ---------------------------------------------------------------- UI callbacks

    private void postStatus(String s) {
        Listener l = listener;
        if (l != null) mainHandler.post(() -> l.onStatus(s));
    }

    private void postPartial(String text, String lang) {
        Listener l = listener;
        if (l != null) mainHandler.post(() -> l.onPartial(text, lang));
    }

    private void postSegment(Segment seg) {
        Listener l = listener;
        if (l != null) mainHandler.post(() -> l.onSegment(seg));
    }

    private void postError(String msg) {
        Listener l = listener;
        if (l != null) mainHandler.post(() -> l.onError(msg));
    }
}
