package com.shixiuhai.localinterp.core;

/**
 * Chooses between two ASR transcripts of the same utterance (two language packs) when the
 * language gate is uncertain or the first transcript looks wrong.
 *
 * TinyASR's wrong-language pack often does not stay silent: an English pack fed Chinese audio can
 * emit a short English hallucination ("Can show that yesterday…") that still passes a script check.
 * Character length is therefore NOT a valid tie-breaker (English characters are longer than a
 * Chinese sentence, which would wrongly flip Chinese speech to English). Instead each transcript
 * carries its word-timing coverage = last word end / utterance duration: the correct pack aligns
 * words across the whole utterance (~0.7–0.95), while a wrong-pack hallucination stops early
 * (~0.0–0.3). Script match is checked first, coverage breaks the tie. Pure Java for host tests.
 */
public final class LangArbiter {

    private LangArbiter() {
    }

    public static final class Candidate {
        public final String lang;
        public final String text;
        public final float coverage;

        public Candidate(String lang, String text, float coverage) {
            this.lang = lang;
            this.text = text == null ? "" : text.trim();
            this.coverage = Math.max(0f, Math.min(1f, coverage));
        }
    }

    public static final class Decision {
        public final String lang;
        public final String text;
        public final boolean switched;

        Decision(String lang, String text, boolean switched) {
            this.lang = lang;
            this.text = text;
            this.switched = switched;
        }
    }

    /** Coverage difference required to overrule a script-valid primary transcript. */
    public static final float COVERAGE_GAP = 0.15f;

    public static Decision choose(Candidate primary, Candidate alt) {
        String pText = primary == null ? "" : primary.text;
        String aText = alt == null ? "" : alt.text;
        boolean pEmpty = pText.isEmpty();
        boolean aEmpty = aText.isEmpty();
        if (pEmpty && aEmpty) {
            return new Decision(primary == null ? null : primary.lang, "", false);
        }
        if (aEmpty) return new Decision(primary.lang, pText, false);
        if (pEmpty) return new Decision(alt.lang, aText, true);

        boolean pOk = ScriptCheck.matches(primary.lang, pText);
        boolean aOk = ScriptCheck.matches(alt.lang, aText);
        if (pOk && !aOk) return new Decision(primary.lang, pText, false);
        if (!pOk && aOk) return new Decision(alt.lang, aText, true);
        if (!pOk) {
            // Neither transcript matches its own language's script: keep the better aligned one.
            boolean useAlt = alt.coverage > primary.coverage;
            return new Decision(useAlt ? alt.lang : primary.lang, useAlt ? aText : pText, useAlt);
        }
        // Both match their own script (e.g. Chinese text from zh pack vs an English hallucination
        // from en pack). The pack that actually tracked the whole utterance wins.
        boolean useAlt = alt.coverage >= primary.coverage + COVERAGE_GAP;
        return new Decision(useAlt ? alt.lang : primary.lang, useAlt ? aText : pText, useAlt);
    }
}
