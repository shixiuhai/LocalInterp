package com.shixiuhai.localinterp.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Language wait window (LanguageGate): buffer the first part of an utterance, ask tinylid
 * which of the configured languages is spoken, then hand the buffered audio to the matching
 * TinyASR session. Pure Java so it can be unit-tested on the host.
 */
public final class LanguageGate {

    public interface Lid {
        /** Returns probabilities keyed by 2-letter codes (e.g. "zh", "en", "nospeech"). */
        Map<String, Float> predict(float[] audio, int length);
    }

    /** Optional speech detector (Silero VAD). When absent an adaptive RMS detector is used. */
    public interface Speech {
        boolean isSpeech(float[] chunk);
    }

    public static final class Decision {
        public final boolean ready;
        public final String lang;
        public final float prob;
        public final float[] audio;
        public final String reason;

        private Decision(boolean ready, String lang, float prob, float[] audio, String reason) {
            this.ready = ready;
            this.lang = lang;
            this.prob = prob;
            this.audio = audio;
            this.reason = reason;
        }

        public static Decision waitDecision() {
            return new Decision(false, null, 0f, null, "wait");
        }
    }

    public static final int SAMPLE_RATE = 16000;
    private static final int WAIT_SPEECH_SAMPLES = SAMPLE_RATE * 1000 / 1000;   // 1.0 s of voiced audio
    private static final int MAX_WAIT_SAMPLES = SAMPLE_RATE * 2500 / 1000;      // 2.5 s total
    private static final int MIN_SPEECH_FOR_PAUSE = SAMPLE_RATE * 150 / 1000;   // 150 ms
    private static final int SHORT_UTTERANCE_SAMPLES = SAMPLE_RATE * 450 / 1000;
    private static final int PAUSE_SILENCE_SAMPLES = SAMPLE_RATE * 400 / 1000;  // 400 ms pause
    private static final int SILENCE_DROP_SAMPLES = SAMPLE_RATE * 4000 / 1000;  // drop long silence
    private static final float RMS_THRESHOLD = 0.010f;
    private static final float LID_THRESHOLD = 0.50f;
    private static final int MAX_LID_SAMPLES = SAMPLE_RATE * 3;
    private static final int NOISE_WINDOW = 24;
    private static final float MIN_ADAPTIVE_THRESHOLD = 0.006f;

    private final Lid lid;
    private final String[] candidates;
    private final String defaultLang;
    private final List<float[]> chunks = new ArrayList<>();
    private final float rmsThreshold;
    private final float lidThreshold;
    private final Speech speech;
    private int totalSamples;
    private int speechSamples;
    private int silentSamples;
    private String previousLang;
    private final float[] noiseRing = new float[NOISE_WINDOW];
    private final float[] noiseScratch = new float[NOISE_WINDOW];
    private int noiseCount;
    private int noisePos;

    public LanguageGate(Lid lid, String[] candidates, String defaultLang) {
        this(lid, candidates, defaultLang, RMS_THRESHOLD, LID_THRESHOLD);
    }

    public LanguageGate(Lid lid, String[] candidates, String defaultLang,
                        float rmsThreshold, float lidThreshold) {
        this(lid, candidates, defaultLang, rmsThreshold, lidThreshold, null);
    }

    public LanguageGate(Lid lid, String[] candidates, String defaultLang,
                        float rmsThreshold, float lidThreshold, Speech speech) {
        this.lid = lid;
        this.candidates = candidates.clone();
        this.defaultLang = defaultLang;
        this.rmsThreshold = rmsThreshold;
        this.lidThreshold = lidThreshold;
        this.speech = speech;
    }

    public void setPreviousLang(String lang) {
        this.previousLang = lang;
    }

    public String getPreviousLang() {
        return previousLang;
    }

    public void reset() {
        chunks.clear();
        totalSamples = 0;
        speechSamples = 0;
        silentSamples = 0;
    }

    /**
     * Adaptive speech detector shared by the wait window and the active ASR session.
     * The noise floor is the 20th percentile of recent 200 ms chunk RMS values, so a noisy
     * phone microphone raises the threshold automatically while quiet speech still passes.
     */
    public boolean isSpeech(float[] chunk) {
        if (chunk == null || chunk.length == 0) return false;
        if (speech != null) return speech.isSpeech(chunk);
        return rms(chunk, 0, chunk.length) >= rmsThreshold;
    }

    public Decision add(float[] chunk) {
        if (chunk == null || chunk.length == 0) {
            return Decision.waitDecision();
        }
        chunks.add(chunk);
        totalSamples += chunk.length;
        boolean speech = isSpeech(chunk);
        if (speech) {
            speechSamples += chunk.length;
            silentSamples = 0;
        } else {
            silentSamples += chunk.length;
        }

        if (totalSamples >= SILENCE_DROP_SAMPLES && speechSamples < SAMPLE_RATE / 5) {
            reset();  // long silence, keep the gate idle
            return Decision.waitDecision();
        }

        boolean pause = silentSamples >= PAUSE_SILENCE_SAMPLES;
        boolean enoughSpeech = speechSamples >= WAIT_SPEECH_SAMPLES;
        boolean timeout = totalSamples >= MAX_WAIT_SAMPLES;
        boolean pauseWithSpeech = pause && speechSamples >= MIN_SPEECH_FOR_PAUSE;
        if (!enoughSpeech && !timeout && !pauseWithSpeech) {
            return Decision.waitDecision();
        }
        if (speechSamples < SAMPLE_RATE * 150 / 1000) {
            // Silence or a tiny click only.
            if (timeout || pause) {
                reset();
            }
            return Decision.waitDecision();
        }
        float[] audio = flattenForLid();
        if (pause && speechSamples < SHORT_UTTERANCE_SAMPLES) {
            // Short utterance: still give tinylid a chance (a short "Hello" after Chinese used to
            // fall back to Chinese and get dropped); keep the strict weak-LID margin, otherwise
            // fall back to the previous language.
            Map<String, Float> shortProbs = lid.predict(audio, audio.length);
            String sBest = null;
            float sBestP = -1f, sSecondP = -1f;
            if (shortProbs != null) {
                for (String c : candidates) {
                    Float p = shortProbs.get(c);
                    float v = p == null ? 0f : p;
                    if (v > sBestP) {
                        sSecondP = sBestP;
                        sBestP = v;
                        sBest = c;
                    } else if (v > sSecondP) {
                        sSecondP = v;
                    }
                }
            }
            if (sBest != null && sBestP >= 0.10f && sSecondP < sBestP * 0.75f) {
                return decide(sBest, sBestP, audio, "lid");
            }
            String fallback = previousLang != null ? previousLang : defaultLang;
            return decide(fallback, Math.max(sBestP, 0f), audio, "fallback");
        }

        Map<String, Float> probs = lid.predict(audio, audio.length);
        String best = null;
        float bestP = -1f;
        float secondP = -1f;
        if (probs != null) {
            for (String c : candidates) {
                Float p = probs.get(c);
                float v = p == null ? 0f : p;
                if (v > bestP) {
                    secondP = bestP;
                    bestP = v;
                    best = c;
                } else if (v > secondP) {
                    secondP = v;
                }
            }
        }
        if (best != null && bestP >= lidThreshold) {
            return decide(best, bestP, audio, "lid");
        }
        // Bilingual pair: even a modest probability is usable when it clearly beats the other
        // language (tiny models often spread probability over 79 languages, e.g. Japanese).
        if (best != null && bestP >= 0.05f && secondP < bestP * 0.75f) {
            return decide(best, bestP, audio, "lid");
        }
        if (pause || timeout) {
            String fallback = previousLang != null ? previousLang : defaultLang;
            return decide(fallback, Math.max(bestP, 0f), audio, "fallback");
        }
        return Decision.waitDecision();
    }

    /** Flush at the end of a file or when the user stops the session. */
    public Decision force() {
        if (totalSamples == 0 || speechSamples < SAMPLE_RATE * 150 / 1000) {
            reset();
            return Decision.waitDecision();
        }
        float[] audio = flattenForLid();
        Map<String, Float> probs = lid.predict(audio, audio.length);
        String best = null;
        float bestP = -1f;
        float secondP = -1f;
        if (probs != null) {
            for (String c : candidates) {
                Float p = probs.get(c);
                float v = p == null ? 0f : p;
                if (v > bestP) {
                    secondP = bestP;
                    bestP = v;
                    best = c;
                } else if (v > secondP) {
                    secondP = v;
                }
            }
        }
        if (best != null && (bestP >= lidThreshold
                || (bestP >= 0.05f && secondP < bestP * 0.75f))) {
            return decide(best, bestP, audio, "lid");
        }
        String fallback = previousLang != null ? previousLang : defaultLang;
        return decide(fallback, Math.max(bestP, 0f), audio, "fallback");
    }

    public int getSpeechSamples() {
        return speechSamples;
    }

    public int getTotalSamples() {
        return totalSamples;
    }

    private Decision decide(String lang, float prob, float[] audio, String reason) {
        previousLang = lang;
        Decision d = new Decision(true, lang, prob, audio, reason);
        reset();
        return d;
    }

    private float[] flattenForLid() {
        int start = Math.max(0, totalSamples - MAX_LID_SAMPLES);
        float[] out = new float[Math.min(totalSamples, MAX_LID_SAMPLES)];
        int pos = 0;
        int global = 0;
        for (float[] c : chunks) {
            int cStart = global;
            int cEnd = global + c.length;
            global = cEnd;
            if (cEnd <= start) continue;
            int from = Math.max(0, start - cStart);
            int len = Math.min(c.length - from, out.length - pos);
            if (len <= 0) break;
            System.arraycopy(c, from, out, pos, len);
            pos += len;
            if (pos >= out.length) break;
        }
        if (pos == out.length) return out;
        float[] trimmed = new float[pos];
        System.arraycopy(out, 0, trimmed, 0, pos);
        return trimmed;
    }

    public static float rms(float[] buf, int off, int len) {
        if (len <= 0) return 0f;
        double sum = 0;
        int end = off + len;
        for (int i = off; i < end; i++) {
            double v = buf[i];
            sum += v * v;
        }
        return (float) Math.sqrt(sum / len);
    }
}
