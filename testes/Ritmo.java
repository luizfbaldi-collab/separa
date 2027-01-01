import app.clonavoz.core.*;
import java.io.File;
import java.util.*;

/** Compara formas de medir o ritmo da fala: a medida deve acompanhar quando o audio e esticado. */
public class Ritmo {
    static double[] env(Audio a, double lowHz, int avg) {
        Audio z = a.to(8000);
        int hop = 80, n = z.x.length / hop;
        double[] e = new double[n], s = new double[n];
        double lo = 0, hi = 0, kl = 1 - Math.exp(-2 * Math.PI * lowHz / 8000), kh = 1 - Math.exp(-2 * Math.PI * 2500 / 8000);
        for (int i = 0; i < n; i++) for (int k = i * hop; k < (i + 1) * hop; k++) { lo += kl * (z.x[k] - lo); hi += kh * (z.x[k] - lo - hi); e[i] += hi * hi; }
        for (int i = 0; i < n; i++) { double w = 0; for (int d = -avg; d <= avg; d++) if (i + d >= 0 && i + d < n) { double g = avg + 1 - Math.abs(d); s[i] += e[i + d] * g; w += g; } s[i] /= w; }
        return s;
    }
    static double top(double[] s) { double[] c = s.clone(); Arrays.sort(c); return c[(int) (c.length * .95)] + 1e-9; }
    static double peaks(double[] s, double dip) {
        double t = top(s), hi = -99, lo = 0; int v = 0, p = 0; boolean up = true;
        for (double q : s) { double d = 10 * Math.log10(q / t + 1e-9); if (d > -25) v++;
            if (up) { hi = Math.max(hi, d); if (d < hi - dip) { if (hi > -20) p++; up = false; lo = d; } } else { lo = Math.min(lo, d); if (d > lo + dip) { up = true; hi = d; } } }
        return p / (v / 100.0);
    }
    /** modulacao: frequencia media das variacoes da energia, so onde ha fala */
    static double mod(double[] s, double pow, double f0, double f1, boolean log) {
        double t = top(s); int N = 256; double num = 0, den = 0;
        for (int i = 0; i + N <= s.length; i += 64) {
            double[] x = new double[N]; int v = 0; double m = 0;
            for (int k = 0; k < N; k++) { double d = 10 * Math.log10(s[i + k] / t + 1e-9); if (d > -25) v++; x[k] = log ? Math.max(d, -30) : Math.pow(s[i + k] / t, pow); m += x[k] / N; }
            if (v < N * .6) continue;
            for (double f = f0; f <= f1; f += .25) { double re = 0, im = 0; for (int k = 0; k < N; k++) { double w = (.5 - .5 * Math.cos(2 * Math.PI * k / N)) * (x[k] - m), a = 2 * Math.PI * f * k / 100; re += w * Math.cos(a); im += w * Math.sin(a); } double p = re * re + im * im; num += p * f; den += p; }
        }
        return den == 0 ? 0 : num / den;
    }
    /** variacao total da energia em dB por segundo de fala */
    static double flux(double[] s) {
        double t = top(s), q = 0, last = 0; int v = 0;
        for (int i = 0; i < s.length; i++) { double d = Math.max(-25, 10 * Math.log10(s[i] / t + 1e-9)); if (i > 0) q += Math.abs(d - last); last = d; if (d > -25) v++; }
        return q / v;
    }
    static double[] all(Audio a) {
        double[] e3 = env(a, 300, 3), e2 = env(a, 300, 2), e5 = env(a, 300, 5);
        return new double[]{peaks(e3, 2), peaks(e5, 2), peaks(e5, 4), peaks(e3, 6), mod(e2, .5, 1, 16, false), mod(e2, .25, 1, 16, false), mod(e2, 1, 1, 25, true), flux(e3), flux(e5)};
    }
    public static void main(String[] q) throws Exception {
        String[] nm = {"pico3-2", "pico5-2", "pico5-4", "pico3-6", "mod.5", "mod.25", "modlog", "flux3", "flux5"};
        String[] t = {"Ontem à noite eu saí com meus amigos, fomos a um restaurante novo e conversamos até tarde.", "O aplicativo transforma qualquer texto em áudio, e você pode salvar o resultado no celular.",
            "Precisamos conversar sobre o projeto antes da reunião de amanhã, porque o prazo termina na sexta.", "Meu avô nasceu no interior e trabalhou na roça por muitos anos, sempre contando histórias da infância."};
        List<Audio> l = new ArrayList<>(); List<String> n = new ArrayList<>();
        for (String r : new String[]{"a", "b"}) {
            Audio ref = Audio.read(new File("ref_" + r + ".wav")); l.add(ref); n.add("ref_" + r);
            try (Pocket k = new Pocket(new File("p"), Collections.singletonMap(Mood.NORMAL, ref))) { for (int i = 0; i < t.length; i++) { l.add(k.speak(t[i], 1, 1, i, f -> { })); n.add("tts_" + r + i); } }
        }
        double[][] soma = new double[2][2];
        for (int i = 0; i < l.size(); i++) { int g = n.get(i).contains("_a") ? 0 : 1; if (n.get(i).startsWith("ref")) soma[g][0] = Pace.of(l.get(i)); else soma[g][1] += Pace.of(l.get(i)) / 4; System.out.printf("DUR %s %.1f s, ritmo %.2f%n", n.get(i), l.get(i).seconds(), Pace.of(l.get(i))); }
        for (int g = 0; g < 2; g++) System.out.printf("FINAL voz %s: amostra %.2f, criado %.2f%n", g == 0 ? "A" : "B", soma[g][0], soma[g][1]);
        double[] F = {.7, .85, 1.15, 1.3}; double[][] err = new double[nm.length][F.length];
        for (int i = 0; i < l.size(); i++) {
            double[] b = all(l.get(i)); StringBuilder o = new StringBuilder();
            for (int j = 0; j < F.length; j++) { double[] c = all(Effects.speed(l.get(i), F[j])); for (int m = 0; m < nm.length; m++) err[m][j] += c[m] / b[m] / l.size(); }
            for (int m = 0; m < nm.length; m++) o.append(String.format(" %s %.2f", nm[m], b[m]));
            System.out.println("VALOR " + n.get(i) + o);
        }
        for (int m = 0; m < nm.length; m++) System.out.printf("LINEAR %s: 0.70->%.2f 0.85->%.2f 1.15->%.2f 1.30->%.2f%n", nm[m], err[m][0], err[m][1], err[m][2], err[m][3]);
    }
}
