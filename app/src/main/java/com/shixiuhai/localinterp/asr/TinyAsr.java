package com.shixiuhai.localinterp.asr;

/**
 * JNI wrapper for the TinyASR C API (dkaraush/tinyasr, Apache-2.0).
 * All calls are made from a single worker thread in AsrEngine; the C API is not
 * thread-safe per session/models object.
 */
public final class TinyAsr {

    static {
        System.loadLibrary("tinyasr_jni");
    }

    private TinyAsr() {
    }

    public static native int nativeVersion();

    public static native long nativeLoadModels(String asrPath, String vadPath, String paraPath);

    public static native void nativeFreeModels(long models);

    public static native void nativeSetThreads(long models, int threads);

    public static native int nativeLangCount(long models);

    public static native String nativeLang(long models, int index);

    public static native long nativeNewSession(long models, String lang, int beam);

    public static native String nativePush(long session, float[] pcm, int length);

    public static native String nativeFinish(long session);

    public static native void nativeFreeSession(long session);

    public static native long nativeLoadLid(String lidPath, String vadPath);

    public static native void nativeFreeLid(long lid);

    public static native void nativeLidSetThreads(long lid, int threads);

    /** JSON object mapping tinylid language code to probability, e.g. {"zh":0.96,"en":0.01,...}. */
    public static native String nativeLidPredict(long lid, float[] pcm, int length);
}
