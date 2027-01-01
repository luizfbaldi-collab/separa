package app.clonavoz.core;

import java.util.Arrays;

/** Delay (eco) e reverb (ambiente). Entra mono, sai estereo. */
public final class Space {
    private static final int[] COMB = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617}, PASS = {556, 441, 341, 225};
    private static final double[] FEED = {0.72, 0.86, 0.935};
    private static final double[] TAIL = {1.2, 2.5, 5};

    /**
     * reverb, delay e repeat de 0 a 1; room 0 sala, 1 salao, 2 igreja; time em segundos.
     */
    public static float[][] apply(Audio a, double reverb, int room, double delay, double time, double repeat) {
        reverb = clamp(reverb, 0, 1);
        delay = clamp(delay, 0, 1);
        time = clamp(time, 0.05, 1.5);
        repeat = clamp(repeat, 0, 0.8);
        room = Math.max(0, Math.min(2, room));
        double tail = 0;
        if (delay > 0) tail += Math.min(8, time * (1 + (repeat < 0.02 ? 0 : Math.log(0.01) / Math.log(repeat))));
        if (reverb > 0) tail += TAIL[room];
        int n = a.x.length + (int) (tail * a.rate);
        float[] in = Arrays.copyOf(a.x, n);
        if (delay > 0) echo(in, a.rate, delay, time, repeat);
        float[][] out = {in, reverb > 0 ? in.clone() : in};
        if (reverb > 0) {
            // as duas saidas leem a mesma entrada, entao a esquerda guarda o resultado a parte
            float[] dry = out[1];
            out[0] = new float[n];
            wet(dry, out[0], a.rate, room, reverb, 0);
            float[] right = in;
            wet(dry, right, a.rate, room, reverb, 23);
            out[1] = right;
        } else out[1] = in.clone();
        int f = Math.min(n, a.rate / 4); // termina sem corte seco
        for (float[] c : out) for (int i = 0; i < f; i++) c[n - 1 - i] *= i / (float) f;
        return out;
    }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    private static void echo(float[] x, int rate, double mix, double time, double repeat) {
        float[] line = new float[Math.max(1, (int) (time * rate))];
        double low = 0, k = 1 - Math.exp(-2 * Math.PI * 4500 / rate); // cada eco fica um pouco mais abafado
        for (int i = 0, p = 0; i < x.length; i++) {
            float e = line[p];
            low += k * (e - low);
            line[p] = (float) (x[i] + low * repeat);
            x[i] += (float) (e * mix * 0.8);
            if (++p == line.length) p = 0;
        }
    }

    private static void wet(float[] in, float[] out, int rate, int room, double mix, int spread) {
        double sc = rate / 44100.0, fb = FEED[room], damp = 0.3;
        float[][] comb = new float[COMB.length][], pass = new float[PASS.length][];
        for (int i = 0; i < comb.length; i++) comb[i] = new float[(int) ((COMB[i] + spread) * sc)];
        for (int i = 0; i < pass.length; i++) pass[i] = new float[(int) ((PASS[i] + spread) * sc)];
        int[] cp = new int[comb.length], pp = new int[pass.length];
        double[] lp = new double[comb.length];
        float[] pre = new float[rate / 50]; // 20 ms antes do ambiente, para a voz continuar clara
        float w = (float) (mix * 0.9), d = (float) (1 - mix * 0.45), norm = (float) (0.12 * Math.sqrt(1 - fb * fb)); // mesma intensidade nos tres ambientes
        for (int i = 0, p = 0; i < in.length; i++) {
            float x = in[i], v = pre[p];
            pre[p] = x;
            if (++p == pre.length) p = 0;
            double s = 0;
            for (int c = 0; c < comb.length; c++) {
                float[] l = comb[c];
                float y = l[cp[c]];
                lp[c] = y * (1 - damp) + lp[c] * damp + 1e-20;
                l[cp[c]] = (float) (v * norm + lp[c] * fb);
                if (++cp[c] == l.length) cp[c] = 0;
                s += y;
            }
            for (int c = 0; c < pass.length; c++) {
                float[] l = pass[c];
                float y = l[pp[c]];
                l[pp[c]] = (float) (s + y * 0.5);
                if (++pp[c] == l.length) pp[c] = 0;
                s = y - s;
            }
            out[i] = (float) (x * d + s * w);
        }
    }
}
