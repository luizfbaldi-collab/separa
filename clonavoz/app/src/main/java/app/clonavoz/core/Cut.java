package app.clonavoz.core;

import java.util.Arrays;

/** Junta os trechos que ficaram depois dos cortes. */
public final class Cut {
    /** segs: [inicio, fim] em segundos do audio original, na ordem. */
    public static Audio render(Audio a, double[][] segs) {
        int total = 0, n = segs.length;
        int[] from = new int[n], to = new int[n];
        for (int i = 0; i < n; i++) {
            from[i] = (int) Math.max(0, Math.min(a.x.length, Math.round(segs[i][0] * a.rate)));
            to[i] = (int) Math.max(from[i], Math.min(a.x.length, Math.round(segs[i][1] * a.rate)));
            total += to[i] - from[i];
        }
        float[] y = new float[total];
        int at = 0, fade = a.rate / 200; // 5 ms em cada emenda, para nao estalar
        for (int i = 0; i < n; i++) {
            int len = to[i] - from[i], f = Math.min(fade, len / 2);
            System.arraycopy(a.x, from[i], y, at, len);
            for (int k = 0; k < f; k++) {
                float g = k / (float) f;
                if (from[i] > 0) y[at + k] *= g;
                if (to[i] < a.x.length) y[at + len - 1 - k] *= g;
            }
            at += len;
        }
        return new Audio(y, a.rate);
    }

    /** Picos de 0 a 100 para desenhar a forma de onda, relativos ao ponto mais alto. */
    public static int[] peaks(Audio a, int bins) {
        float[] p = new float[bins];
        float top = 1e-4f;
        for (int i = 0; i < a.x.length; i++) {
            int k = (int) ((long) i * bins / a.x.length);
            p[k] = Math.max(p[k], Math.abs(a.x[i]));
            top = Math.max(top, p[k]);
        }
        int[] r = new int[bins];
        for (int i = 0; i < bins; i++) r[i] = Math.round(100 * p[i] / top);
        return r;
    }
}
