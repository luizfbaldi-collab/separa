package app.separa.core;

import java.io.*;

/** Soma as faixas com volume, mudo e solo. Ganhos mudam em rampa para nao estalar. */
public final class Mixer implements Closeable {
    private final WavReader[] src;
    private final float[] gain, cur;
    private final boolean[] mute, solo;
    private final float[] level;
    public final long frames;
    private float[][] tmp = new float[2][0];

    public Mixer(File[] files) throws IOException {
        int n = files.length;
        src = new WavReader[n];
        gain = new float[n]; cur = new float[n]; level = new float[n];
        mute = new boolean[n]; solo = new boolean[n];
        long max = 0;
        try {
            for (int i = 0; i < n; i++) {
                src[i] = new WavReader(files[i]);
                max = Math.max(max, src[i].frames);
                gain[i] = cur[i] = 1f;
            }
        } catch (IOException e) { close(); throw e; }
        frames = max;
    }

    public int size() { return src.length; }
    public synchronized void gain(int i, float g) { gain[i] = Math.max(0, Math.min(2, g)); }
    public synchronized void mute(int i, boolean v) { mute[i] = v; }
    public synchronized void solo(int i, boolean v) { solo[i] = v; }
    public synchronized float[] levels() { return level.clone(); }
    public synchronized void clearLevels() { java.util.Arrays.fill(level, 0); }

    private float target(int i) {
        boolean any = false;
        for (boolean s : solo) any |= s;
        return mute[i] || (any && !solo[i]) ? 0f : gain[i];
    }

    /** Coloca os ganhos direto no alvo (antes de exportar ou iniciar). */
    public synchronized void snap() { for (int i = 0; i < src.length; i++) cur[i] = target(i); }

    public synchronized Mixer copyFor(File[] files) throws IOException {
        Mixer m = new Mixer(files);
        for (int i = 0; i < src.length; i++) { m.gain[i] = gain[i]; m.mute[i] = mute[i]; m.solo[i] = solo[i]; }
        m.snap();
        return m;
    }

    public synchronized void render(long pos, float[][] out, int n) throws IOException {
        if (tmp[0].length < n) tmp = new float[2][n];
        java.util.Arrays.fill(out[0], 0, n, 0f);
        java.util.Arrays.fill(out[1], 0, n, 0f);
        for (int i = 0; i < src.length; i++) {
            float to = target(i), from = cur[i], pk = 0;
            cur[i] = to;
            if (to == 0 && from == 0) { level[i] = 0; continue; }
            src[i].read(pos, tmp, n);
            float d = (to - from) / n;
            for (int k = 0; k < n; k++) {
                float g = from + d * (k + 1), a = tmp[0][k] * g, b = tmp[1][k] * g;
                out[0][k] += a; out[1][k] += b;
                pk = Math.max(pk, Math.max(Math.abs(a), Math.abs(b)));
            }
            level[i] = pk;
        }
        for (int ch = 0; ch < 2; ch++) for (int k = 0; k < n; k++) out[ch][k] = limit(out[ch][k]);
    }

    /** Transparente ate 0,9; acima disso arredonda em vez de estourar. */
    static float limit(float x) {
        float a = Math.abs(x);
        if (a <= 0.9f) return x;
        return Math.copySign(0.9f + 0.1f * (float) Math.tanh((a - 0.9f) / 0.1f), x);
    }

    @Override public void close() throws IOException { for (WavReader r : src) if (r != null) r.close(); }
}
