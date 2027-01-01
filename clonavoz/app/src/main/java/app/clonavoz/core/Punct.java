package app.clonavoz.core;

import java.util.*;
import java.util.regex.*;

/** Faz a fala obedecer a pontuacao: pausas, subida da pergunta e energia da exclamacao. */
public final class Punct {
    private static final Pattern WH = Pattern.compile("^(?:(?:e|mas|então|ah|oi|olá|a|o|de|em|com|para|pra|por)[ ,]+)*(?:quem|qual|quais|quando|onde|aonde|como|quantos?|quantas?|que|quê|cadê)\\b|\\b(?:quê|quem|onde|quando|quanto)\\?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    public static int asked, found; // para os testes

    /** Silencio total depois do trecho, em segundos. */
    static double after(String s, boolean lineEnd) {
        double p = s.endsWith("...") ? 0.7 : s.endsWith("?") ? 0.5 : s.endsWith("!") ? 0.42 : 0.45;
        return lineEnd ? Math.max(0.75, p) : p;
    }

    private static double inside(String s, int at) {
        char c = s.charAt(at);
        if (s.startsWith("...", at)) return 0.55;
        return c == ',' ? 0.26 : c == ';' || c == ':' ? 0.36 : 0.45;
    }

    static Audio apply(Audio a, String s) {
        a = pauses(a, s);
        if (s.endsWith("?")) a = rise(a, WH.matcher(s).find() ? 0.05 : 0.16);
        else if (s.endsWith("!")) a = Effects.pitch(Effects.gain(a, 1.15f), 1.04);
        return a;
    }

    /** Estica as pausas que a fala ja tem perto de cada sinal dentro do trecho. */
    static Audio pauses(Audio a, String s) {
        int total = letters(s), hop = a.rate / 100, n = a.x.length / hop;
        double[] e = new double[n];
        double top = 0;
        for (int i = 0; i < n; i++) {
            for (int k = i * hop; k < (i + 1) * hop; k++) e[i] += a.x[k] * a.x[k];
            e[i] = Math.sqrt(e[i] / hop);
            top = Math.max(top, e[i]);
        }
        int first = 0, last = n - 1;
        while (first < n && e[first] < top * 0.08) first++;
        while (last > first && e[last] < top * 0.08) last--;
        List<int[]> cuts = new ArrayList<>(); // {amostra, silencio a somar}
        int from = first + 8;
        Matcher m = Pattern.compile("\\.\\.\\.|[,;:.!?]+(?=\\s)").matcher(s);
        while (m.find()) {
            if (m.end() >= s.length()) break;
            asked++;
            double want = first + (last - first) * (letters(s.substring(0, m.start())) / (double) total);
            int win = (int) Math.max(35, (last - first) * 0.14), best = -1, len = 0;
            double top2 = 0;
            for (int i = Math.max(from, (int) want - win); i < Math.min(last - 5, want + win); i++) {
                if (e[i] >= top * 0.05) continue;
                int j = i;
                while (j < last && e[j] < top * 0.05) j++;
                double v = (j - i) * (1 - 0.6 * Math.abs((i + j) / 2.0 - want) / win);
                if (j - i >= 8 && v > top2) { top2 = v; best = i; len = j - i; }
                i = j;
            }
            if (best < 0) continue;
            found++;
            from = best + len + 5;
            int add = (int) (inside(s, m.start()) * 100) - len;
            if (add > 0) cuts.add(new int[]{(best + len / 2) * hop, add * hop});
        }
        if (cuts.isEmpty()) return a;
        int more = 0;
        for (int[] c : cuts) more += c[1];
        float[] y = new float[a.x.length + more];
        int src = 0, dst = 0, f = a.rate / 200;
        for (int[] c : cuts) {
            System.arraycopy(a.x, src, y, dst, c[0] - src);
            dst += c[0] - src;
            for (int i = 0; i < f; i++) y[dst - 1 - i] *= i / (float) f;
            dst += c[1];
            src = c[0];
        }
        System.arraycopy(a.x, src, y, dst, a.x.length - src);
        return new Audio(y, a.rate);
    }

    private static int letters(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) n++;
        return Math.max(1, n);
    }

    /** Sobe o tom aos poucos no fim da frase, como numa pergunta. */
    static Audio rise(Audio a, double amount) {
        float[] x = a.x;
        int end = x.length;
        while (end > 1 && Math.abs(x[end - 1]) < 0.01) end--;
        int span = (int) Math.min(end * 0.5, a.rate * 0.65), begin = end - span;
        if (span < a.rate / 10) return a;
        float[] y = new float[x.length];
        int n = 0;
        for (double p = 0; p < x.length - 2 && n < y.length; n++) {
            int i = (int) p;
            double t = p - i, u = Math.max(0, Math.min(1, (p - begin) / span));
            float a0 = x[Math.max(0, i - 1)], a1 = x[i], a2 = x[i + 1], a3 = x[i + 2];
            y[n] = (float) (a1 + 0.5 * t * (a2 - a0 + t * (2 * a0 - 5 * a1 + 4 * a2 - a3 + t * (3 * (a1 - a2) + a3 - a0))));
            p += 1 + amount * u * u * (3 - 2 * u);
        }
        return new Audio(Arrays.copyOf(y, n), a.rate);
    }
}
