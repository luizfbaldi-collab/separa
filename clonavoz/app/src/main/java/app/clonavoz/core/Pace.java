package app.clonavoz.core;

/** Ritmo da fala: silabas por segundo de som, contadas pelos picos de energia das vogais. */
public final class Pace {
    /** 0 quando nao ha fala suficiente para medir. */
    public static double of(Audio a) {
        Audio z = a.to(8000);
        int hop = 80, n = z.x.length / hop;
        if (n < 100) return 0;
        double[] e = new double[n], s = new double[n];
        double lo = 0, hi = 0; // faixa das vogais, de uns 300 a 2500 Hz
        double kl = 1 - Math.exp(-2 * Math.PI * 300 / 8000), kh = 1 - Math.exp(-2 * Math.PI * 2500 / 8000);
        for (int i = 0; i < n; i++) for (int k = i * hop; k < (i + 1) * hop; k++) {
            lo += kl * (z.x[k] - lo);
            hi += kh * (z.x[k] - lo - hi);
            e[i] += hi * hi;
        }
        double top = 1e-9;
        for (int i = 0; i < n; i++) { // media com peso em 70 ms
            double w = 0;
            for (int d = -3; d <= 3; d++) if (i + d >= 0 && i + d < n) { double g = 4 - Math.abs(d); s[i] += e[i + d] * g; w += g; }
            s[i] /= w;
            top = Math.max(top, s[i]);
        }
        int voiced = 0, peaks = 0;
        double low = 0, high = -99;
        boolean up = true;
        for (int i = 0; i < n; i++) {
            double v = 10 * Math.log10(s[i] / top + 1e-9);
            if (v > -28) voiced++;
            // um pico so conta se subir e depois descer pelo menos 2 dB
            if (up) {
                high = Math.max(high, v);
                if (v < high - 2) { if (high > -25) peaks++; up = false; low = v; }
            } else {
                low = Math.min(low, v);
                if (v > low + 2) { up = true; high = v; }
            }
        }
        return voiced < 100 ? 0 : peaks / (voiced / 100.0);
    }

    /** Quanto acelerar (acima de 1) ou frear a fala para ficar no ritmo da amostra. */
    public static double match(double sample, Audio speech) {
        double now = of(speech);
        return sample <= 0 || now <= 0 ? 1 : Math.max(0.7, Math.min(1.12, sample / now));
    }
}
