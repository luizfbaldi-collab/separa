package app.separa.core;

import java.io.*;

public final class Peaks {
    /** Picos de 0 a 100 em `bins` fatias, para desenhar a forma de onda. */
    public static int[] of(File wav, int bins) throws IOException {
        int[] out = new int[bins];
        try (WavReader r = new WavReader(wav)) {
            float[][] b = new float[2][8192];
            for (long pos = 0; pos < r.frames; pos += 8192) {
                int n = (int) Math.min(8192, r.frames - pos);
                r.read(pos, b, n);
                for (int i = 0; i < n; i++) {
                    int k = (int) ((pos + i) * bins / r.frames);
                    int v = (int) (100 * Math.max(Math.abs(b[0][i]), Math.abs(b[1][i])));
                    if (v > out[k]) out[k] = v;
                }
            }
        }
        return out;
    }
}
