package com.shixiuhai.localinterp.core;

/**
 * Cheap script consistency check for an ASR result. Used to detect a wrong LanguageGate guess:
 * e.g. the English pack produces no text (or the Chinese pack produces Latin text) for English
 * speech. Pure Java so it can be unit-tested on the host.
 */
public final class ScriptCheck {

    private ScriptCheck() {
    }

    /**
     * True when the recognized text looks like a plausible transcription in {@code lang}.
     * For languages sharing a script this is necessarily permissive (Latin for en/es/fr/de/uz).
     */
    public static boolean matches(String lang, String text) {
        if (lang == null || text == null) return false;
        String t = text.trim();
        if (t.isEmpty()) return false;
        int han = 0, kana = 0, cyr = 0, lat = 0, other = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isDigit(c)) continue;
            if (c >= 0x4E00 && c <= 0x9FFF) han++;
            else if ((c >= 0x3040 && c <= 0x30FF)) kana++;
            else if (c >= 0x0400 && c <= 0x04FF) cyr++;
            else if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) lat++;
            else if (Character.isLetter(c)) other++;
        }
        int letters = han + kana + cyr + lat + other;
        if (letters == 0) {
            // Digits / punctuation only: do not claim a mismatch (e.g. "2026").
            return true;
        }
        switch (lang) {
            case Langs.ZH:
                return han > 0 && (han + kana) * 4 >= letters;
            case Langs.JA:
                return (han + kana) > 0 && (han + kana) * 4 >= letters;
            case Langs.RU:
            case Langs.UK:
                return cyr > 0 && cyr * 3 >= letters;
            case Langs.UZ:
                return (lat + cyr) * 3 >= letters;
            default:
                return lat > 0 && lat * 3 >= letters;
        }
    }

    public static boolean mismatch(String lang, String text) {
        return !matches(lang, text);
    }
}
