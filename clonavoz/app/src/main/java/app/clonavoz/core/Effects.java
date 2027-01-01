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

    public static final double TARGET = -14; // LUFS, o nivel dos apps de musica
    private static final float CEIL = 0.891f;  // -1 dB

    public static Audio loud(Audio a) { return new Audio(loud(new float[][]{a.x}, a.rate)[0], a.rate); }

    /** Saida da conversao: so acerta o volume por igual, sem limitador, para nao mexer no som. */
    public static Audio clean(Audio a) {
        float pk = 0;
        for (float v : a.x) pk = Math.max(pk, Math.abs(v));
        double l = lufs(a);
        if (l < -65 || pk < 1e-5f) return a;
        float g = (float) Math.min(Math.pow(10, (-18 - l) / 20), CEIL / pk);
        float[] y = new float[a.x.length];
        for (int i = 0; i < y.length; i++) y[i] = a.x[i] * g;
        return new Audio(y, a.rate);
    }

    /** Volume escolhido pelo usuario, em dB; o limitador so age se fosse estourar. */
    public static float[][] volume(float[][] x, int rate, double decibels) {
        if (Math.abs(decibels) < 0.01) return x;
        float[][] y = new float[x.length][x[0].length];
        limit(x, y, (float) Math.pow(10, Math.max(-24, Math.min(18, decibels)) / 20), rate);
        return y;
    }

    /** Normaliza o audio final: volume percebido de -14 LUFS, sem passar de -1 dB. Altera x. */
    public static float[][] loud(float[][] x, int rate) { return loud(x, rate, TARGET); }

    public static float[][] loud(float[][] x, int rate, double target) {
        target = Math.max(-40, Math.min(-4, target));
        if (lufs(x, rate, 1) < -65) return x;
        for (int c = 0; c < x.length; c++) x[c] = highpassed(x[c], rate);
        if (target > TARGET) press(x, rate, target - TARGET);
        double gain = target - lufs(x, rate, 1);
        float[][] y = new float[x.length][x[0].length];
        // o limitador segura picos e baixa um pouco o volume medido, por isso corrige algumas vezes
        for (int k = 0; k < 8; k++) {
            gain = Math.min(45, gain);
            limit(x, y, (float) Math.pow(10, gain / 20), rate);
            double miss = target - lufs(y, rate, 1);
            if (Math.abs(miss) < 0.2) break;
            gain += miss;
        }
        return y;
    }

    /** Aproxima as partes fortes das fracas, para o volume poder subir sem estourar. */
    private static void press(float[][] x, int rate, double amount) {
        double th = Math.pow(10, (lufs(x, rate, 1) - 4) / 20), power = Math.min(0.85, 0.3 + amount * 0.07);
        double up = 1 - Math.exp(-1.0 / (0.003 * rate)), down = 1 - Math.exp(-1.0 / (0.12 * rate)), env = 0;
        for (int i = 0; i < x[0].length; i++) {
            double p = 0;
            for (float[] c : x) p = Math.max(p, Math.abs(c[i]));
            env += (p - env) * (p > env ? up : down);
            if (env <= th) continue;
            float g = (float) Math.pow(th / env, power);
            for (float[] c : x) c[i] *= g;
        }
    }

    private static float[] highpassed(float[] x, int rate) {
        float[] y = new float[x.length];
        Biquad f = new Biquad(highpass(rate, 60, 0.7071));
        for (int i = 0; i < x.length; i++) y[i] = (float) f.run(x[i]);
        return y;
    }

    public static double lufs(Audio a) { return lufs(new float[][]{a.x}, a.rate, 1); }

    /** Volume percebido (ITU-R BS.1770, com corte de silencio), pela media dos canais. */
    private static double lufs(float[][] x, int rate, double gain) {
        int hop = Math.max(1, rate / 10), n = x[0].length, c = Math.max(1, (n + hop - 1) / hop);
        double[] e = new double[c];
        for (float[] ch : x) {
            Biquad f = new Biquad(shelf(rate)), g = new Biquad(highpass(rate, 38.13547087602444, 0.5003270373238773));
            for (int i = 0; i < n; i++) { double v = g.run(f.run(ch[i])); e[i / hop] += v * v; }
        }
        double[] p = new double[Math.max(1, n / hop - 3)]; // blocos de 400 ms a cada 100 ms
        for (int i = 0; i < p.length; i++) {
            double v = 0;
            for (int k = i; k < Math.min(c, i + 4); k++) v += e[k];
            p[i] = v / Math.min(n, 4 * hop) / x.length;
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

    private static final class Biquad {
        private final double[] c;
        private double a, b;
        Biquad(double[] c) { this.c = c; }
        double run(double x) {
            double y = c[0] * x + a;
            a = c[1] * x - c[3] * y + b;
            b = c[2] * x - c[4] * y;
            return y;
        }
    }

    /** Limitador que olha 5 ms a frente: abaixa o ganho antes do pico e solta devagar. */
    private static void limit(float[][] x, float[][] y, float gain, int rate) {
        int look = rate / 200, n = x[0].length, h = 0, t = 0;
        float rel = (float) Math.exp(-1.0 / (0.08 * rate)), env = 1;
        int[] q = new int[look + 2];
        float[] need = new float[look + 2], hist = new float[look];
        Arrays.fill(hist, 1f);
        double sum = look;
        for (int i = 0; i < n + look; i++) {
            float pk = 0;
            if (i < n) for (float[] c : x) pk = Math.max(pk, Math.abs(c[i] * gain));
            float v = pk > CEIL ? CEIL / pk : 1f;
            while (t > h && need[(t - 1) % q.length] >= v) t--;
            q[t % q.length] = i;
            need[t++ % q.length] = v;
            int at = i - look;
            if (at < 0) continue;
            while (q[h % q.length] < at) h++;
            float m = need[h % q.length];
            env = m < env ? m : m + (env - m) * rel;
            // media de 5 ms: a descida vira rampa e nunca fica acima do necessario
            sum += env - hist[at % look];
            hist[at % look] = env;
            float g = gain * (float) (sum / look);
            for (int c = 0; c < x.length; c++) y[c][at] = Math.max(-CEIL, Math.min(CEIL, x[c][at] * g));
        }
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
