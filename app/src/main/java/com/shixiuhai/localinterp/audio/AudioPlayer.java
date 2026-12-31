package com.shixiuhai.localinterp.audio;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

/** Plays float PCM through AudioTrack with audio focus, per-playback cancel token and reliable callback. */
public final class AudioPlayer {

    private static final class Playback {
        volatile boolean cancelled;
        Thread thread;
        AudioTrack track;
        AudioFocusRequest focusRequest;
    }

    private final AudioManager audioManager;
    private Playback current;

    public AudioPlayer(Context context) {
        this.audioManager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
    }

    public synchronized void play(float[] samples, int sampleRate, Runnable onDone) {
        cancelCurrent();
        Playback pb = new Playback();
        current = pb;
        pb.thread = new Thread(() -> runPlay(pb, samples, sampleRate, onDone), "tts-player");
        pb.thread.start();
    }

    private void runPlay(Playback pb, float[] samples, int sampleRate, Runnable onDone) {
        AudioTrack t = null;
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            if (audioManager != null) {
                AudioFocusRequest req = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(attrs)
                        .setOnAudioFocusChangeListener(change -> {
                            if (change == AudioManager.AUDIOFOCUS_LOSS
                                    || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                                stop();
                            }
                        })
                        .build();
                pb.focusRequest = req;
                try {
                    audioManager.requestAudioFocus(req);
                } catch (Exception ignored) {
                }
            }
            int minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) minBuf = sampleRate * 2 / 10;
            int bufSize = Math.max(minBuf * 3, 8192);
            AudioFormat fmt = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();
            t = new AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(bufSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            pb.track = t;
            t.play();
            int chunk = 2048;
            short[] buf = new short[Math.min(chunk, Math.max(1, samples.length))];
            int pos = 0;
            while (pos < samples.length && !pb.cancelled) {
                int n = Math.min(chunk, samples.length - pos);
                for (int i = 0; i < n; i++) {
                    float v = Math.max(-1f, Math.min(1f, samples[pos + i]));
                    buf[i] = (short) Math.round(v * 32767f);
                }
                int written = t.write(buf, 0, n);
                if (written <= 0) break;
                pos += n;
            }
            try {
                t.stop();
            } catch (Exception ignored) {
            }
        } catch (Exception ignored) {
        } finally {
            if (t != null) {
                try {
                    t.release();
                } catch (Exception ignored) {
                }
            }
            if (pb.focusRequest != null && audioManager != null) {
                try {
                    audioManager.abandonAudioFocusRequest(pb.focusRequest);
                } catch (Exception ignored) {
                }
            }
            synchronized (AudioPlayer.this) {
                if (current == pb) {
                    current = null;
                    pb.track = null;
                }
            }
            if (onDone != null) onDone.run();
        }
    }

    /** Stops the current playback; the worker still releases resources and invokes its callback. */
    private void cancelCurrent() {
        Playback pb = current;
        if (pb == null) return;
        pb.cancelled = true;
        AudioTrack t = pb.track;
        if (t != null) {
            try {
                t.pause();
                t.flush();
                t.stop();
            } catch (Exception ignored) {
            }
        }
        if (pb.thread != null) pb.thread.interrupt();
        current = null;
    }

    public synchronized void stop() {
        cancelCurrent();
    }

    public synchronized boolean isPlaying() {
        return current != null;
    }
}
