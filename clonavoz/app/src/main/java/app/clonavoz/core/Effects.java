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

    private static final double TARGET = -16; // LUFS, nivel usual para fala
    private static final float CEIL = 0.891f;  // -1 dB

    /** Normaliza o audio final: volume percebido de -16 LUFS, sem passar de -1 dB. */
    public static Audio loud(Audio a) {
        float[] x = biquad(a.x, highpass(a.rate, 60, 0.7071)); // tira ronco e deslocamento
        // o limitador segura picos e baixa um pouco o volume medido, por isso corrige algumas vezes
        double gain = 0;
        float[] y = x;
        for (int k = 0; k < 8; k++) {
            double l = lufs(new Audio(y, a.rate));
            if (l < -65) return a;
            gain = Math.min(45, gain + TARGET - l);
            y = limit(x, (float) Math.pow(10, gain / 20), a.rate);
            if (Math.abs(TARGET - l) < 0.2) break;
        }
        return new Audio(y, a.rate);
    }

    /** Volume percebido (ITU-R BS.1770, com corte de silencio). */
    public static double lufs(Audio a) {
        float[] x = biquad(biquad(a.x, shelf(a.rate)), highpass(a.rate, 38.13547087602444, 0.5003270373238773));
        int n = Math.min(x.length, a.rate * 2 / 5), hop = Math.max(1, a.rate / 10), c = Math.max(1, (x.length - n) / hop + 1);
        double[] p = new double[c];
        for (int i = 0; i < c; i++) {
            double e = 0;
            for (int k = i * hop; k < i * hop + n; k++) e += x[k] * (double) x[k];
            p[i] = e / Math.max(1, n);
        }
        double g = mean(p, db(-70));
        return g == 0 ? -100 : -0.691 + 10 * Math.log10(mean(p, Math.max(db(-70), g * 0.1)));
    }

    private static double db(double l) { return Math.pow(10, (l + 0.691) / 10); }

    private static double mean(double[] p, double min) {
        double s = 0;
        int n = 0;
        for (double v : p) if (v > min) { s += v; n++; }
        return n == 0 ? 0 : s / n;
    }

    private static double[] shelf(int rate) {
        double g = 3.999843853973347, q = 0.7071752369554196, k = Math.tan(Math.PI * 1681.974450955533 / rate);
        double vh = Math.pow(10, g / 20), vb = Math.pow(vh, 0.4996667741545416), d = 1 + k / q + k * k;
        return new double[]{(vh + vb * k / q + k * k) / d, 2 * (k * k - vh) / d, (vh - vb * k / q + k * k) / d, 2 * (k * k - 1) / d, (1 - k / q + k * k) / d};
    }

    private static double[] highpass(int rate, double f, double q) {
        double k = Math.tan(Math.PI * f / rate), d = 1 + k / q + k * k;
        return new double[]{1, -2, 1, 2 * (k * k - 1) / d, (1 - k / q + k * k) / d};
    }

    private static float[] biquad(float[] x, double[] c) {
        float[] y = new float[x.length];
        double a = 0, b = 0;
        for (int i = 0; i < x.length; i++) {
            double v = c[0] * x[i] + a;
            a = c[1] * x[i] - c[3] * v + b;
            b = c[2] * x[i] - c[4] * v;
            y[i] = (float) v;
        }
        return y;
    }

    /** Limitador que olha 5 ms a frente: abaixa o ganho antes do pico e solta devagar. */
    private static float[] limit(float[] x, float gain, int rate) {
        int look = rate / 200, n = x.length;
        float[] need = new float[n + look], y = new float[n];
        Arrays.fill(need, 1f);
        for (int i = 0; i < n; i++) need[i] = Math.min(1f, CEIL / Math.max(1e-9f, Math.abs(x[i] * gain)));
        // minimo dos proximos 5 ms, com soltura de 80 ms
        float rel = (float) Math.exp(-1.0 / (0.08 * rate)), env = 1;
        int[] q = new int[n + look];
        int h = 0, t = 0;
        float[] g = new float[n];
        for (int i = 0; i < n + look; i++) {
            while (t > h && need[q[t - 1]] >= need[i]) t--;
            q[t++] = i;
            int at = i - look;
            if (at < 0) continue;
            while (q[h] < at) h++;
            float m = need[q[h]];
            env = m < env ? m : m + (env - m) * rel;
            if (at < n) g[at] = env;
        }
        // media dos ultimos 5 ms: a descida vira rampa e nunca fica acima do necessario
        double sum = look;
        for (int i = 0; i < n; i++) {
            sum += g[i] - (i >= look ? g[i - look] : 1f);
            y[i] = Math.max(-CEIL, Math.min(CEIL, x[i] * gain * (float) (sum / look)));
        }
        return y;
    }

    /** sampled = a voz ja veio de uma amostra com essa emocao, entao quase nao mexe. */
    static Audio mood(Audio a, Mood m, double strength, double speed, boolean sampled) {
        // todas as frases partem do mesmo volume; a emocao muda a partir dai
        double l = lufs(a);
        if (l > -60) {
            float g = (float) Math.pow(10, (-22 - l) / 20), y[] = new float[a.x.length];
            for (int i = 0; i < y.length; i++) y[i] = a.x[i] * g;
            a = new Audio(y, a.rate);
        }
        double k = sampled ? 0.25 * strength : strength;
        a = pitch(a, 1 + (m.pitch - 1) * k);
        a = speed(a, Math.max(0.5, Math.min(2, speed * (1 + (m.speed - 1) * k))));
        return gain(a, (float) (1 + (m.gain - 1) * k));
    }
}
