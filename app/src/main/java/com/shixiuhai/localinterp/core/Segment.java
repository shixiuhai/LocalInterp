package com.shixiuhai.localinterp.core;

/** One recognized utterance with its translation and timing. */
public final class Segment {
    public final int id;
    public final String srcLang;
    public final String tgtLang;
    public final String source;
    public final String translation;
    public final long mtMs;
    public final long ttsMs;
    public final long e2eMs;
    public final int ttsSamples;
    public final String note;

    public Segment(int id, String srcLang, String tgtLang, String source, String translation,
                   long mtMs, long ttsMs, long e2eMs, int ttsSamples, String note) {
        this.id = id;
        this.srcLang = srcLang;
        this.tgtLang = tgtLang;
        this.source = source;
        this.translation = translation;
        this.mtMs = mtMs;
        this.ttsMs = ttsMs;
        this.e2eMs = e2eMs;
        this.ttsSamples = ttsSamples;
        this.note = note;
    }
}
