package com.shixiuhai.localinterp.asr;

import com.shixiuhai.localinterp.core.Langs;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Owns TinyASR language packs and tinylid. Packs are loaded lazily, one per language group
 * (e.g. en-ru-uk covers en, ru and uk), and unused packs can be released on pair changes.
 * Call from one worker thread.
 */
public final class AsrEngine {

    private static final int THREADS = 4;

    private final File tinyDir;
    private final Map<String, Long> packs = new HashMap<>();
    private long lid;
    private boolean loaded;
    private final int beam;

    public AsrEngine(File modelsRoot, int beam) {
        this.tinyDir = new File(modelsRoot, "tinyasr");
        this.beam = beam;
    }

    private File vadFile() {
        return new File(tinyDir, "silero_vad.onnx");
    }

    private File paraFile() {
        return new File(tinyDir, "tinypar.tpar");
    }

    public synchronized void ensureLoaded() throws IOException {
        if (loaded) return;
        File lidFile = new File(tinyDir, "tinylid.bin");
        try {
            lid = TinyAsr.nativeLoadLid(lidFile.getAbsolutePath(), vadFile().getAbsolutePath());
            TinyAsr.nativeLidSetThreads(lid, THREADS);
        } catch (RuntimeException e) {
            close();
            throw new IOException("加载 TinyASR 模型失败: " + e.getMessage(), e);
        }
        loaded = true;
    }

    private long pack(String packName) throws IOException {
        Long existing = packs.get(packName);
        if (existing != null) return existing;
        File f = new File(tinyDir, packName + ".tzf");
        if (!f.isFile()) throw new IOException("缺少语言包: " + f.getName());
        try {
            long h = TinyAsr.nativeLoadModels(f.getAbsolutePath(), vadFile().getAbsolutePath(), paraFile().getAbsolutePath());
            TinyAsr.nativeSetThreads(h, THREADS);
            packs.put(packName, h);
            return h;
        } catch (RuntimeException e) {
            throw new IOException("加载语言包失败 " + packName + ": " + e.getMessage(), e);
        }
    }

    /** Frees language packs not needed by the given languages (called before starting a new session). */
    public synchronized void retain( String... langs) {
        List<String> keep = new ArrayList<>();
        for (String lang : langs) {
            String p = Langs.asrPack(lang);
            if (!keep.contains(p)) keep.add(p);
        }
        List<String> drop = new ArrayList<>();
        for (String p : packs.keySet()) {
            if (!keep.contains(p)) drop.add(p);
        }
        for (String p : drop) {
            Long h = packs.remove(p);
            if (h != null && h != 0) TinyAsr.nativeFreeModels(h);
        }
    }

    public long newSession(String lang) throws IOException {
        String packName = Langs.asrPack(lang);
        long models = pack(packName);
        return TinyAsr.nativeNewSession(models, Langs.asrCode(lang), beam);
    }

    public String push(long session, float[] pcm, int length) {
        return TinyAsr.nativePush(session, pcm, length);
    }

    public String finish(long session) {
        return TinyAsr.nativeFinish(session);
    }

    public void freeSession(long session) {
        TinyAsr.nativeFreeSession(session);
    }

    public Map<String, Float> lidPredict(float[] pcm, int length) {
        Map<String, Float> out = new HashMap<>();
        if (lid == 0 || pcm == null || length <= 0) return out;
        try {
            String json = TinyAsr.nativeLidPredict(lid, pcm, length);
            if (json == null) return out;
            JSONObject o = new JSONObject(json);
            for (Iterator<String> it = o.keys(); it.hasNext(); ) {
                String k = it.next();
                out.put(k, (float) o.optDouble(k, 0.0));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public synchronized void close() {
        if (lid != 0) {
            TinyAsr.nativeFreeLid(lid);
            lid = 0;
        }
        for (Long h : packs.values()) {
            if (h != null && h != 0) TinyAsr.nativeFreeModels(h);
        }
        packs.clear();
        loaded = false;
    }

    public synchronized boolean isLoaded() {
        return loaded;
    }

    public int version() {
        try {
            return TinyAsr.nativeVersion();
        } catch (Throwable t) {
            return -1;
        }
    }
}
