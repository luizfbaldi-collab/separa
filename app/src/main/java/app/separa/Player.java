package app.separa;

import android.media.*;
import app.separa.core.*;
import java.io.*;

/** Toca todas as faixas em sincronia perfeita: uma unica saida, misturada aqui. */
final class Player implements Closeable {
    private static final int BLOCK = 1024;
    final Mixer mixer;
    private Thread thread;
    private volatile boolean run;
    private volatile AudioTrack track;
    private volatile long next, written;
    private volatile float speed = 1, pitch = 1;
    private volatile long loopA = -1, loopB = -1;

    Player(Mixer m) { mixer = m; }

    synchronized boolean playing() { return run && thread != null && thread.isAlive(); }

    synchronized void play() {
        if (playing()) return;
        halt();
        if (next >= mixer.frames) next = 0;
        mixer.snap();
        int min = AudioTrack.getMinBufferSize(WavWriter.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(WavWriter.RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(Math.max(min * 2, 8192 * 4)).build();
        params(t);
        written = 0;
        track = t;
        run = true;
        t.play();
        thread = new Thread(() -> loop(t), "player");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    private void loop(AudioTrack t) {
        float[][] b = new float[2][BLOCK];
        short[] s = new short[BLOCK * 2];
        try {
            while (run) {
                long p = next, a = loopA, z = loopB;
                if (z > a && a >= 0 && p >= z) p = a;
                int n = (int) Math.min(BLOCK, mixer.frames - p);
                if (z > a && a >= 0 && p < z) n = (int) Math.min(n, z - p);
                if (n <= 0) break;
                mixer.render(p, b, n);
                for (int i = 0; i < n; i++) {
                    s[2 * i] = (short) (b[0][i] * 32767);
                    s[2 * i + 1] = (short) (b[1][i] * 32767);
                }
                int k = t.write(s, 0, n * 2);
                if (k < 0) break;
                written += k / 2;
                next = p + k / 2;
            }
            if (run) { // fim da musica: espera o que ja esta na fila
                long end = System.currentTimeMillis() + 1500;
                while (run && head(t) < written && System.currentTimeMillis() < end) Thread.sleep(20);
                if (run) next = 0;
            }
        } catch (IOException | InterruptedException | IllegalStateException ignored) {
        } finally { run = false; mixer.clearLevels(); }
    }

    private static long head(AudioTrack t) { return t.getPlaybackHeadPosition() & 0xFFFFFFFFL; }

    /** Posicao que esta saindo no alto-falante agora. */
    synchronized long position() {
        AudioTrack t = track;
        long p = next;
        if (t == null || !playing()) return p;
        long queued = Math.max(0, written - head(t));
        long q = p - queued, a = loopA, z = loopB;
        if (a >= 0 && z > a && q < a && p >= a && p <= z) q += z - a;
        return Math.max(0, q);
    }

    private void halt() {
        run = false;
        AudioTrack t = track;
        if (t != null) try { t.pause(); t.flush(); } catch (IllegalStateException ignored) { }
        if (thread != null) {
            try { thread.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            thread = null;
        }
        if (t != null) t.release();
        track = null;
    }

    synchronized void pause() {
        if (!playing()) return;
        long p = position();
        halt();
        next = p;
    }

    synchronized void seek(long f) {
        boolean was = playing();
        halt();
        next = Math.max(0, Math.min(mixer.frames - 1, f));
        if (was) play();
    }

    synchronized void tempo(float v) { speed = Math.max(0.5f, Math.min(1.5f, v)); if (track != null) params(track); }
    synchronized void pitch(int semis) { pitch = (float) Math.pow(2, Math.max(-6, Math.min(6, semis)) / 12.0); if (track != null) params(track); }

    private void params(AudioTrack t) {
        try { t.setPlaybackParams(new PlaybackParams().setSpeed(speed).setPitch(pitch).setAudioFallbackMode(PlaybackParams.AUDIO_FALLBACK_MODE_DEFAULT)); }
        catch (IllegalArgumentException | IllegalStateException ignored) { }
    }

    synchronized void loop(long a, long b) { loopA = a; loopB = b; }

    @Override public synchronized void close() throws IOException { halt(); mixer.close(); }
}
