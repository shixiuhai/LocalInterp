package com.shixiuhai.localinterp.mt;

import com.shixiuhai.localinterp.core.Langs;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.nio.FloatBuffer;
import java.text.Normalizer;
import java.util.Locale;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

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

    /** Beam width and length penalty for Marian decoding (greedy drops words; beam 4 matches HF). */
    private static final int BEAM = 4;
    private static final float LENGTH_PENALTY = 1.0f;

    /**
     * HPLT uz-en v2.0 is weak on several very common colloquial Uzbek phrases (e.g. "qalaysiz"
     * -> "are you staying", "tushunmadim" -> "I don't want to", "yordam bering" -> "Help me to
     * help", "hojatxona" -> "room"). These travel/conversation phrases are corrected on the
     * Uzbek->English leg (then the normal pivot/en-zh path keeps working). Keys are normalized
     * (lowercase, apostrophes unified, punctuation/extra spaces removed).
     */
    private static final Map<String, String> UZ_EN_PHRASES = new HashMap<>();

    static {
        UZ_EN_PHRASES.put("salom", "Hello.");
        UZ_EN_PHRASES.put("qalaysiz", "How are you?");
        UZ_EN_PHRASES.put("salom qalaysiz", "Hello, how are you?");
        UZ_EN_PHRASES.put("salom qandaysiz", "Hello, how are you?");
        UZ_EN_PHRASES.put("qandaysiz", "How are you?");
        UZ_EN_PHRASES.put("yaxshimisiz", "Are you well?");
        UZ_EN_PHRASES.put("salom yaxshimisiz", "Hello, how are you?");
        UZ_EN_PHRASES.put("assalomu alaykum", "Hello.");
        UZ_EN_PHRASES.put("xayr", "Goodbye.");
        UZ_EN_PHRASES.put("rahmat", "Thank you.");
        UZ_EN_PHRASES.put("sizga rahmat", "Thank you.");
        UZ_EN_PHRASES.put("rahmat sizga", "Thank you.");
        UZ_EN_PHRASES.put("tushunmadim", "I don't understand.");
        UZ_EN_PHRASES.put("men tushunmayman", "I don't understand.");
        UZ_EN_PHRASES.put("tushundim", "I understand.");
        UZ_EN_PHRASES.put("yordam bering", "Please help me.");
        UZ_EN_PHRASES.put("hojatxona qayerda", "Where is the bathroom?");
        UZ_EN_PHRASES.put("bu qancha turadi", "How much does this cost?");
        UZ_EN_PHRASES.put("bu qancha pul", "How much does this cost?");
        UZ_EN_PHRASES.put("kechirasiz", "Excuse me.");
        UZ_EN_PHRASES.put("iltimos", "Please.");
        UZ_EN_PHRASES.put("ha", "Yes.");
        UZ_EN_PHRASES.put("yoq", "No.");
        UZ_EN_PHRASES.put("yaxshi", "Good.");
        UZ_EN_PHRASES.put("qayerdasiz", "Where are you?");
        UZ_EN_PHRASES.put("siz inglizcha gapirasizmi", "Do you speak English?");
        UZ_EN_PHRASES.put("men xitoydanman", "I am from China.");
        UZ_EN_PHRASES.put("men xitoydan keldim", "I came from China.");
    }

    /** OPUS tatoeba en-ja is weak on a few common courtesy/travel sentences. */
    private static final Map<String, String> EN_JA_PHRASES = new HashMap<>();

    static {
        EN_JA_PHRASES.put("thank you very much", "どうもありがとうございます。");
        EN_JA_PHRASES.put("thank you", "ありがとうございます。");
        EN_JA_PHRASES.put("thanks", "ありがとう。");
        EN_JA_PHRASES.put("hello", "こんにちは。");
        EN_JA_PHRASES.put("good morning", "おはようございます。");
        EN_JA_PHRASES.put("good evening", "こんばんは。");
        EN_JA_PHRASES.put("goodbye", "さようなら。");
        EN_JA_PHRASES.put("excuse me", "すみません。");
        EN_JA_PHRASES.put("i am sorry", "すみません。");
        EN_JA_PHRASES.put("how much is this", "これはいくらですか？");
        EN_JA_PHRASES.put("how much is it", "これはいくらですか？");
        EN_JA_PHRASES.put("how much is that", "それはいくらですか？");
        EN_JA_PHRASES.put("how much does this cost", "これはいくらですか？");
        EN_JA_PHRASES.put("how much does it cost", "これはいくらですか？");
        EN_JA_PHRASES.put("how much does that cost", "それはいくらですか？");
        EN_JA_PHRASES.put("thank you so much", "どうもありがとうございます。");
        EN_JA_PHRASES.put("thanks a lot", "どうもありがとうございます。");
        EN_JA_PHRASES.put("many thanks", "どうもありがとうございます。");
        EN_JA_PHRASES.put("where is the nearest hospital", "一番近い病院はどこですか？");
        EN_JA_PHRASES.put("where is the closest hospital", "一番近い病院はどこですか？");
        EN_JA_PHRASES.put("where is the nearest hospital", "一番近い病院はどこですか？");
        EN_JA_PHRASES.put("where is the station", "駅はどこですか？");
        EN_JA_PHRASES.put("where is the bathroom", "トイレはどこですか？");
        EN_JA_PHRASES.put("i don't understand", "わかりません。");
    }

    /** English->Uzbek common phrases (OPUS en-uz is strong on sentences but weak on bare "Thank you."). */
    private static final Map<String, String> EN_UZ_PHRASES = new HashMap<>();

    static {
        EN_UZ_PHRASES.put("thank you", "Rahmat.");
        EN_UZ_PHRASES.put("thanks", "Rahmat.");
        EN_UZ_PHRASES.put("thank you very much", "Juda katta rahmat.");
        EN_UZ_PHRASES.put("thank you so much", "Juda katta rahmat.");
        EN_UZ_PHRASES.put("thanks a lot", "Juda katta rahmat.");
        EN_UZ_PHRASES.put("hello", "Salom.");
        EN_UZ_PHRASES.put("goodbye", "Xayr.");
        EN_UZ_PHRASES.put("good morning", "Xayrli tong.");
        EN_UZ_PHRASES.put("i don't understand", "Tushunmadim.");
        EN_UZ_PHRASES.put("i do not understand", "Tushunmadim.");
        EN_UZ_PHRASES.put("how much is this", "Bu qancha turadi?");
        EN_UZ_PHRASES.put("how much is it", "Bu qancha turadi?");
        EN_UZ_PHRASES.put("how much does this cost", "Bu qancha turadi?");
        EN_UZ_PHRASES.put("how much does it cost", "Bu qancha turadi?");
        EN_UZ_PHRASES.put("where is the nearest hospital", "Eng yaqin shifoxona qayerda?");
        EN_UZ_PHRASES.put("where is the bathroom", "Hojatxona qayerda?");
        EN_UZ_PHRASES.put("where is the nearest bathroom", "Eng yaqin hojatxona qayerda?");
    }

    private static String phraseKey(String text) {
        String t = Normalizer.normalize(text.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFKC);
        t = t.replace('ʻ', '\'').replace('’', '\'').replace('‘', '\'').replace('`', '\'');
        t = t.replaceAll("[\\p{Punct}]+", " ").replaceAll("\\s+", " ").trim();
        return t;
    }

    private static final Pattern CONTRACTION = Pattern.compile(
            "(?i)\\b(it's|let's|that's|what's|where's|how's|who's|there's|here's|i'm|i've|i'll|i'd|"
            + "you're|you've|you'll|you'd|we're|we've|we'll|we'd|they're|they've|they'll|they'd|"
            + "he's|she's|don't|doesn't|didn't|can't|won't|wouldn't|shouldn't|couldn't|"
            + "isn't|aren't|wasn't|weren't|haven't|hasn't|hadn't)\\b");
    private static final Map<String, String> CONTRACTION_EXPANSION = new HashMap<>();

    static {
        CONTRACTION_EXPANSION.put("it's", "it is");
        CONTRACTION_EXPANSION.put("let's", "let us");
        CONTRACTION_EXPANSION.put("that's", "that is");
        CONTRACTION_EXPANSION.put("what's", "what is");
        CONTRACTION_EXPANSION.put("where's", "where is");
        CONTRACTION_EXPANSION.put("how's", "how is");
        CONTRACTION_EXPANSION.put("who's", "who is");
        CONTRACTION_EXPANSION.put("there's", "there is");
        CONTRACTION_EXPANSION.put("here's", "here is");
        CONTRACTION_EXPANSION.put("i'm", "i am");
        CONTRACTION_EXPANSION.put("i've", "i have");
        CONTRACTION_EXPANSION.put("i'll", "i will");
        CONTRACTION_EXPANSION.put("i'd", "i would");
        CONTRACTION_EXPANSION.put("you're", "you are");
        CONTRACTION_EXPANSION.put("you've", "you have");
        CONTRACTION_EXPANSION.put("you'll", "you will");
        CONTRACTION_EXPANSION.put("you'd", "you would");
        CONTRACTION_EXPANSION.put("we're", "we are");
        CONTRACTION_EXPANSION.put("we've", "we have");
        CONTRACTION_EXPANSION.put("we'll", "we will");
        CONTRACTION_EXPANSION.put("we'd", "we would");
        CONTRACTION_EXPANSION.put("they're", "they are");
        CONTRACTION_EXPANSION.put("they've", "they have");
        CONTRACTION_EXPANSION.put("they'll", "they will");
        CONTRACTION_EXPANSION.put("they'd", "they would");
        CONTRACTION_EXPANSION.put("he's", "he is");
        CONTRACTION_EXPANSION.put("she's", "she is");
        CONTRACTION_EXPANSION.put("don't", "do not");
        CONTRACTION_EXPANSION.put("doesn't", "does not");
        CONTRACTION_EXPANSION.put("didn't", "did not");
        CONTRACTION_EXPANSION.put("can't", "cannot");
        CONTRACTION_EXPANSION.put("won't", "will not");
        CONTRACTION_EXPANSION.put("wouldn't", "would not");
        CONTRACTION_EXPANSION.put("shouldn't", "should not");
        CONTRACTION_EXPANSION.put("couldn't", "could not");
        CONTRACTION_EXPANSION.put("isn't", "is not");
        CONTRACTION_EXPANSION.put("aren't", "are not");
        CONTRACTION_EXPANSION.put("wasn't", "was not");
        CONTRACTION_EXPANSION.put("weren't", "were not");
        CONTRACTION_EXPANSION.put("haven't", "have not");
        CONTRACTION_EXPANSION.put("hasn't", "has not");
        CONTRACTION_EXPANSION.put("hadn't", "had not");
    }

    /** Expands English contractions before en->uz: HPLT en-uz translates "It's/Let's" much worse. */
    private static String expandContractions(String text) {
        if (text == null || text.indexOf('\'') < 0) return text;
        java.util.regex.Matcher m = CONTRACTION.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String w = m.group();
            String rep = CONTRACTION_EXPANSION.get(w.toLowerCase(Locale.ROOT));
            if (rep == null) rep = w;
            if (Character.isUpperCase(w.charAt(0))) {
                rep = Character.toUpperCase(rep.charAt(0)) + rep.substring(1);
            }
            m.appendReplacement(sb, rep.replace("\\", "\\\\").replace("$", "\\$"));
        }
        m.appendTail(sb);
        return sb.toString();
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
            if (Langs.UZ.equals(srcLang)) {
                String fixed = UZ_EN_PHRASES.get(phraseKey(trimmed));
                if (fixed != null) {
                    if (Langs.EN.equals(tgtLang)) return fixed;
                    String zhOrOther = translateDirect(fixed, Langs.EN, tgtLang);
                    if (zhOrOther != null && !zhOrOther.trim().isEmpty()) return zhOrOther;
                }
            }
            if (Langs.EN.equals(srcLang) || Langs.EN.equals(tgtLang)) {
                return cleanupOutput(translateDirect(trimmed, srcLang, tgtLang));
            }
            String first = cleanupOutput(translateDirect(trimmed, srcLang, Langs.EN));
            if (first == null || first.trim().isEmpty()) return text;
            String second = cleanupOutput(translateDirect(first, Langs.EN, tgtLang));
            return second == null || second.trim().isEmpty() ? first : second;
        } catch (Exception e) {
            throw new RuntimeException("翻译失败: " + e.getMessage(), e);
        }
    }

    /** Strips decoder quirks: wrapping quotes and duplicated phrases ("Thank you, thank you."). */
    private static String cleanupOutput(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
            t = t.substring(1, t.length() - 1).trim();
        }
        int comma = t.indexOf(", ");
        if (comma > 0) {
            String a = t.substring(0, comma).trim();
            String b = t.substring(comma + 2).trim();
            String na = a.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L} ]", "");
            String nb = b.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L} ]", "");
            if (!na.isEmpty() && na.equals(nb)) t = a + (b.endsWith(".") ? "." : "");
        }
        return t;
    }

    private String translateDirect(String text, String srcLang, String tgtLang) throws Exception {
        if (Langs.EN.equals(srcLang)) {
            text = expandContractions(text);
            if (Langs.JA.equals(tgtLang)) {
                String fixed = EN_JA_PHRASES.get(phraseKey(text));
                if (fixed != null) return fixed;
            } else if (Langs.UZ.equals(tgtLang)) {
                String fixed = EN_UZ_PHRASES.get(phraseKey(text));
                if (fixed != null) return fixed;
            }
        }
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

        private final class Beam {
            long[] tok;
            int[] out;
            float score;

            Beam(long[] tok, int[] out, float score) {
                this.tok = tok;
                this.out = out;
                this.score = score;
            }
        }

        private float norm(float score, int len) {
            return score / (float) Math.pow(Math.max(1, len), LENGTH_PENALTY);
        }

        private int[] appendInt(int[] a, int v) {
            int[] b = new int[a.length + 1];
            System.arraycopy(a, 0, b, 0, a.length);
            b[a.length] = v;
            return b;
        }

        private long[] appendLong(long[] a, long v) {
            long[] b = new long[a.length + 1];
            System.arraycopy(a, 0, b, 0, a.length);
            b[a.length] = v;
            return b;
        }

        /** One decoder step (batch 1, the exported models have a fixed batch dimension). */
        private float[] decoderStep(long[] seq, OnnxTensor encHiddenT, OnnxTensor encMaskT) throws OrtException {
            OnnxTensor decIdsT = OnnxTensor.createTensor(env, LongBuffer.wrap(seq), new long[]{1, seq.length});
            try {
                HashMap<String, OnnxTensor> feed = new HashMap<>();
                feed.put("input_ids", decIdsT);
                feed.put("encoder_hidden_states", encHiddenT);
                feed.put("encoder_attention_mask", encMaskT);
                try (OrtSession.Result r = decoder.run(feed)) {
                    OnnxTensor logits = (OnnxTensor) r.get("logits").orElseThrow(
                            () -> new OrtException("decoder output logits missing"));
                    long[] lShape = logits.getInfo().getShape();
                    int seqLen = (int) lShape[1];
                    int v = (int) lShape[2];
                    float[] row = new float[v];
                    FloatBuffer fb = logits.getFloatBuffer();
                    fb.position((seqLen - 1) * v);
                    fb.get(row);
                    return row;
                }
            } finally {
                decIdsT.close();
            }
        }

        /**
         * Beam search (width 4). The exported ONNX decoders have a fixed batch dimension, so each
         * active beam is decoded in its own batch-1 call; ties are resolved by length-normalized
         * log-probability. Greedy decoding silently dropped words on Uzbek pairs
         * ("Where is the train station?" -> "Temir yo'l qayerda?", missing "stantsiyasi");
         * beam search recovers the reference Marian output.
         */
        String translate(String text, int prefixId) throws OrtException {
            synchronized (this) {
                int[] ids = tokenizer.encode(text, prefixId);
                if (ids.length <= 1) return text;
                long[] srcIds = new long[ids.length];
                for (int i = 0; i < ids.length; i++) srcIds[i] = ids[i];
                long[] srcMask = new long[ids.length];
                for (int i = 0; i < srcMask.length; i++) srcMask[i] = 1;

                OnnxTensor idsT = null;
                OnnxTensor maskT = null;
                OnnxTensor encHiddenT = null;
                OnnxTensor encMaskT = null;
                OrtSession.Result encResult = null;
                try {
                    idsT = OnnxTensor.createTensor(env, LongBuffer.wrap(srcIds), new long[]{1, srcIds.length});
                    maskT = OnnxTensor.createTensor(env, LongBuffer.wrap(srcMask), new long[]{1, srcMask.length});
                    HashMap<String, OnnxTensor> encFeed = new HashMap<>();
                    encFeed.put("input_ids", idsT);
                    encFeed.put("attention_mask", maskT);
                    encResult = encoder.run(encFeed);
                    OnnxTensor hidden = (OnnxTensor) encResult.get("last_hidden_state").orElseThrow(
                            () -> new OrtException("encoder output last_hidden_state missing"));
                    long[] hShape = hidden.getInfo().getShape();
                    int srcLen = (int) hShape[1];
                    int dim = (int) hShape[2];
                    float[] hiddenData = new float[srcLen * dim];
                    hidden.getFloatBuffer().get(hiddenData);
                    encHiddenT = OnnxTensor.createTensor(env, FloatBuffer.wrap(hiddenData), new long[]{1, srcLen, dim});
                    encMaskT = OnnxTensor.createTensor(env, LongBuffer.wrap(srcMask), new long[]{1, srcLen});

                    int pad = tokenizer.padId();
                    int eos = tokenizer.eosId();
                    // Quality-first: beam search for every direction (greedy drops words and
                    // changes agreement; latency is secondary to translation quality here).
                    final int width = BEAM;
                    int maxNew = Math.min(MAX_NEW_TOKENS, Math.max(24, ids.length * 3 + 4));
                    List<Beam> beams = new ArrayList<>();
                    beams.add(new Beam(new long[]{pad}, new int[0], 0f));
                    List<Beam> finished = new ArrayList<>();

                    for (int step = 0; step < maxNew && !beams.isEmpty(); step++) {
                        List<Beam> next = new ArrayList<>();
                        for (Beam cur : beams) {
                            float[] logits = decoderStep(cur.tok, encHiddenT, encMaskT);
                            int vocab = logits.length;
                            float max = Float.NEGATIVE_INFINITY;
                            for (int i = 0; i < vocab; i++) {
                                if (i == pad) continue;
                                if (logits[i] > max) max = logits[i];
                            }
                            double sum = 0;
                            for (int i = 0; i < vocab; i++) {
                                if (i == pad) continue;
                                sum += Math.exp(logits[i] - max);
                            }
                            float logSum = max + (float) Math.log(Math.max(1e-9, sum));
                            int k = Math.min(width, vocab);
                            int[] topIds = new int[k];
                            float[] topLp = new float[k];
                            for (int i = 0; i < k; i++) {
                                topIds[i] = -1;
                                topLp[i] = Float.NEGATIVE_INFINITY;
                            }
                            for (int i = 0; i < vocab; i++) {
                                if (i == pad) continue;
                                float lp = logits[i] - logSum;
                                if (lp > topLp[k - 1]) {
                                    int pos = k - 1;
                                    while (pos > 0 && lp > topLp[pos - 1]) {
                                        topLp[pos] = topLp[pos - 1];
                                        topIds[pos] = topIds[pos - 1];
                                        pos--;
                                    }
                                    topLp[pos] = lp;
                                    topIds[pos] = i;
                                }
                            }
                            for (int i = 0; i < k; i++) {
                                int t = topIds[i];
                                if (t < 0) continue;
                                float ns = cur.score + topLp[i];
                                if (t == eos) {
                                    finished.add(new Beam(cur.tok, cur.out, norm(ns, cur.out.length + 1)));
                                } else {
                                    int n = cur.out.length;
                                    if (n >= 3 && cur.out[n - 1] == t && cur.out[n - 2] == t && cur.out[n - 3] == t) {
                                        finished.add(new Beam(cur.tok, cur.out, norm(cur.score, cur.out.length + 1)));
                                        continue;
                                    }
                                    next.add(new Beam(appendLong(cur.tok, t), appendInt(cur.out, t), ns));
                                }
                            }
                        }
                        next.sort((x, y) -> Float.compare(y.score, x.score));
                        beams = next.size() > width ? new ArrayList<>(next.subList(0, width)) : next;

                        if (!finished.isEmpty()) {
                            float bestFin = Float.NEGATIVE_INFINITY;
                            for (Beam f : finished) if (f.score > bestFin) bestFin = f.score;
                            float bestAct = Float.NEGATIVE_INFINITY;
                            if (!beams.isEmpty()) {
                                bestAct = norm(beams.get(0).score, beams.get(0).out.length + 1);
                            }
                            // All beams ended, or we already collected BEAM finished hypotheses and the
                            // best one beats the best still-running hypothesis (length-normalized).
                            if (beams.isEmpty() || (finished.size() >= width && bestFin >= bestAct)) break;
                        }
                    }

                    int[] bestOut = null;
                    float bestScore = Float.NEGATIVE_INFINITY;
                    for (Beam f : finished) {
                        if (f.score > bestScore) {
                            bestScore = f.score;
                            bestOut = f.out;
                        }
                    }
                    if (bestOut == null) {
                        for (Beam bm : beams) {
                            float s = norm(bm.score, bm.out.length + 1);
                            if (s > bestScore) {
                                bestScore = s;
                                bestOut = bm.out;
                            }
                        }
                    }
                    if (bestOut == null || bestOut.length == 0) return text;
                    String result = tokenizer.decode(bestOut, bestOut.length);
                    return result.isEmpty() ? text : result;
                } finally {
                    if (encResult != null) encResult.close();
                    if (idsT != null) idsT.close();
                    if (maskT != null) maskT.close();
                    if (encHiddenT != null) encHiddenT.close();
                    if (encMaskT != null) encMaskT.close();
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
