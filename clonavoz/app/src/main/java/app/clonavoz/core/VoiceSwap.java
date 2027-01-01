package app.clonavoz.core;

import ai.onnxruntime.*;
import java.io.File;
import java.util.*;

/** OpenVoice V2: troca o timbre de uma gravacao, mantendo palavras, ritmo e entonacao. */
public final class VoiceSwap implements AutoCloseable {
    public static final int RATE = 22050;
    private static final int N = 1024, HOP = 256, BINS = 513, PAD = 384;
    private static final int SEG = HOP * Integer.getInteger("seg", 1032), OV = HOP * 43; // sobreposicao de 0,5 s
    private final OrtSession ref, conv;
    private final Fft fft = new Fft(N);

    public VoiceSwap(File dir) throws OrtException {
        ref = Ort.open(new File(dir, "ref_encoder.onnx"));
        conv = Ort.open(new File(dir, "converter.onnx"));
    }

    /** [BINS][T] em linha; layout = true devolve [T][BINS]. */
    private float[] spec(float[] x, boolean timeFirst) {
        int t = x.length / HOP;
        float[] out = new float[t * BINS], re = new float[N], im = new float[N];
        for (int f = 0; f < t; f++) {
            for (int i = 0; i < N; i++) {
                int p = f * HOP - PAD + i;
                if (p < 0) p = -p;
                if (p >= x.length) p = 2 * (x.length - 1) - p;
                re[i] = (float) (x[p] * (0.5 - 0.5 * Math.cos(2 * Math.PI * i / N)));
                im[i] = 0;
            }
            fft.run(re, im, false);
            for (int k = 0; k < BINS; k++)
                out[timeFirst ? f * BINS + k : k * t + f] = (float) Math.sqrt(re[k] * re[k] + im[k] * im[k] + 1e-6);
        }
        return out;
    }

    private float[] embed(float[] x) throws OrtException {
        x = Arrays.copyOf(x, Math.min(x.length, RATE * 60));
        int t = x.length / HOP;
        try (OnnxTensor s = Ort.floats(spec(x, true), 1, t, BINS); OrtSession.Result r = ref.run(Collections.singletonMap("spec", s))) {
            return Ort.array(r.get(0));
        }
    }

    public Audio convert(Audio source, Audio voice, Progress p) throws Exception {
        Audio src = source.to(RATE).level();
        float[] x = src.x;
        if (x.length < RATE) throw new IllegalArgumentException("O áudio precisa ter pelo menos 1 segundo.");
        float[] a = embed(src.trim(60).x), b = embed(voice.to(RATE).trim(60).level().x);
        float[] y = new float[x.length], w = new float[x.length];
        int stride = SEG - OV, count = Math.max(1, (x.length - OV + stride - 1) / stride);
        for (int c = 0; c < count; c++) {
            p.at(c / (double) count);
            int start = c * stride, len = Math.min(SEG, x.length - start);
            int padded = Math.max(HOP * 8, (len + HOP - 1) / HOP * HOP), t = padded / HOP;
            float[] in = Arrays.copyOf(Arrays.copyOfRange(x, start, start + len), padded);
            float[] noise = new float[192 * t];
            for (int f = 0; f < t; f++) { // mesmo ruido no trecho sobreposto
                Random r = new Random(7919L * (start / HOP + f) + 17);
                for (int k = 0; k < 192; k++) noise[k * t + f] = (float) r.nextGaussian();
            }
            Map<String, OnnxTensor> m = new HashMap<>();
            try (OnnxTensor s = Ort.floats(spec(in, false), 1, BINS, t); OnnxTensor n = Ort.floats(noise, 1, 192, t);
                 OnnxTensor sa = Ort.floats(a, 1, 256, 1); OnnxTensor sb = Ort.floats(b, 1, 256, 1)) {
                m.put("spec", s); m.put("noise", n); m.put("src_se", sa); m.put("tgt_se", sb);
                try (OrtSession.Result r = conv.run(m)) {
                    float[] o = Ort.array(r.get(0));
                    for (int i = 0; i < Math.min(len, o.length); i++) {
                        float g = Math.min(1f, (i + 1f) / OV);
                        if (c < count - 1) g = Math.min(g, Math.max(0f, (len - i) / (float) OV));
                        y[start + i] += o[i] * g;
                        w[start + i] += g;
                    }
                }
            }
        }
        for (int i = 0; i < y.length; i++) if (w[i] > 0) y[i] /= w[i];
        p.at(1);
        return new Audio(y, RATE);
    }

    @Override public void close() throws OrtException { ref.close(); conv.close(); }
}
