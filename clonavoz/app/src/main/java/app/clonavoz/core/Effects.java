package app.clonavoz.core;

import java.util.Arrays;

/** Velocidade sem mudar o tom, e tom sem mudar a velocidade. */
public final class Effects {
    /** WSOLA. speed 2 = metade da duracao. */
    public static Audio speed(Audio a, double speed) {
        int half = a.rate / 50, win = half * 2, seek = a.rate / 80;
        if (Math.abs(speed - 1) < 0.005 || a.x.length < win * 3) return a;
        float[] x = a.x, y = new float[(int) (x.length / speed) + win];
        float[] w = new float[half];
        for (int i = 0; i < half; i++) w[i] = (float) (0.5 - 0.5 * Math.cos(Math.PI * (i + 0.5) / half));
        System.arraycopy(x, 0, y, 0, half);
        int prev = 0, out = half;
        // cada bloco novo entra em fusao com a continuacao natural do anterior
        for (int k = 1; ; k++) {
            int want = (int) Math.round(k * half * speed), cont = prev + half;
            if (want + seek + win >= x.length || cont + half >= x.length) break;
            int best = want, lo = Math.max(0, want - seek);
            double top = Double.NEGATIVE_INFINITY;
            for (int c = lo; c <= want + seek; c += 2) {
                double v = corr(x, cont, c, half);
                if (v > top) { top = v; best = c; }
            }
            int b0 = best;
            for (int c : new int[]{b0 - 1, b0 + 1}) if (c >= 0) {
                double v = corr(x, cont, c, half);
                if (v > top) { top = v; best = c; }
            }
            for (int i = 0; i < half; i++) y[out + i] = x[cont + i] * (1 - w[i]) + x[best + i] * w[i];
            out += half;
            prev = best;
        }
        int rest = Math.min(Math.min(x.length - prev - half, y.length - out), (int) Math.max(0, Math.round(x.length / speed) - out));
        if (rest > 0) { System.arraycopy(x, prev + half, y, out, rest); out += rest; }
        return new Audio(Arrays.copyOf(y, out), a.rate);
    }

    private static double corr(float[] x, int a, int b, int n) {
        double s = 0, e = 1e-6;
        for (int i = 0; i < n; i += 2) { s += x[a + i] * x[b + i]; e += x[b + i] * x[b + i]; }
        return s / Math.sqrt(e);
    }

    /** factor 1.05 = 5% mais agudo, mesma duracao. */
    public static Audio pitch(Audio a, double factor) {
        if (Math.abs(factor - 1) < 0.005) return a;
        Audio s = speed(a, 1 / factor);
        return new Audio(new Audio(s.x, (int) Math.round(a.rate * factor)).to(a.rate).x, a.rate);
    }

    static Audio gain(Audio a, float g) {
        float[] y = new float[a.x.length];
        for (int i = 0; i < y.length; i++) {
            float v = a.x[i] * g, m = Math.abs(v);
            y[i] = m <= 0.8f ? v : Math.copySign(0.8f + 0.18f * (float) Math.tanh((m - 0.8f) / 0.18f), v);
        }
        int f = Math.min(a.rate / 200, y.length / 2);
        for (int i = 0; i < f; i++) { y[i] *= i / (float) f; y[y.length - 1 - i] *= i / (float) f; }
        return new Audio(y, a.rate);
    }

    /** Volume final confortavel, igual para qualquer voz; mantem a diferenca entre as frases. */
    public static Audio loud(Audio a) {
        double e = 0;
        int n = 0;
        for (float v : a.x) if (Math.abs(v) > 0.003) { e += v * v; n++; }
        if (n < a.rate / 10) return a;
        return gain(a, (float) Math.max(0.5, Math.min(12, 0.13 / Math.sqrt(e / n))));
    }

    /** sampled = a voz ja veio de uma amostra com essa emocao, entao quase nao mexe. */
    static Audio mood(Audio a, Mood m, double strength, double speed, boolean sampled) {
        double k = sampled ? 0.25 * strength : strength;
        a = pitch(a, 1 + (m.pitch - 1) * k);
        a = speed(a, Math.max(0.5, Math.min(2, speed * (1 + (m.speed - 1) * k))));
        return gain(a, (float) (1 + (m.gain - 1) * k));
    }
}
