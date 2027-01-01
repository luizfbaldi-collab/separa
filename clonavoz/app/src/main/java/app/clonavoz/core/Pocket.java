package app.clonavoz.core;

import ai.onnxruntime.*;
import java.io.File;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.json.*;

/** Pocket TTS (Kyutai), exportacao ONNX em portugues: texto + amostra de voz -> fala em 24 kHz. */
public final class Pocket implements AutoCloseable {
    public static final int RATE = 24000;
    private static final int LATENT = 32, COND = 1024;
    private static final float TEMP = 0.7f, EOS = -4f;
    private final OrtSession main, flow, decoder;
    private final Tokenizer tok;
    private final JSONObject bundle;
    private final int maxTokens;
    private final OrtSession text;
    private State voice;

    /** Estados do modelo; cada passo usa como entrada as saidas do anterior, sem copiar. */
    private static final class State implements AutoCloseable {
        final OnnxTensor[] t;
        private final OrtSession.Result owner;

        State(OnnxTensor[] t, OrtSession.Result owner) { this.t = t; this.owner = owner; }

        void feed(Map<String, OnnxTensor> m) { for (int i = 0; i < t.length; i++) m.put("state_" + i, t[i]); }

        static State from(OrtSession.Result r, int offset, int n) {
            OnnxTensor[] t = new OnnxTensor[n];
            for (int i = 0; i < n; i++) t[i] = (OnnxTensor) r.get(offset + i);
            return new State(t, r);
        }

        @Override public void close() { if (owner != null) owner.close(); else for (OnnxTensor x : t) x.close(); }
    }

    public Pocket(File dir, Audio ref) throws Exception {
        float[] emb = encode(dir, ref); // sozinho na memoria, antes dos outros modelos
        bundle = new JSONObject(new String(Files.readAllBytes(new File(dir, "bundle.json").toPath()), StandardCharsets.UTF_8));
        maxTokens = bundle.getInt("max_token_per_chunk");
        tok = new Tokenizer(new File(dir, "tokenizer.model"));
        text = Ort.open(new File(dir, "text_conditioner.onnx"));
        main = Ort.open(new File(dir, "flow_lm_main_int8.onnx"));
        flow = Ort.open(new File(dir, "flow_lm_flow_int8.onnx"));
        decoder = Ort.open(new File(dir, "mimi_decoder_int8.onnx"));
        setVoice(dir, emb);
    }

    private static float[] encode(File dir, Audio ref) throws Exception {
        Audio a = ref.to(RATE).trim(20).level();
        try (OrtSession enc = Ort.open(new File(dir, "mimi_encoder.onnx"));
             OnnxTensor x = Ort.floats(a.x, 1, 1, a.x.length);
             OrtSession.Result r = enc.run(Collections.singletonMap("audio", x))) {
            return Ort.array(r.get(0));
        }
    }

    private State fresh(String manifest) throws Exception {
        JSONArray a = bundle.getJSONArray(manifest);
        OnnxTensor[] t = new OnnxTensor[a.length()];
        for (int i = 0; i < t.length; i++) {
            JSONObject e = a.getJSONObject(i);
            JSONArray s = e.getJSONArray("shape");
            long[] shape = new long[s.length()];
            int n = 1;
            for (int k = 0; k < shape.length; k++) n *= shape[k] = s.getLong(k);
            String fill = e.getString("fill"), type = e.getString("dtype");
            if (type.equals("float32")) {
                float[] v = new float[n];
                if (fill.equals("nan")) Arrays.fill(v, Float.NaN); else if (fill.equals("ones")) Arrays.fill(v, 1f);
                t[i] = Ort.floats(v, shape);
            } else if (type.equals("int64")) {
                long[] v = new long[n];
                if (fill.equals("ones")) Arrays.fill(v, 1);
                t[i] = OnnxTensor.createTensor(Ort.ENV, LongBuffer.wrap(v), shape);
            } else {
                ByteBuffer b = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder());
                for (int k = 0; k < n; k++) b.put(k, (byte) (fill.equals("ones") ? 1 : 0));
                t[i] = OnnxTensor.createTensor(Ort.ENV, b, shape, OnnxJavaType.BOOL);
            }
        }
        return new State(t, null);
    }

    private OrtSession.Result step(float[] seq, int frames, float[] cond, int len, State s) throws OrtException {
        Map<String, OnnxTensor> m = new HashMap<>();
        try (OnnxTensor a = Ort.floats(seq, 1, frames, LATENT); OnnxTensor b = Ort.floats(cond, 1, len, COND)) {
            m.put("sequence", a);
            m.put("text_embeddings", b);
            s.feed(m);
            return main.run(m);
        }
    }

    private void setVoice(File dir, float[] emb) throws Exception {
        float[] full = emb;
        if (bundle.getBoolean("insert_bos_before_voice")) {
            byte[] npy = Files.readAllBytes(new File(dir, "bos_before_voice.npy").toPath());
            full = new float[COND + emb.length];
            ByteBuffer.wrap(npy, npy.length - COND * 4, COND * 4).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(full, 0, COND);
            System.arraycopy(emb, 0, full, COND, emb.length);
        }
        try (State z = fresh("flow_lm_state_manifest")) {
            voice = State.from(step(new float[0], 0, full, full.length / COND, z), 2, z.t.length);
        }
    }

    public Audio speak(String input, long seed, Progress p) throws Exception {
        List<String> parts = TextPrep.chunks(TextPrep.clean(input), tok, maxTokens);
        if (parts.isEmpty()) throw new IllegalArgumentException("Escreva um texto com palavras.");
        Random rnd = new Random(seed);
        List<float[]> out = new ArrayList<>();
        int total = 0;
        for (int i = 0; i < parts.size(); i++) {
            final int k = i;
            float[] a = decode(latents(parts.get(i), rnd, f -> p.at((k + f * 0.9) / parts.size())));
            out.add(a);
            total += a.length;
            p.at((i + 1.0) / parts.size());
        }
        float[] y = new float[total];
        int at = 0;
        for (float[] a : out) { System.arraycopy(a, 0, y, at, a.length); at += a.length; }
        return new Audio(y, RATE);
    }

    private List<float[]> latents(String s, Random rnd, Progress p) throws Exception {
        long[] ids = tok.encode(s);
        int after = s.split(" ").length <= 4 ? 5 : 3, limit = (int) Math.ceil((ids.length / 3.0 + 2) * 12.5), eos = -1;
        List<float[]> out = new ArrayList<>();
        float[] cond;
        try (OnnxTensor t = OnnxTensor.createTensor(Ort.ENV, LongBuffer.wrap(ids), new long[]{1, ids.length});
             OrtSession.Result r = text.run(Collections.singletonMap("token_ids", t))) {
            cond = Ort.array(r.get(0));
        }
        int n = voice.t.length;
        State st = State.from(step(new float[0], 0, cond, ids.length, voice), 2, n);
        try {
            float[] cur = new float[LATENT];
            Arrays.fill(cur, Float.NaN);
            for (int i = 0; i < limit; i++) {
                p.at(Math.min(1, i / (ids.length * 4.5)));
                OrtSession.Result r = step(cur, 1, new float[0], 0, st);
                State next = State.from(r, 2, n);
                st.close();
                st = next;
                if (eos < 0 && Ort.array(r.get(1))[0] > EOS) eos = i;
                if (eos >= 0 && i >= eos + after) break;
                float[] x = new float[LATENT];
                for (int k = 0; k < LATENT; k++) x[k] = (float) (rnd.nextGaussian() * Math.sqrt(TEMP));
                Map<String, OnnxTensor> m = new HashMap<>();
                try (OnnxTensor s0 = Ort.floats(new float[]{0}, 1, 1); OnnxTensor t1 = Ort.floats(new float[]{1}, 1, 1);
                     OnnxTensor xt = Ort.floats(x, 1, LATENT)) {
                    m.put("c", (OnnxTensor) r.get(0));
                    m.put("s", s0);
                    m.put("t", t1);
                    m.put("x", xt);
                    try (OrtSession.Result f = flow.run(m)) {
                        float[] d = Ort.array(f.get(0));
                        for (int k = 0; k < LATENT; k++) x[k] += d[k];
                    }
                }
                out.add(x);
                cur = x;
            }
        } finally { st.close(); }
        return out;
    }

    private float[] decode(List<float[]> lat) throws Exception {
        float[] y = new float[lat.size() * 1920];
        int at = 0;
        State st = fresh("mimi_state_manifest");
        try {
            for (int i = 0; i < lat.size(); i += 12) {
                int n = Math.min(12, lat.size() - i);
                float[] x = new float[n * LATENT];
                for (int k = 0; k < n; k++) System.arraycopy(lat.get(i + k), 0, x, k * LATENT, LATENT);
                Map<String, OnnxTensor> m = new HashMap<>();
                st.feed(m);
                try (OnnxTensor t = Ort.floats(x, 1, n, LATENT)) {
                    m.put("latent", t);
                    OrtSession.Result r = decoder.run(m);
                    State next = State.from(r, 1, st.t.length);
                    st.close();
                    st = next;
                    float[] a = Ort.array(r.get(0));
                    int c = Math.min(a.length, y.length - at);
                    System.arraycopy(a, 0, y, at, c);
                    at += c;
                }
            }
        } finally { st.close(); }
        return Arrays.copyOf(y, at);
    }

    @Override public void close() throws OrtException {
        if (voice != null) voice.close();
        text.close(); main.close(); flow.close(); decoder.close();
    }
}
