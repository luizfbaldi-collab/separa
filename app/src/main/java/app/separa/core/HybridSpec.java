package app.separa.core;

import java.nio.FloatBuffer;

/**
 * STFT/iSTFT identicas as do Hybrid Demucs (_spec/_ispec): n_fft 4096, hop 1024,
 * janela de Hann periodica, normalizada, sem o bin de Nyquist.
 * Layout: [L real, L imag, R real, R imag][bin][quadro].
 */
public final class HybridSpec {
    public static final int NFFT = 4096, HOP = 1024, BINS = 2048;
    private static final int PAD = 1536;
    private static final float NORM = 64f; // sqrt(4096)
    public final int length, frames;
    private final float[] win = new float[NFFT], re = new float[NFFT], im = new float[NFFT];
    private final Fft fft = new Fft(NFFT);

    public HybridSpec(int length) {
        this.length = length;
        this.frames = (length + HOP - 1) / HOP;
        for (int i = 0; i < NFFT; i++) win[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / NFFT));
    }

    private int reflect(int i) {
        if (i < 0) i = -i;
        if (i >= length) i = 2 * (length - 1) - i;
        return i;
    }

    public void forward(float[][] x, FloatBuffer out) {
        int plane = BINS * frames;
        for (int f = 0; f < frames; f++) {
            int start = f * HOP - PAD;
            for (int i = 0; i < NFFT; i++) {
                int s = reflect(start + i);
                re[i] = x[0][s] * win[i];
                im[i] = x[1][s] * win[i];
            }
            fft.run(re, im, false);
            for (int k = 0; k < BINS; k++) {
                int m = (NFFT - k) & (NFFT - 1);
                int p = k * frames + f;
                float s = 0.5f / NORM;
                out.put(p, (re[k] + re[m]) * s);
                out.put(plane + p, (im[k] - im[m]) * s);
                out.put(2 * plane + p, (im[k] + im[m]) * s);
                out.put(3 * plane + p, (re[m] - re[k]) * s);
            }
        }
    }

    /** Soma a iSTFT em dst. base = posicao do primeiro valor deste stem. */
    public void inverseAdd(FloatBuffer z, int base, float[][] dst) {
        int plane = BINS * frames;
        float scale = NORM / NFFT / 1.5f; // 1.5 = soma de hann^2 com hop de 1/4
        for (int f = 0; f < frames; f++) {
            for (int k = 0; k < BINS; k++) {
                int p = base + k * frames + f;
                float lr = z.get(p), li = z.get(plane + p), rr = z.get(2 * plane + p), ri = z.get(3 * plane + p);
                if (k == 0) { re[0] = lr; im[0] = rr; continue; }
                re[k] = lr - ri; im[k] = li + rr;
                re[NFFT - k] = lr + ri; im[NFFT - k] = rr - li;
            }
            re[BINS] = 0; im[BINS] = 0;
            fft.run(re, im, true);
            int start = f * HOP - PAD;
            int a = Math.max(0, -start), b = Math.min(NFFT, length - start);
            for (int i = a; i < b; i++) {
                float g = win[i] * scale;
                dst[0][start + i] += re[i] * g;
                dst[1][start + i] += im[i] * g;
            }
        }
    }
}
