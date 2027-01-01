package app.separa;

import ai.onnxruntime.*;
import app.separa.core.*;
import java.io.File;
import java.nio.*;
import java.util.*;

/** Roda os modelos com ONNX Runtime. */
abstract class OrtModel implements SegmentModel {
    final OrtEnvironment env = OrtEnvironment.getEnvironment();
    final OrtSession session;
    final FloatBuffer mix;
    final int seg, stems;

    OrtModel(File model, int seg, int stems) throws OrtException {
        this.seg = seg;
        this.stems = stems;
        try (OrtSession.SessionOptions o = new OrtSession.SessionOptions()) {
            // nucleos demais (os economicos) deixam a conta mais lenta
            o.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
            // as otimizacoes automaticas expandem constantes e levam o pico de 1 GB para mais de 5 GB
            o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT);
            o.setCPUArenaAllocator(false); // menos memoria presa entre janelas
            o.setMemoryPatternOptimization(false);
            session = env.createSession(model.getAbsolutePath(), o);
        }
        mix = direct(2 * seg);
    }

    static FloatBuffer direct(int n) {
        return ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    void fill(float[][] in) {
        mix.clear();
        mix.put(in[0], 0, seg).put(in[1], 0, seg);
        mix.rewind();
    }

    static void copyWave(FloatBuffer b, float[][][] out, int seg) {
        b.rewind();
        for (float[][] s : out) { b.get(s[0], 0, seg); b.get(s[1], 0, seg); }
    }

    @Override public int segment() { return seg; }
    @Override public int stems() { return stems; }
    @Override public void close() throws OrtException { session.close(); }

    /** HT-Demucs: entra onda, sai onda (STFT dentro do modelo). */
    static final class Demucs extends OrtModel {
        Demucs(File f, int stems) throws OrtException { super(f, 343980, stems); }

        @Override public void run(float[][] in, float[][][] out) throws OrtException {
            fill(in);
            try (OnnxTensor t = OnnxTensor.createTensor(env, mix, new long[]{1, 2, seg});
                 OrtSession.Result r = session.run(Collections.singletonMap("mix", t))) {
                copyWave(((OnnxTensor) r.get(0)).getFloatBuffer(), out, seg);
            }
        }
    }

    /** DrumSep: entra onda + espectro; cada peca = onda + iSTFT do espectro. */
    static final class Drums extends OrtModel {
        private final HybridSpec spec = new HybridSpec(441000);
        private final FloatBuffer mag = direct(4 * HybridSpec.BINS * spec.frames);

        Drums(File f) throws OrtException { super(f, 441000, 4); }

        @Override public void run(float[][] in, float[][][] out) throws OrtException {
            fill(in);
            spec.forward(in, mag);
            mag.rewind();
            Map<String, OnnxTensor> feed = new HashMap<>();
            try (OnnxTensor a = OnnxTensor.createTensor(env, mix, new long[]{1, 2, seg});
                 OnnxTensor b = OnnxTensor.createTensor(env, mag, new long[]{1, 4, HybridSpec.BINS, spec.frames})) {
                feed.put("mix", a);
                feed.put("mag", b);
                try (OrtSession.Result r = session.run(feed)) {
                    OnnxTensor time = null, freq = null;
                    for (Map.Entry<String, OnnxValue> e : r) {
                        OnnxTensor t = (OnnxTensor) e.getValue();
                        if (t.getInfo().getShape().length == 5) freq = t; else time = t;
                    }
                    if (time == null || freq == null) throw new IllegalStateException("Modelo de bateria com formato inesperado.");
                    copyWave(time.getFloatBuffer(), out, seg);
                    FloatBuffer z = freq.getFloatBuffer();
                    for (int s = 0; s < stems; s++) spec.inverseAdd(z, s * 4 * HybridSpec.BINS * spec.frames, out[s]);
                }
            }
        }
    }
}
