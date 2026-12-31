package com.shixiuhai.localinterp.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Supported language registry: display names, TinyASR pack/session codes, tinylid codes,
 * Piper voice files and the OPUS-MT routing (dedicated bilingual model, multilingual hub, or
 * pivot through English).
 */
public final class Langs {

    public static final String ZH = "zh";
    public static final String EN = "en";
    public static final String UZ = "uz";
    public static final String RU = "ru";
    public static final String UK = "uk";
    public static final String JA = "ja";
    public static final String ES = "es";
    public static final String FR = "fr";
    public static final String DE = "de";

    public static final String[] ORDER = {ZH, EN, UZ, RU, UK, JA, ES, FR, DE};

    public static final class Info {
        public final String code;
        public final String name;
        public final String english;
        public final String lidCode;
        public final String asrPack;
        public final String asrCode;
        public final String ttsModel;
        public final boolean ttsEspeak;

        Info(String code, String name, String english, String lidCode,
             String asrPack, String asrCode, String ttsModel, boolean ttsEspeak) {
            this.code = code;
            this.name = name;
            this.english = english;
            this.lidCode = lidCode;
            this.asrPack = asrPack;
            this.asrCode = asrCode;
            this.ttsModel = ttsModel;
            this.ttsEspeak = ttsEspeak;
        }
    }

    private static final Map<String, Info> MAP = new LinkedHashMap<>();

    static {
        add(new Info(ZH, "中文", "Chinese", "zh", "zh", "zh-Hans", "zh_CN-chaowen-medium.onnx", false));
        add(new Info(EN, "English", "English", "en", "en-ru-uk", "en", "en_US-joe-medium.onnx", false));
        add(new Info(UZ, "Oʻzbekcha", "Uzbek", "uz", "uz", "uz-Latn", "uz_UZ-cv30fd02-medium.onnx", true));
        add(new Info(RU, "Русский", "Russian", "ru", "en-ru-uk", "ru", "ru_RU-denis-medium.onnx", true));
        add(new Info(UK, "Українська", "Ukrainian", "uk", "en-ru-uk", "uk", "uk_UA-lada-medium.onnx", true));
        add(new Info(JA, "日本語", "Japanese", "ja", "ja", "ja", "ja_JP-kokoro-medium.onnx", true));
        add(new Info(ES, "Español", "Spanish", "es", "en-es-it-pt", "es", "es_ES-carlfm-medium.onnx", true));
        add(new Info(FR, "Français", "French", "fr", "fr-de", "fr", "fr_FR-siwis-medium.onnx", true));
        add(new Info(DE, "Deutsch", "German", "de", "fr-de", "de", "de_DE-kerstin-medium.onnx", true));
    }

    private Langs() {
    }

    private static void add(Info i) {
        MAP.put(i.code, i);
    }

    public static boolean has(String code) {
        return code != null && MAP.containsKey(code);
    }

    public static Info info(String code) {
        Info i = code == null ? null : MAP.get(code);
        return i != null ? i : MAP.get(ZH);
    }

    public static String name(String code) {
        return info(code).name;
    }

    public static String label(String code) {
        Info i = info(code);
        return i.name + (i.name.equals(i.english) ? "" : " · " + i.english);
    }

    public static String asrPack(String code) {
        return info(code).asrPack;
    }

    public static String asrCode(String code) {
        return info(code).asrCode;
    }

    public static String lidCode(String code) {
        return info(code).lidCode;
    }

    public static String other(String pairA, String pairB, String spoken) {
        return pairA.equals(spoken) ? pairB : pairA;
    }

    /** OPUS-MT direction key used to translate directly between two languages, or null if a pivot is needed. */
    public static String directDirection(String src, String tgt) {
        if (src.equals(tgt)) return null;
        // Every language has a dedicated OPUS-MT / HPLT bilingual model against English
        // (higher quality than the shared mul hub; non-English pairs pivot through English).
        if (!EN.equals(src) && !EN.equals(tgt)) return null;
        String other = EN.equals(src) ? tgt : src;
        if (!MAP.containsKey(other)) return null;
        return src + "-" + tgt;
    }

    private static void addPathDirections(List<String> out, String src, String tgt) {
        if (src.equals(tgt)) return;
        String direct = directDirection(src, tgt);
        if (direct != null) {
            if (!out.contains(direct)) out.add(direct);
            return;
        }
        String first = directDirection(src, EN);
        String second = directDirection(EN, tgt);
        if (first != null && !out.contains(first)) out.add(first);
        if (second != null && !out.contains(second)) out.add(second);
    }

    /** All MT direction folders needed for a bidirectional conversation between pairA and pairB. */
    public static List<String> mtDirections(String pairA, String pairB) {
        List<String> out = new ArrayList<>();
        addPathDirections(out, pairA, pairB);
        addPathDirections(out, pairB, pairA);
        return out;
    }
}
