package com.home.englishstudy;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single-thread non-blocking PCM WAV recorder.
 * Uses AudioRecord.READ_NON_BLOCKING so start/read/stop/release all happen strictly
 * on ONE thread in order — preventing legacy NVIDIA Tegra nvaudio_hw HAL deadlocks.
 */
public class WavRecorder {
    static final long MAX_RECORD_MS = 30_000L;
    private static class Session {
        final AtomicBoolean active = new AtomicBoolean(true);
        final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        final File outFile;
        volatile Thread worker;
        volatile int sampleRate = 16000;
        volatile String error = null;

        Session(File outFile) {
            this.outFile = outFile;
        }
    }

    private volatile Session currentSession;
    private Session stoppingSession;
    private volatile float currentAmplitude = 0f;
    private volatile boolean speechDetected = false;
    private volatile long lastSpeechMs = 0L;

    public void start(File outWav) throws Exception {
        if (stoppingSession != null && stoppingSession.worker.isAlive()) {
            throw new Exception("麦克风正在释放，请稍后重试");
        }
        stoppingSession = null;

        Session s = new Session(outWav);
        currentSession = s;
        currentAmplitude = 0f;
        speechDetected = false;
        lastSpeechMs = 0L;

        final Object readyLock = new Object();
        final AtomicBoolean readyDone = new AtomicBoolean(false);

        Thread t = new Thread(() -> {
            AudioRecord rec = null;
            int chosenRate = 16000;
            int chosenBuf = 4096;
            try {
                int[] rates = new int[]{16000, 48000, 44100};
                int[] sources = new int[]{
                        MediaRecorder.AudioSource.MIC,
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        MediaRecorder.AudioSource.DEFAULT
                };

                outer:
                for (int src : sources) {
                    for (int r : rates) {
                        int minBuf = AudioRecord.getMinBufferSize(r, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                        if (minBuf <= 0) continue;
                        int bufSize = Math.max(minBuf * 2, 4096);
                        try {
                            AudioRecord candidate = new AudioRecord(
                                    src, r, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                            if (candidate.getState() == AudioRecord.STATE_INITIALIZED) {
                                rec = candidate;
                                chosenRate = r;
                                chosenBuf = bufSize;
                                break outer;
                            } else {
                                candidate.release();
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }

                if (rec == null) {
                    s.error = "麦克风初始化失败";
                    return;
                }

                s.sampleRate = chosenRate;
                rec.startRecording();
                if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    throw new IllegalStateException("麦克风未进入录音状态");
                }
            } catch (Exception e) {
                s.error = e.getMessage();
                if (rec != null) {
                    try { rec.release(); } catch (Exception ignored) {}
                    rec = null;
                }
                return;
            } finally {
                synchronized (readyLock) {
                    readyDone.set(true);
                    readyLock.notifyAll();
                }
            }

            byte[] buf = new byte[chosenBuf];
            final long deadline = SystemClock.elapsedRealtime() + MAX_RECORD_MS;
            try {
                while (s.active.get() && SystemClock.elapsedRealtime() < deadline) {
                    int n = rec.read(buf, 0, buf.length, AudioRecord.READ_NON_BLOCKING);
                    if (n > 0) {
                        synchronized (s.pcm) {
                            s.pcm.write(buf, 0, n);
                        }
                        int maxAbs = 0;
                        for (int i = 0; i + 1 < n; i += 2) {
                            int sample = (buf[i] & 0xff) | (buf[i + 1] << 8);
                            if (sample > 32767) sample -= 65536;
                            int a = Math.abs(sample);
                            if (a > maxAbs) maxAbs = a;
                        }
                        currentAmplitude = Math.min(1f, maxAbs / 12000f);
                        if (currentAmplitude > 0.06f) {
                            speechDetected = true;
                            lastSpeechMs = SystemClock.elapsedRealtime();
                        }
                    } else if (n == 0) {
                        try { Thread.sleep(15); } catch (InterruptedException ignored) {}
                    } else {
                        break;
                    }
                }
            } catch (Exception ignored) {
            } finally {
                // Strictly stop & release on the SAME thread after read loop exits
                try { rec.stop(); } catch (Exception ignored) {}
                try { rec.release(); } catch (Exception ignored) {}
            }
        }, "WavSingleThread-" + SystemClock.elapsedRealtime());

        s.worker = t;
        t.start();

        synchronized (readyLock) {
            long deadline = SystemClock.elapsedRealtime() + 3000;
            while (!readyDone.get() && SystemClock.elapsedRealtime() < deadline) {
                try { readyLock.wait(200); } catch (InterruptedException ignored) {}
            }
        }
        if (!readyDone.get()) {
            s.active.set(false);
            throw new Exception("麦克风启动超时");
        }
        if (s.error != null) {
            throw new Exception(s.error);
        }
    }

    public float getAmplitude() {
        return currentAmplitude;
    }

    public boolean shouldAutoStopOnSilence(long silenceMs) {
        if (!speechDetected || lastSpeechMs <= 0L) return false;
        return (SystemClock.elapsedRealtime() - lastSpeechMs) >= silenceMs;
    }

    /**
     * Must be called from a background thread (never UI thread).
     */
    public File stopAndSaveOnBg() throws Exception {
        Session s = this.currentSession;
        this.currentSession = null;
        if (s == null) return null;

        s.active.set(false);
        stoppingSession = s;
        Thread w = s.worker;
        if (w != null) {
            try { w.join(2500); } catch (InterruptedException ignored) {}
        }

        byte[] pcmBytes;
        synchronized (s.pcm) {
            pcmBytes = s.pcm.toByteArray();
            s.pcm.reset();
        }
        if (s.outFile == null || pcmBytes.length < 1600) {
            return null;
        }
        File parent = s.outFile.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        writeWav(pcmBytes, s.sampleRate, 1, 16, s.outFile);
        return s.outFile;
    }

    public void stopQuietlyOnBg() {
        final Session s = this.currentSession;
        this.currentSession = null;
        if (s == null) return;
        stopPrevious(s);
    }

    private void stopPrevious(Session s) {
        if (s == null) return;
        s.active.set(false);
        stoppingSession = s;
        Thread w = s.worker;
        if (w != null) {
            try { w.join(2000); } catch (InterruptedException ignored) {}
        }
    }

    private void writeWav(byte[] pcm, int rate, int channels, int bits, File out) throws Exception {
        int byteRate = rate * channels * bits / 8;
        int blockAlign = channels * bits / 8;
        int dataSize = pcm.length;
        int chunkSize = 36 + dataSize;
        byte[] h = new byte[44];
        h[0] = 'R'; h[1] = 'I'; h[2] = 'F'; h[3] = 'F';
        putIntLE(h, 4, chunkSize);
        h[8] = 'W'; h[9] = 'A'; h[10] = 'V'; h[11] = 'E';
        h[12] = 'f'; h[13] = 'm'; h[14] = 't'; h[15] = ' ';
        putIntLE(h, 16, 16);
        putShortLE(h, 20, 1);
        putShortLE(h, 22, channels);
        putIntLE(h, 24, rate);
        putIntLE(h, 28, byteRate);
        putShortLE(h, 32, blockAlign);
        putShortLE(h, 34, bits);
        h[36] = 'd'; h[37] = 'a'; h[38] = 't'; h[39] = 'a';
        putIntLE(h, 40, dataSize);
        try (FileOutputStream fos = new FileOutputStream(out)) {
            fos.write(h);
            fos.write(pcm);
        }
    }

    private void putIntLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
        b[off + 2] = (byte) ((v >> 16) & 0xff);
        b[off + 3] = (byte) ((v >> 24) & 0xff);
    }

    private void putShortLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
    }
}
