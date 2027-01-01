package app.clonavoz.core;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Audio mono em memoria. */
public final class Audio {
    public final float[] x;
    public final int rate;

    public Audio(float[] x, int rate) { this.x = x; this.rate = rate; }

    public double seconds() { return x.length / (double) rate; }

    /** sinc com janela de Blackman; filtra antes de reduzir a taxa. */
    public Audio to(int out) {
        if (out == rate) return this;
        double ratio = rate / (double) out, cut = Math.min(1, 1 / ratio) * 0.96;
        int half = (int) Math.ceil(20 / cut), ph = 256, n = (int) Math.floor(x.length / ratio);
        float[][] t = new float[ph + 1][2 * half];
        for (int p = 0; p <= ph; p++) {
            double sum = 0;
            for (int i = 0; i < 2 * half; i++) {
                double d = i - half + 1 - p / (double) ph, u = d / half;
                double s = d == 0 ? cut : Math.sin(Math.PI * cut * d) / (Math.PI * d);
                double v = Math.abs(u) >= 1 ? 0 : s * (0.42 + 0.5 * Math.cos(Math.PI * u) + 0.08 * Math.cos(2 * Math.PI * u));
                t[p][i] = (float) v;
                sum += v;
            }
            for (int i = 0; i < 2 * half; i++) t[p][i] /= (float) sum;
        }
        float[] y = new float[n];
        java.util.stream.IntStream.range(0, n).parallel().forEach(k -> {
            double c = k * ratio;
            int b = (int) c, first = b - half + 1;
            double f = (c - b) * ph;
            int p = (int) f;
            float fr = (float) (f - p), s = 0;
            float[] a = t[p], z = t[p + 1];
            for (int i = Math.max(0, -first), e = Math.min(2 * half, x.length - first); i < e; i++)
                s += x[first + i] * (a[i] + (z[i] - a[i]) * fr);
            y[k] = s;
        });
        return new Audio(y, out);
    }

    /** Corta silencio das pontas e limita a duracao. */
    public Audio trim(double maxSeconds) {
        float peak = 0;
        for (float v : x) peak = Math.max(peak, Math.abs(v));
        float th = Math.max(0.005f, peak * 0.03f);
        int a = 0, b = x.length;
        while (a < b && Math.abs(x[a]) < th) a++;
        while (b > a && Math.abs(x[b - 1]) < th) b--;
        int pad = rate / 10;
        a = Math.max(0, a - pad);
        b = Math.min(x.length, b + pad);
        b = (int) Math.min(b, a + (long) (maxSeconds * rate));
        return new Audio(Arrays.copyOfRange(x, a, b), rate);
    }

    /** Leva o pico a 0,9 quando o som esta baixo demais ou estourando. */
    public Audio level() {
        float peak = 0;
        for (float v : x) peak = Math.max(peak, Math.abs(v));
        if (peak < 1e-4 || (peak > 0.3f && peak <= 1f)) return this;
        float[] y = new float[x.length];
        for (int i = 0; i < y.length; i++) y[i] = x[i] * 0.9f / peak;
        return new Audio(y, rate);
    }

    /** WAV 16-bit mono, com uma nota dizendo que a voz e sintetica quando note != null. */
    public void write(File f, String note) throws IOException { write(f, new float[][]{x}, rate, note); }

    public static void write(File f, float[][] x, int rate, String note) throws IOException {
        byte[] c = note == null ? new byte[0] : note.getBytes(StandardCharsets.US_ASCII);
        int ch = x.length, n = x[0].length, data = n * ch * 2, cl = c.length + 1 + (c.length + 1) % 2, list = note == null ? 0 : 20 + cl;
        try (OutputStream o = new BufferedOutputStream(new FileOutputStream(f), 1 << 16)) {
            ByteBuffer b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            b.put("RIFF".getBytes()).putInt(36 + data + list).put("WAVEfmt ".getBytes()).putInt(16);
            b.putShort((short) 1).putShort((short) ch).putInt(rate).putInt(rate * ch * 2).putShort((short) (ch * 2)).putShort((short) 16);
            b.put("data".getBytes()).putInt(data);
            o.write(b.array());
            for (int i = 0; i < n; i++) for (float[] q : x) {
                int v = Math.max(-32768, Math.min(32767, Math.round(q[i] * 32767)));
                o.write(v);
                o.write(v >> 8);
            }
            if (note != null) {
                b = ByteBuffer.allocate(list).order(ByteOrder.LITTLE_ENDIAN);
                b.put("LIST".getBytes()).putInt(12 + cl).put("INFOICMT".getBytes()).putInt(cl).put(c);
                o.write(b.array());
            }
        }
    }

    /** Le WAV 16-bit com qualquer numero de canais (o que este app grava). */
    public static Audio read(File f) throws IOException {
        byte[] d = java.nio.file.Files.readAllBytes(f.toPath());
        ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
        int ch = 1, rate = 0;
        for (int p = 12; p + 8 <= d.length; ) {
            String id = new String(d, p, 4, StandardCharsets.US_ASCII);
            int n = b.getInt(p + 4);
            if (id.equals("fmt ")) {
                ch = b.getShort(p + 10);
                rate = b.getInt(p + 12);
                if (b.getShort(p + 22) != 16) throw new IOException("WAV precisa ser de 16 bits");
            } else if (id.equals("data")) {
                n = Math.min(n, d.length - p - 8);
                float[] x = new float[n / 2 / ch];
                for (int i = 0; i < x.length; i++) {
                    int s = 0;
                    for (int c = 0; c < ch; c++) s += b.getShort(p + 8 + 2 * (i * ch + c));
                    x[i] = s / (32768f * ch);
                }
                return new Audio(x, rate);
            }
            p += 8 + n + (n & 1);
        }
        throw new IOException("WAV sem audio");
    }
}
