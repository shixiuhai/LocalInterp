package com.shixiuhai.localinterp.mt;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal SentencePiece Unigram tokenizer for the OPUS-MT (Marian) tokenizer.json files.
 * It parses only the fields we need (added_tokens + model.vocab) with a streaming scan, so the
 * 6.4 MB JSON never becomes a full DOM tree on a phone.
 */
public final class Tokenizer {

    private static final char SP = '\u2581';

    private final Map<String, Integer> vocab = new HashMap<>();
    private final String[] idToToken;
    private final float[] scores;
    private final int eosId;
    private final int unkId;
    private final int padId;
    private final int maxTokenLen;

    private Tokenizer(String[] idToToken, float[] scores, int eosId, int unkId, int padId) {
        this.idToToken = idToToken;
        this.scores = scores;
        this.eosId = eosId;
        this.unkId = unkId;
        this.padId = padId;
        int maxLen = 1;
        for (int i = 0; i < idToToken.length; i++) {
            String t = idToToken[i];
            if (t != null) vocab.put(t, i);
            if (t != null && t.length() > maxLen) maxLen = t.length();
        }
        this.maxTokenLen = Math.min(maxLen, 40);
    }

    public static Tokenizer load(File file) throws IOException {
        String json = readUtf8(file);
        int addedPos = json.indexOf("\"added_tokens\"");
        int eos = -1, unk = -1, pad = -1;
        if (addedPos >= 0) {
            int arrStart = json.indexOf('[', addedPos);
            int arrEnd = findMatching(json, arrStart, '[', ']');
            int pos = arrStart + 1;
            while (pos < arrEnd) {
                int objStart = json.indexOf('{', pos);
                if (objStart < 0 || objStart >= arrEnd) break;
                int objEnd = findMatching(json, objStart, '{', '}');
                String content = null;
                int id = -1;
                int p = objStart + 1;
                while (p < objEnd) {
                    int q1 = json.indexOf('"', p);
                    if (q1 < 0 || q1 >= objEnd) break;
                    int[] cursor = {q1};
                    String key = parseString(json, cursor);
                    int colon = json.indexOf(':', cursor[0]);
                    if (colon < 0 || colon >= objEnd) break;
                    int v = skipWs(json, colon + 1);
                    if (v < objEnd && json.charAt(v) == '"') {
                        int[] vc = {v};
                        String value = parseString(json, vc);
                        if ("content".equals(key)) content = value;
                        p = vc[0];
                    } else {
                        int vEnd = v;
                        while (vEnd < objEnd && ",}] \n\r\t".indexOf(json.charAt(vEnd)) < 0) vEnd++;
                        if ("id".equals(key)) {
                            try {
                                id = Integer.parseInt(json.substring(v, vEnd).trim());
                            } catch (NumberFormatException ignored) {
                            }
                        }
                        p = vEnd;
                    }
                }
                if (content != null && id >= 0) {
                    if ("</s>".equals(content)) eos = id;
                    else if ("<unk>".equals(content)) unk = id;
                    else if ("<pad>".equals(content)) pad = id;
                }
                pos = objEnd + 1;
            }
        }

        int vocabPos = json.indexOf("\"vocab\"");
        if (vocabPos < 0) throw new IOException("no model.vocab in tokenizer.json");
        int vocabStart = json.indexOf('[', vocabPos);
        List<String> tokens = new ArrayList<>(66000);
        List<Float> tokenScores = new ArrayList<>(66000);
        int pos = skipWs(json, vocabStart + 1);
        int guard = 0;
        while (pos < json.length() && guard++ < 200000) {
            char c = json.charAt(pos);
            if (c == ']') break;
            if (c == ',') {
                pos = skipWs(json, pos + 1);
                continue;
            }
            if (c != '[') {
                pos = json.indexOf('[', pos);
                if (pos < 0) break;
            }
            int[] cursor = {pos + 1};
            cursor[0] = skipWs(json, cursor[0]);
            if (cursor[0] >= json.length() || json.charAt(cursor[0]) != '"') break;
            String token = parseString(json, cursor);
            int p = skipWs(json, cursor[0]);
            if (p < json.length() && json.charAt(p) == ',') p++;
            p = skipWs(json, p);
            int numEnd = p;
            while (numEnd < json.length() && ",] \n\r\t".indexOf(json.charAt(numEnd)) < 0) numEnd++;
            float score = 0f;
            try {
                score = Float.parseFloat(json.substring(p, numEnd).trim());
            } catch (NumberFormatException ignored) {
            }
            tokens.add(token);
            tokenScores.add(score);
            int close = json.indexOf(']', numEnd);
            if (close < 0) break;
            pos = skipWs(json, close + 1);
        }
        int n = tokens.size();
        if (n == 0) throw new IOException("empty vocab");
        String[] idToToken = new String[n];
        float[] scores = new float[n];
        for (int i = 0; i < n; i++) {
            idToToken[i] = tokens.get(i);
            scores[i] = tokenScores.get(i);
        }
        if (eos < 0) eos = 0;
        if (unk < 0) unk = 1;
        if (pad < 0) pad = n - 1;
        return new Tokenizer(idToToken, scores, eos, unk, pad);
    }

    public int vocabSize() {
        return idToToken.length;
    }

    public int eosId() {
        return eosId;
    }

    public int unkId() {
        return unkId;
    }

    public int padId() {
        return padId;
    }

    /** Looks up an added/target token id such as {@code >>cmn_Hans<<}; -1 if absent. */
    public int tokenId(String token) {
        Integer id = vocab.get(token);
        return id == null ? -1 : id;
    }

    /**
     * Encodes text for the encoder. If prefixId >= 0 it is inserted before the text
     * (OPUS-MT uses e.g. >>cmn_Hans<< for English to Chinese). Always ends with </s>.
     */
    public int[] encode(String text, int prefixId) {
        String norm = normalize(text);
        List<Integer> out = new ArrayList<>(64);
        if (prefixId >= 0) out.add(prefixId);
        String[] words = norm.split(" ");
        float minScore = 0f;
        for (float s : scores) if (s < minScore) minScore = s;
        float unkScore = minScore - 10f;
        for (String word : words) {
            if (word.isEmpty()) continue;
            String piece = SP + word;
            int n = piece.length();
            float[] best = new float[n + 1];
            int[] back = new int[n + 1];
            int[] backId = new int[n + 1];
            for (int i = 1; i <= n; i++) best[i] = Float.NEGATIVE_INFINITY;
            best[0] = 0f;
            for (int i = 0; i < n; i++) {
                if (best[i] == Float.NEGATIVE_INFINITY) continue;
                boolean matched = false;
                int maxJ = Math.min(n, i + maxTokenLen);
                for (int j = i + 1; j <= maxJ; j++) {
                    String sub = piece.substring(i, j);
                    Integer id = vocab.get(sub);
                    if (id == null) continue;
                    matched = true;
                    float cand = best[i] + scores[id];
                    if (cand > best[j]) {
                        best[j] = cand;
                        back[j] = i;
                        backId[j] = id;
                    }
                }
                if (!matched || best[i + 1] == Float.NEGATIVE_INFINITY) {
                    float cand = best[i] + unkScore;
                    if (cand > best[i + 1]) {
                        best[i + 1] = cand;
                        back[i + 1] = i;
                        backId[i + 1] = unkId;
                    }
                }
            }
            List<Integer> rev = new ArrayList<>();
            int p = n;
            while (p > 0) {
                int b = back[p];
                rev.add(backId[p]);
                if (b == p) break;
                p = b;
            }
            for (int i = rev.size() - 1; i >= 0; i--) out.add(rev.get(i));
        }
        if (out.size() >= 128) {
            int keep = prefixId >= 0 ? 126 : 127;
            List<Integer> trunc = new ArrayList<>(out.subList(0, Math.min(keep, out.size())));
            trunc.add(eosId);
            return toIntArray(trunc);
        }
        out.add(eosId);
        return toIntArray(out);
    }

    public String decode(int[] ids, int length) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            int id = ids[i];
            if (id == eosId || id == unkId || id == padId) continue;
            if (id < 0 || id >= idToToken.length) continue;
            String t = idToToken[id];
            if (t == null) continue;
            if (t.startsWith(">>") && t.endsWith("<<")) continue;
            sb.append(t);
        }
        String s = sb.toString().replace(SP, ' ');
        return s.trim();
    }

    private static int[] toIntArray(List<Integer> list) {
        int[] a = new int[list.size()];
        for (int i = 0; i < a.length; i++) a[i] = list.get(i);
        return a;
    }

    private static String normalize(String text) {
        if (text == null) return "";
        String s = Normalizer.normalize(text, Normalizer.Form.NFKC);
        StringBuilder sb = new StringBuilder(s.length());
        boolean lastSpace = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ws = Character.isWhitespace(c) || c == '\u00A0';
            if (ws) {
                if (!lastSpace) {
                    sb.append(' ');
                    lastSpace = true;
                }
            } else {
                sb.append(c);
                lastSpace = false;
            }
        }
        int end = sb.length();
        while (end > 0 && sb.charAt(end - 1) == ' ') end--;
        sb.setLength(end);
        return sb.toString();
    }

    private static int skipWs(String s, int p) {
        while (p < s.length() && Character.isWhitespace(s.charAt(p))) p++;
        return p;
    }

    /** Parses a JSON string starting at the quote at pos[0]; advances pos[0] past the closing quote. */
    private static String parseString(String s, int[] pos) {
        int p = pos[0];
        if (s.charAt(p) != '"') return "";
        p++;
        StringBuilder sb = new StringBuilder();
        while (p < s.length()) {
            char c = s.charAt(p++);
            if (c == '"') break;
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (p >= s.length()) break;
            char e = s.charAt(p++);
            switch (e) {
                case '"': sb.append('"'); break;
                case '\\': sb.append('\\'); break;
                case '/': sb.append('/'); break;
                case 'b': sb.append('\b'); break;
                case 'f': sb.append('\f'); break;
                case 'n': sb.append('\n'); break;
                case 'r': sb.append('\r'); break;
                case 't': sb.append('\t'); break;
                case 'u':
                    if (p + 4 <= s.length()) {
                        try {
                            sb.append((char) Integer.parseInt(s.substring(p, p + 4), 16));
                        } catch (NumberFormatException ignored) {
                        }
                        p += 4;
                    }
                    break;
                default: sb.append(e); break;
            }
        }
        pos[0] = p;
        return sb.toString();
    }

    private static int findMatching(String s, int start, char open, char close) {
        int depth = 0;
        boolean inStr = false;
        for (int i = start; i < s.length(); i++) {
            char c = s.charAt(i);
            if (inStr) {
                if (c == '\\') i++;
                else if (c == '"') inStr = false;
                continue;
            }
            if (c == '"') inStr = true;
            else if (c == open) depth++;
            else if (c == close) {
                depth--;
                if (depth == 0) return i;
            }
        }
        return s.length() - 1;
    }

    private static String readUtf8(File file) throws IOException {
        FileInputStream in = new FileInputStream(file);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(file.length(), 16 * 1024 * 1024));
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
    }
}
