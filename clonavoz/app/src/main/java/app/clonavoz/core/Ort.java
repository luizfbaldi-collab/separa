package app.clonavoz.core;

import ai.onnxruntime.*;
import java.io.File;
import java.nio.*;

final class Ort {
    static final OrtEnvironment ENV = OrtEnvironment.getEnvironment();

    static OrtSession open(File f) throws OrtException {
        try (OrtSession.SessionOptions o = new OrtSession.SessionOptions()) {
            o.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
            if (!Boolean.getBoolean("arena")) { // devolve a memoria ao sistema a cada passo
                o.setCPUArenaAllocator(false);
                o.setMemoryPatternOptimization(false);
            }
            return ENV.createSession(f.getAbsolutePath(), o);
        }
    }

    static OnnxTensor floats(float[] v, long... shape) throws OrtException {
        FloatBuffer b = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(v).rewind();
        return OnnxTensor.createTensor(ENV, b, shape);
    }

    static float[] array(OnnxValue v) throws OrtException {
        FloatBuffer b = ((OnnxTensor) v).getFloatBuffer();
        float[] x = new float[b.remaining()];
        b.get(x);
        return x;
    }
}
