package com.shixiuhai.localinterp.mt;

import com.shixiuhai.localinterp.core.Langs;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * On-device machine translation with ONNX Runtime (Java API) and OPUS-MT / HPLT Marian int8 ONNX.
 * Direct models: zh<->en, uz<->en, plus multilingual mul-en / en-mul (120 languages around English).
 * Other pairs pivot through English (e.g. zh -> en -> uz).
 */
public final class MtEngine {

    private static final int MAX_SOURCE_TOKENS = 128;
    private static final int MAX_NEW_TOKENS = 96;

    private static final Map<String, String> EN_MUL_PREFIX = new HashMap<>();

    static {
        EN_MUL_PREFIX.put(Langs.ZH, ">>cmn_Hans<<");
        EN_MUL_PREFIX.put(Langs.UZ, ">>uzb_Latn<<");
        EN_MUL_PREFIX.put(Langs.RU, ">>rus<<");
        EN_MUL_PREFIX.put(Langs.UK, ">>ukr<<");
        EN_MUL_PREFIX.put(Langs.JA, ">>jpn<<");
        EN_MUL_PREFIX.put(Langs.ES, ">>spa<<");
        EN_MUL_PREFIX.put(Langs.FR, ">>fra<<");
        EN_MUL_PREFIX.put(Langs.DE, ">>deu<<");
    }

    private final File root;
    private final OrtEnvironment env;
    private final int threads;
    private final Map<String, Direction> directions = new HashMap<>();
    private volatile boolean closed;

    public MtEngine(File modelsRoot, int threads) {
        this.root = new File(modelsRoot, "opus");
        this.env = OrtEnvironment.getEnvironment();
        this.threads = threads;
    }

    /** Translates between any two supported languages (pivoting through English when needed). */
    public synchronized String translate(String text, String srcLang, String tgtLang) {
        if (text == null) return "";
        String trimmed = text.trim();
        if (trimmed.isEmpty() || srcLang.equals(tgtLang)) return text;
        if (!Langs.has(srcLang) || !Langs.has(tgtLang)) return text;
        try {
            if (Langs.EN.equals(srcLang) || Langs.EN.equals(tgtLang)) {
                return translateDirect(trimmed, srcLang, tgtLang);
            }
            String first = translateDirect(trimmed, srcLang, Langs.EN);
            if (first == null || first.trim().isEmpty()) return text;
            String second = translateDirect(first, Langs.EN, tgtLang);
            return second == null || second.trim().isEmpty() ? first : second;
        } catch (Exception e) {
            throw new RuntimeException("翻译失败: " + e.getMessage(), e);
        }
    }

    private String translateDirect(String text, String srcLang, String tgtLang) throws Exception {
        String key = Langs.directDirection(srcLang, tgtLang);
        if (key == null) throw new IllegalArgumentException("无翻译路径: " + srcLang + "->" + tgtLang);
        Direction d = directions.get(key);
        if (d == null) {
            d = new Direction(new File(root, key), key);
            d.load();
            directions.put(key, d);
        }
        String prefixToken = null;
        if ("en-zh".equals(key)) {
            prefixToken = ">>cmn_Hans<<";
        } else if ("en-mul".equals(key)) {
            prefixToken = EN_MUL_PREFIX.get(tgtLang);
            if (prefixToken == null) throw new IllegalArgumentException("en-mul 不支持目标语言: " + tgtLang);
        }
        int prefixId = prefixToken == null ? -1 : d.tokenizer.tokenId(prefixToken);
        if (prefixToken != null && prefixId < 0) {
            throw new IllegalArgumentException("词表中缺少目标语言标记: " + prefixToken);
        }
        return d.translate(text, prefixId);
    }

    /** Releases directions not needed for the given language pair to keep memory bounded. */
    public synchronized void retainForPair(String pairA, String pairB) {
        List<String> keep = Langs.mtDirections(pairA, pairB);
        List<String> drop = new ArrayList<>();
        for (String key : directions.keySet()) {
            if (!keep.contains(key)) drop.add(key);
        }
        for (String key : drop) {
            Direction d = directions.remove(key);
            if (d != null) d.close();
        }
    }

    public synchronized void close() {
        closed = true;
        for (Direction d : directions.values()) {
            d.close();
        }
        directions.clear();
    }

    public boolean isClosed() {
        return closed;
    }

    private final class Direction {
        final File dir;
        final String key;
        Tokenizer tokenizer;
        OrtSession encoder;
        OrtSession decoder;
        OrtSession.SessionOptions options;

        Direction(File dir, String key) {
            this.dir = dir;
            this.key = key;
        }

        void load() throws Exception {
            tokenizer = Tokenizer.load(new File(dir, "tokenizer.json"));
            options = new OrtSession.SessionOptions();
            options.setIntraOpNumThreads(Math.max(1, threads));
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            encoder = env.createSession(new File(dir, "encoder_model_quantized.onnx").getAbsolutePath(), options);
            decoder = env.createSession(new File(dir, "decoder_model_quantized.onnx").getAbsolutePath(), options);
        }

        String translate(String text, int prefixId) throws OrtException {
            synchronized (this) {
                int[] ids = tokenizer.encode(text, prefixId);
                if (ids.length <= 1) return text;
                long[] srcIds = new long[ids.length];
                for (int i = 0; i < ids.length; i++) srcIds[i] = ids[i];
                long[] mask = new long[ids.length];
                for (int i = 0; i < mask.length; i++) mask[i] = 1;

                OnnxTensor idsT = null;
                OnnxTensor maskT = null;
                OrtSession.Result encResult = null;
                try {
                    idsT = OnnxTensor.createTensor(env, LongBuffer.wrap(srcIds), new long[]{1, srcIds.length});
                    maskT = OnnxTensor.createTensor(env, LongBuffer.wrap(mask), new long[]{1, mask.length});
                    HashMap<String, OnnxTensor> encFeed = new HashMap<>();
                    encFeed.put("input_ids", idsT);
                    encFeed.put("attention_mask", maskT);
                    encResult = encoder.run(encFeed);
                    OnnxTensor hidden = (OnnxTensor) encResult.get("last_hidden_state").orElseThrow(
                            () -> new OrtException("encoder output last_hidden_state missing"));

                    int maxNew = Math.min(MAX_NEW_TOKENS, Math.max(24, ids.length * 3 + 4));
                    long[] seq = new long[maxNew + 2];
                    int seqLen = 1;
                    seq[0] = tokenizer.padId();
                    int[] outIds = new int[maxNew];
                    int outLen = 0;
                    int pad = tokenizer.padId();
                    int eos = tokenizer.eosId();
                    for (int step = 0; step < maxNew; step++) {
                        long[] decIds = new long[seqLen];
                        System.arraycopy(seq, 0, decIds, 0, seqLen);
                        OnnxTensor decIdsT = OnnxTensor.createTensor(env, LongBuffer.wrap(decIds), new long[]{1, seqLen});
                        try {
                            HashMap<String, OnnxTensor> feed = new HashMap<>();
                            feed.put("input_ids", decIdsT);
                            feed.put("encoder_hidden_states", hidden);
                            feed.put("encoder_attention_mask", maskT);
                            try (OrtSession.Result r = decoder.run(feed)) {
                                OnnxTensor logits = (OnnxTensor) r.get("logits").orElseThrow(
                                        () -> new OrtException("decoder output logits missing"));
                                long[] shape = logits.getInfo().getShape();
                                int vocab = (int) shape[2];
                                int pos = (int) shape[1] - 1;
                                FloatBuffer fb = logits.getFloatBuffer();
                                int base = pos * vocab;
                                int best = 0;
                                float bestV = Float.NEGATIVE_INFINITY;
                                for (int i = 0; i < vocab; i++) {
                                    if (i == pad) continue;
                                    float v = fb.get(base + i);
                                    if (v > bestV) {
                                        bestV = v;
                                        best = i;
                                    }
                                }
                                if (best == eos || best == pad) break;
                                if (outLen >= 3 && outIds[outLen - 1] == best && outIds[outLen - 2] == best
                                        && outIds[outLen - 3] == best) {
                                    break;
                                }
                                outIds[outLen++] = best;
                                seq[seqLen++] = best;
                            }
                        } finally {
                            decIdsT.close();
                        }
                    }
                    String result = tokenizer.decode(outIds, outLen);
                    return result.isEmpty() ? text : result;
                } finally {
                    if (encResult != null) encResult.close();
                    if (idsT != null) idsT.close();
                    if (maskT != null) maskT.close();
                }
            }
        }

        void close() {
            try {
                if (encoder != null) encoder.close();
            } catch (Exception ignored) {
            }
            try {
                if (decoder != null) decoder.close();
            } catch (Exception ignored) {
            }
            try {
                if (options != null) options.close();
            } catch (Exception ignored) {
            }
            encoder = null;
            decoder = null;
            options = null;
        }
    }
}
