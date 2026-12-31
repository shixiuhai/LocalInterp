package com.shixiuhai.localinterp.tts;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;
import com.shixiuhai.localinterp.core.Langs;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Small on-device TTS: Piper VITS int8 voices through sherpa-onnx 1.13.8 (espeak-ng frontend).
 * zh uses its pinyin lexicon + rule FSTs, en uses the espeak lexicon, all other languages use
 * the shared espeak-ng-data directory.
 */
public final class TtsEngine {

    public static final class Result {
        public final float[] samples;
        public final int sampleRate;

        Result(float[] samples, int sampleRate) {
            this.samples = samples;
            this.sampleRate = sampleRate;
        }
    }

    static {
        System.loadLibrary("sherpa-onnx-jni");
    }

    private final File piperDir;
    private final Map<String, OfflineTts> engines = new HashMap<>();
    private final int threads;

    public TtsEngine(File modelsRoot, int threads) {
        this.piperDir = new File(modelsRoot, "piper");
        this.threads = threads;
    }

    public synchronized Result synthesize(String text, String lang, float speed) {
        if (text == null || text.trim().isEmpty()) {
            return new Result(new float[0], 22050);
        }
        OfflineTts tts = engine(lang);
        List<String> parts = split(text.trim(), 80);
        List<float[]> chunks = new ArrayList<>();
        int sampleRate = 22050;
        for (String part : parts) {
            GeneratedAudio audio = tts.generate(part, 0, speed);
            float[] s = audio.getSamples();
            if (s == null || s.length == 0) continue;
            sampleRate = audio.getSampleRate();
            chunks.add(s);
        }
        int total = 0;
        for (float[] c : chunks) total += c.length;
        int silence = sampleRate / 12;  // ~83 ms between sentences
        if (chunks.size() > 1) total += silence * (chunks.size() - 1);
        float[] out = new float[total];
        int pos = 0;
        for (int i = 0; i < chunks.size(); i++) {
            float[] c = chunks.get(i);
            System.arraycopy(c, 0, out, pos, c.length);
            pos += c.length;
            if (i < chunks.size() - 1) pos += silence;
        }
        return new Result(out, sampleRate);
    }

    /** Releases voices not needed by the active language pair. */
    public synchronized void retain(Set<String> langs) {
        Set<String> drop = new HashSet<>();
        for (String lang : engines.keySet()) {
            if (!langs.contains(lang)) drop.add(lang);
        }
        for (String lang : drop) {
            OfflineTts tts = engines.remove(lang);
            if (tts != null) {
                try {
                    tts.release();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private OfflineTts engine(String lang) {
        OfflineTts existing = engines.get(lang);
        if (existing != null) return existing;
        Langs.Info info = Langs.info(lang);
        File langDir = new File(piperDir, info.code);
        OfflineTtsVitsModelConfig.Builder vb = OfflineTtsVitsModelConfig.builder()
                .setModel(new File(langDir, info.ttsModel).getAbsolutePath())
                .setTokens(new File(langDir, "tokens.txt").getAbsolutePath());
        String ruleFsts = "";
        if (Langs.ZH.equals(lang)) {
            vb.setLexicon(new File(langDir, "lexicon.txt").getAbsolutePath());
            ruleFsts = new File(langDir, "phone.fst").getAbsolutePath() + ","
                    + new File(langDir, "date.fst").getAbsolutePath() + ","
                    + new File(langDir, "number.fst").getAbsolutePath();
        } else {
            vb.setDataDir(new File(piperDir, "espeak-ng-data").getAbsolutePath());
        }
        OfflineTtsModelConfig model = OfflineTtsModelConfig.builder()
                .setVits(vb.build())
                .setNumThreads(threads)
                .setDebug(false)
                .setProvider("cpu")
                .build();
        OfflineTtsConfig.Builder cb = OfflineTtsConfig.builder()
                .setModel(model)
                .setMaxNumSentences(1);
        if (!ruleFsts.isEmpty()) cb.setRuleFsts(ruleFsts);
        OfflineTts tts = new OfflineTts(cb.build());
        engines.put(lang, tts);
        return tts;
    }

    public synchronized void close() {
        for (OfflineTts tts : engines.values()) {
            try {
                tts.release();
            } catch (Exception ignored) {
            }
        }
        engines.clear();
    }

    private static List<String> split(String text, int maxLen) {
        List<String> out = new ArrayList<>();
        if (text.length() <= maxLen) {
            out.add(text);
            return out;
        }
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            cur.append(c);
            boolean stop = c == '。' || c == '！' || c == '？' || c == '!' || c == '?' || c == ';' || c == '；' || c == '\n'
                    || c == '.' || c == '؟' || c == '।';
            if ((stop && cur.length() >= 8) || cur.length() >= maxLen) {
                out.add(cur.toString());
                cur.setLength(0);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }
}
