package com.shixiuhai.localinterp.core;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.HashMap;

/**
 * Silero VAD through ONNX Runtime Java API (same silero_vad.onnx that TinyASR ships).
 * Window: 64-sample context + 512 new samples at 16 kHz; state [2,1,128] persists across chunks.
 * Pure Java so speech/noise decisions are robust on real phone microphones.
 */
public final class Vad implements AutoCloseable {

    private static final int BLOCK = 512;
    private static final int CONTEXT = 64;

    private final OrtEnvironment env;
    private final OrtSession session;
    private final float[] state = new float[2 * 128];
    private final float[] context = new float[CONTEXT];
    private final float[] pending = new float[BLOCK];
    private int pendingLen;
    private float lastProb;

    private Vad(OrtEnvironment env, OrtSession session) {
        this.env = env;
        this.session = session;
    }

    public static Vad load(File model) throws Exception {
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
        opts.setIntraOpNumThreads(1);
        opts.setInterOpNumThreads(1);
        opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        try {
            OrtSession s = env.createSession(model.getAbsolutePath(), opts);
            return new Vad(env, s);
        } catch (Exception e) {
            opts.close();
            throw e;
        }
    }

    public void reset() {
        java.util.Arrays.fill(state, 0f);
        java.util.Arrays.fill(context, 0f);
        java.util.Arrays.fill(pending, 0f);
        pendingLen = 0;
        lastProb = 0f;
    }

    /** Adds PCM samples and returns the maximum speech probability of the blocks completed. */
    public synchronized float add(float[] chunk) {
        float maxProb = -1f;
        for (int i = 0; i < chunk.length; i++) {
            pending[pendingLen++] = chunk[i];
            if (pendingLen == BLOCK) {
                float p = runBlock();
                if (p > maxProb) maxProb = p;
                pendingLen = 0;
            }
        }
        if (maxProb >= 0f) {
            lastProb = maxProb;
            return maxProb;
        }
        return lastProb;
    }

    public synchronized boolean isSpeech(float[] chunk) {
        return add(chunk) >= 0.5f;
    }

    private float runBlock() {
        float[] input = new float[CONTEXT + BLOCK];
        System.arraycopy(context, 0, input, 0, CONTEXT);
        System.arraycopy(pending, 0, input, CONTEXT, BLOCK);
        OnnxTensor inT = null;
        OnnxTensor stT = null;
        OnnxTensor srT = null;
        try {
            inT = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), new long[]{1, CONTEXT + BLOCK});
            stT = OnnxTensor.createTensor(env, FloatBuffer.wrap(state), new long[]{2, 1, 128});
            srT = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[]{16000}), new long[0]);
            HashMap<String, OnnxTensor> feed = new HashMap<>();
            feed.put("input", inT);
            feed.put("state", stT);
            feed.put("sr", srT);
            try (OrtSession.Result r = session.run(feed)) {
                OnnxTensor out = (OnnxTensor) r.get("output").orElse(null);
                OnnxTensor newState = (OnnxTensor) r.get("stateN").orElse(null);
                float prob = 0f;
                if (out != null) {
                    FloatBuffer fb = out.getFloatBuffer();
                    if (fb.hasRemaining()) prob = fb.get(0);
                }
                if (newState != null) {
                    FloatBuffer sb = newState.getFloatBuffer();
                    for (int i = 0; i < state.length && sb.hasRemaining(); i++) state[i] = sb.get();
                }
                System.arraycopy(pending, BLOCK - CONTEXT, context, 0, CONTEXT);
                return prob;
            }
        } catch (Exception e) {
            return 0f;
        } finally {
            try {
                if (inT != null) inT.close();
                if (stT != null) stT.close();
                if (srT != null) srT.close();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public synchronized void close() {
        try {
            session.close();
        } catch (Exception ignored) {
        }
    }
}
