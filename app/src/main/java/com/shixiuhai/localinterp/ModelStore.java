package com.shixiuhai.localinterp;

import android.content.Context;
import android.content.res.AssetManager;

import com.shixiuhai.localinterp.core.Langs;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/**
 * Extracts bundled models from APK assets on demand. Manifest v2 tags every file with a
 * group (shared / asr:<pack> / tts:<lang> / mt:<direction>); only the files needed for the
 * active language pair are extracted, so switching languages does not duplicate the 1 GB
 * payload on the phone's storage.
 */
public final class ModelStore {

    public interface Progress {
        void onProgress(long done, long total, String name);
    }

    private static final String MANIFEST = "models/manifest.json";

    private final Context context;
    private final File root;
    private JSONObject manifestCache;
    private List<FileEntry> entriesCache;

    private static final class FileEntry {
        String asset;
        String out;
        boolean gzip;
        long size;
        String sha;
        String group;
    }

    private static final class Plan {
        final List<FileEntry> files = new ArrayList<>();
        long totalBytes;
        long missingBytes;
    }

    public ModelStore(Context context) {
        this.context = context.getApplicationContext();
        this.root = new File(this.context.getFilesDir(), "models");
    }

    public File getRoot() {
        return root;
    }

    private synchronized List<FileEntry> entries() throws IOException {
        if (entriesCache != null) return entriesCache;
        AssetManager assets = context.getAssets();
        String text = readAssetText(assets, MANIFEST);
        try {
            JSONObject manifest = new JSONObject(text);
            manifestCache = manifest;
            JSONArray files = manifest.getJSONArray("files");
            List<FileEntry> out = new ArrayList<>(files.length());
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.getJSONObject(i);
                FileEntry e = new FileEntry();
                e.asset = f.getString("asset");
                e.out = f.getString("out");
                e.gzip = f.optBoolean("gzip", false);
                e.size = f.getLong("size");
                e.sha = f.getString("sha256");
                e.group = f.optString("group", "shared");
                out.add(e);
            }
            entriesCache = out;
            return out;
        } catch (JSONException e) {
            throw new IOException("manifest 解析失败: " + e.getMessage(), e);
        }
    }

    private Set<String> groupsForPair(String pairA, String pairB) {
        Set<String> groups = new HashSet<>();
        groups.add("shared");
        groups.add("asr:" + Langs.asrPack(pairA));
        groups.add("asr:" + Langs.asrPack(pairB));
        groups.add("tts:" + pairA);
        groups.add("tts:" + pairB);
        for (String d : Langs.mtDirections(pairA, pairB)) groups.add("mt:" + d);
        return groups;
    }

    private Plan planForPair(String pairA, String pairB) throws IOException {
        Set<String> groups = groupsForPair(pairA, pairB);
        Plan plan = new Plan();
        for (FileEntry e : entries()) {
            if (!groups.contains(e.group)) continue;
            plan.files.add(e);
            plan.totalBytes += e.size;
            File dst = new File(root, e.out);
            if (!(dst.isFile() && dst.length() == e.size)) plan.missingBytes += e.size;
        }
        return plan;
    }

    /** True when every file required for this pair is already extracted with the expected size. */
    public boolean isReadyForPair(String pairA, String pairB) {
        try {
            Plan plan = planForPair(pairA, pairB);
            return !plan.files.isEmpty() && plan.missingBytes == 0;
        } catch (IOException e) {
            return false;
        }
    }

    /** Missing bytes for this pair (used to decide whether to show the extraction screen). */
    public long missingBytesForPair(String pairA, String pairB) {
        try {
            return planForPair(pairA, pairB).missingBytes;
        } catch (IOException e) {
            return -1;
        }
    }

    public void ensureForPair(String pairA, String pairB, Progress progress) throws IOException {
        AssetManager assets = context.getAssets();
        Plan plan = planForPair(pairA, pairB);
        long total = plan.totalBytes;
        long done = 0;
        for (FileEntry e : plan.files) {
            File dst = new File(root, e.out);
            if (dst.isFile() && dst.length() == e.size) {
                done += e.size;
                if (progress != null) progress.onProgress(done, total, e.out);
                continue;
            }
            File parent = dst.getParentFile();
            if (parent != null) parent.mkdirs();
            File tmp = new File(dst.getAbsolutePath() + ".tmp");
            copyAsset(assets, e.asset, tmp, e.gzip, progress, done, total, e.out);
            String got = sha256(tmp);
            if (tmp.length() != e.size || !got.equals(e.sha)) {
                long badLen = tmp.length();
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                throw new IOException("模型校验失败: " + e.out + " (len=" + badLen + "/" + e.size + ")");
            }
            if (dst.exists() && !dst.delete()) {
                throw new IOException("无法替换旧模型: " + dst);
            }
            if (!tmp.renameTo(dst)) {
                throw new IOException("无法写入模型: " + dst);
            }
            done += e.size;
            if (progress != null) progress.onProgress(done, total, e.out);
        }
        if (progress != null) progress.onProgress(total, total, "ready");
    }

    private void copyAsset(AssetManager assets, String asset, File tmp, boolean gzip,
                           Progress progress, long doneBase, long total, String name) throws IOException {
        InputStream raw = null;
        OutputStream out = null;
        try {
            raw = assets.open(asset);
            InputStream in = new BufferedInputStream(raw, 1 << 20);
            if (gzip) in = new GZIPInputStream(in, 1 << 16);
            out = new BufferedOutputStream(new FileOutputStream(tmp), 1 << 20);
            byte[] buf = new byte[1 << 20];
            long written = 0;
            long last = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                written += n;
                long now = System.currentTimeMillis();
                if (progress != null && now - last > 250) {
                    last = now;
                    progress.onProgress(doneBase + written, total, name);
                }
            }
            out.flush();
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
            if (raw != null) {
                try {
                    raw.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static String readAssetText(AssetManager assets, String path) throws IOException {
        InputStream in = assets.open(path);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    public static String sha256(File file) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new IOException(e);
        }
        FileInputStream in = new FileInputStream(file);
        try {
            byte[] buf = new byte[1 << 20];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        } finally {
            in.close();
        }
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }
}
