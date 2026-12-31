package com.shixiuhai.localinterp.audio;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class WavUtils {

    public static final class Wav {
        public final float[] samples;
        public final int sampleRate;

        public Wav(float[] samples, int sampleRate) {
            this.samples = samples;
            this.sampleRate = sampleRate;
        }
    }

    private WavUtils() {
    }

    public static Wav readWav16k(File file) throws IOException {
        return readWav(file, 16000);
    }

    public static Wav readWav(File file, int targetRate) throws IOException {
        byte[] all = readAll(file);
        if (all.length < 44 || all[0] != 'R' || all[1] != 'I' || all[2] != 'F' || all[3] != 'F') {
            throw new IOException("not a RIFF/WAV file");
        }
        ByteBuffer bb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 12;
        int channels = 1;
        int sampleRate = 16000;
        int bits = 16;
        int dataOff = -1;
        int dataLen = 0;
        while (pos + 8 <= all.length) {
            int id0 = all[pos] & 0xff, id1 = all[pos + 1] & 0xff, id2 = all[pos + 2] & 0xff, id3 = all[pos + 3] & 0xff;
            int len = bb.getInt(pos + 4);
            int body = pos + 8;
            if (id0 == 'f' && id1 == 'm' && id2 == 't' && id3 == ' ') {
                channels = bb.getShort(body + 2) & 0xffff;
                sampleRate = bb.getInt(body + 4);
                bits = bb.getShort(body + 14) & 0xffff;
            } else if (id0 == 'd' && id1 == 'a' && id2 == 't' && id3 == 'a') {
                dataOff = body;
                dataLen = Math.min(len, all.length - body);
                break;
            }
            pos = body + len + (len & 1);
        }
        if (dataOff < 0) throw new IOException("no data chunk");
        if (bits != 16) throw new IOException("only PCM16 wav is supported (bits=" + bits + ")");
        int frames = dataLen / (2 * channels);
        float[] mono = new float[frames];
        int p = dataOff;
        for (int i = 0; i < frames; i++) {
            int sum = 0;
            for (int c = 0; c < channels; c++) {
                short s = bb.getShort(p);
                p += 2;
                sum += s;
            }
            mono[i] = (sum / (float) channels) / 32768.0f;
        }
        if (sampleRate != targetRate) {
            mono = resample(mono, sampleRate, targetRate);
        }
        return new Wav(mono, targetRate);
    }

    public static float[] resample(float[] in, int fromRate, int toRate) {
        if (fromRate == toRate || in.length == 0) return in;
        int outLen = (int) Math.round(in.length * (double) toRate / fromRate);
        if (outLen <= 0) return new float[0];
        float[] out = new float[outLen];
        double step = (in.length - 1.0) / Math.max(1, outLen - 1);
        for (int i = 0; i < outLen; i++) {
            double x = i * step;
            int i0 = (int) Math.floor(x);
            int i1 = Math.min(in.length - 1, i0 + 1);
            double f = x - i0;
            out[i] = (float) (in[i0] * (1 - f) + in[i1] * f);
        }
        return out;
    }

    public static void writeWav(File file, float[] samples, int sampleRate) throws IOException {
        int dataLen = samples.length * 2;
        ByteBuffer bb = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN);
        bb.put("RIFF".getBytes("US-ASCII"));
        bb.putInt(36 + dataLen);
        bb.put("WAVE".getBytes("US-ASCII"));
        bb.put("fmt ".getBytes("US-ASCII"));
        bb.putInt(16);
        bb.putShort((short) 1);
        bb.putShort((short) 1);
        bb.putInt(sampleRate);
        bb.putInt(sampleRate * 2);
        bb.putShort((short) 2);
        bb.putShort((short) 16);
        bb.put("data".getBytes("US-ASCII"));
        bb.putInt(dataLen);
        for (float f : samples) {
            int v = (int) Math.round(Math.max(-1f, Math.min(1f, f)) * 32767f);
            bb.putShort((short) v);
        }
        File parent = file.getParentFile();
        if (parent != null) parent.mkdirs();
        FileOutputStream out = new FileOutputStream(file);
        try {
            out.write(bb.array());
        } finally {
            out.close();
        }
    }

    public static float[] concat(float[] a, float[] b) {
        if (a == null) return b == null ? new float[0] : b;
        if (b == null) return a;
        float[] out = new float[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static byte[] readAll(File file) throws IOException {
        FileInputStream in = new FileInputStream(file);
        try {
            byte[] buf = new byte[(int) Math.min(file.length(), Integer.MAX_VALUE)];
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) break;
                off += n;
            }
            if (off == buf.length) return buf;
            byte[] trimmed = new byte[off];
            System.arraycopy(buf, 0, trimmed, 0, off);
            return trimmed;
        } finally {
            in.close();
        }
    }
}
