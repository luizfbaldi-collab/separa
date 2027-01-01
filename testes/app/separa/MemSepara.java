package app.separa;

import app.separa.core.*;
import java.io.File;
import java.nio.file.*;

/** Mede memoria e confere se as faixas somadas devolvem a musica. */
public class MemSepara {
    public static void main(String[] a) throws Exception {
        long t0 = System.nanoTime();
        int st = Integer.parseInt(a[1]);
        double[] e = new double[2];
        try (WavReader r = new WavReader(new File("musica.wav")); WavReader q = new WavReader(new File("musica.wav"));
             SegmentModel m = a[0].equals("drums") ? new OrtModel.Drums(new File("s/drums.onnx")) : new OrtModel.Demucs(new File("s/" + a[0] + ".onnx"), st)) {
            float[][] o = new float[2][m.segment()];
            Chunker.run(r, m, (x, n, p) -> {
                q.read(p, o, n);
                for (int c = 0; c < 2; c++) for (int i = 0; i < n; i++) {
                    float s = 0;
                    for (int k = 0; k < st; k++) s += x[k][c][i];
                    e[0] += (s - o[c][i]) * (s - o[c][i]);
                    e[1] += o[c][i] * o[c][i];
                }
            }, (d, t) -> { });
        }
        for (String l : Files.readAllLines(Paths.get("/proc/self/status"))) if (l.startsWith("VmHWM"))
            System.out.printf("SEP %s pico %s MB, %.1f s, soma das faixas x original: %.1f dB%n", a[0],
                    Long.parseLong(l.replaceAll("\\D", "")) / 1024, (System.nanoTime() - t0) / 1e9, 10 * Math.log10(e[1] / e[0]));
    }
}
