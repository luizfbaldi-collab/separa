package app.separa.core;

import java.io.IOException;

/** Converte qualquer taxa para 44,1 kHz (sinc com janela de Blackman). Estereo, em fluxo. */
public final class Resampler {
    private static final int PHASES = 512;
    private final WavWriter out;
    private final double ratio; // quadros de entrada por quadro de saida
    private final int half;
    private final float[][] table;
    private float[][] hist = new float[2][1 << 15];
    private int len;
    private long base;      // indice absoluto de hist[0]
    private long produced;
    private long received;
    private final float[] ol = new float[4096], or = new float[4096];
    private int on;

    public Resampler(int inRate, WavWriter out) {
        this.out = out;
        ratio = inRate / (double) WavWriter.RATE;
        double cut = Math.min(1.0, 1 / ratio) * (ratio == 1 ? 1 : 0.96);
        half = (int) Math.ceil(24 / cut);
        table = ratio == 1 ? null : new float[PHASES + 1][2 * half];
        if (table != null) for (int p = 0; p <= PHASES; p++) {
            double sum = 0;
            for (int i = 0; i < 2 * half; i++) {
                double x = i - half + 1 - p / (double) PHASES;
                double s = x == 0 ? cut : Math.sin(Math.PI * cut * x) / (Math.PI * x);
                double u = x / half;
                double w = Math.abs(u) >= 1 ? 0 : 0.42 + 0.5 * Math.cos(Math.PI * u) + 0.08 * Math.cos(2 * Math.PI * u);
                table[p][i] = (float) (s * w);
                sum += s * w;
            }
            for (int i = 0; i < 2 * half; i++) table[p][i] /= (float) sum;
        }
        base = -half;
        len = half; // silencio antes do inicio
    }

    public void push(float[] l, float[] r, int n) throws IOException {
        if (table == null) { out.write(l, r, n); return; }
        received += n;
        append(l, r, n);
        drain(Long.MAX_VALUE);
    }

    public void finish() throws IOException {
        if (table == null) return;
        float[] z = new float[half + 2];
        append(z, z, z.length);
        drain((long) Math.ceil(received / ratio));
        flush();
    }

    private void append(float[] l, float[] r, int n) {
        if (len + n > hist[0].length) {
            int cap = Math.max(hist[0].length * 2, len + n);
            hist = new float[][]{java.util.Arrays.copyOf(hist[0], cap), java.util.Arrays.copyOf(hist[1], cap)};
        }
        System.arraycopy(l, 0, hist[0], len, n);
        System.arraycopy(r, 0, hist[1], len, n);
        len += n;
    }

    private void drain(long limit) throws IOException {
        while (produced < limit) {
            double t = produced * ratio;
            long c = (long) Math.floor(t);
            int first = (int) (c - half + 1 - base);
            if (first + 2 * half > len) break;
            double ph = (t - c) * PHASES;
            int p = (int) ph;
            float fr = (float) (ph - p), a = 0, b = 0;
            float[] t0 = table[p], t1 = table[p + 1], hl = hist[0], hr = hist[1];
            for (int i = 0; i < 2 * half; i++) {
                float g = t0[i] + (t1[i] - t0[i]) * fr;
                a += hl[first + i] * g;
                b += hr[first + i] * g;
            }
            ol[on] = a; or[on] = b;
            if (++on == ol.length) flush();
            produced++;
        }
        int keep = (int) Math.min(len, Math.max(0, (long) Math.floor(produced * ratio) - half + 1 - base));
        if (keep > 0) {
            for (int ch = 0; ch < 2; ch++) System.arraycopy(hist[ch], keep, hist[ch], 0, len - keep);
            len -= keep;
            base += keep;
        }
    }

    private void flush() throws IOException { out.write(ol, or, on); on = 0; }
}
