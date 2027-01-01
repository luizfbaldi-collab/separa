package app.separa.core;

import java.io.IOException;
import java.util.Arrays;

/** Passa a musica pelo modelo em janelas com sobreposicao de 25%, sem carregar tudo na memoria. */
public final class Chunker {
    public interface Sink { void write(float[][][] x, int n, long pos) throws IOException; }
    public interface Progress { /** lanca excecao para cancelar */ void step(int done, int total) throws Exception; }

    public static int chunks(long total, int seg) {
        int ov = seg / 4, stride = seg - ov;
        return (int) Math.max(1, (total - ov + stride - 1) / stride);
    }

    public static void run(WavReader src, SegmentModel m, Sink sink, Progress prog) throws Exception {
        int n = m.segment(), ov = n / 4, stride = n - ov, s = m.stems();
        long total = src.frames;
        int chunks = chunks(total, n);
        float[] win = new float[n];
        for (int i = 0; i < n; i++)
            win[i] = Math.min(1f, Math.min(i + 1f, n - i) / (ov + 1f));
        float[][] in = new float[2][n];
        float[][][] out = new float[s][2][n], acc = new float[s][2][n];
        float[] w = new float[n];
        for (int c = 0; c < chunks; c++) {
            prog.step(c, chunks);
            long start = (long) c * stride;
            src.read(start, in, n);
            m.run(in, out);
            for (int st = 0; st < s; st++) for (int ch = 0; ch < 2; ch++) {
                float[] a = acc[st][ch], o = out[st][ch];
                for (int i = 0; i < n; i++) a[i] += o[i] * win[i];
            }
            for (int i = 0; i < n; i++) w[i] += win[i];
            int emit = (int) Math.min(c == chunks - 1 ? n : stride, total - start);
            for (int st = 0; st < s; st++) for (int ch = 0; ch < 2; ch++) {
                float[] a = acc[st][ch];
                for (int i = 0; i < emit; i++) a[i] /= w[i];
            }
            sink.write(acc, emit, start);
            for (int st = 0; st < s; st++) for (int ch = 0; ch < 2; ch++) shift(acc[st][ch], stride);
            shift(w, stride);
        }
        prog.step(chunks, chunks);
    }

    private static void shift(float[] a, int k) {
        System.arraycopy(a, k, a, 0, a.length - k);
        Arrays.fill(a, a.length - k, a.length, 0f);
    }
}
