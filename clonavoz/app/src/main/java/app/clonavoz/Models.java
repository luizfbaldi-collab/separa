package app.clonavoz;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;

/** Arquivos de IA, baixados uma unica vez para o armazenamento interno do app. */
enum Models {
    BUNDLE(Models.P, "bundle.json", "389ab9d942f044a6a71d04e86ba89b100dee21ed91ca9d099b19ac45b122d242", 24371),
    TOKENIZER(Models.P, "tokenizer.model", "3aa51309c55f114771c156aaeb86f6fc325991364aa3c38af74aecf1cbd0fade", 60995),
    BOS(Models.P, "bos_before_voice.npy", "9396378d581d63554cc30f2861e5d5b825650ff3dd3594a9ddc73d18df0973f1", 4224),
    MAIN(Models.P, "flow_lm_main_int8.onnx", "119e5ce926cadc273508565143c86a7a9cd86450fa99cad6a37a79ba50f9db02", 76341079),
    FLOW(Models.P, "flow_lm_flow_int8.onnx", "53c50fc75f892687920c316513715bfbefbdb3b7642786e287c7971df53edb26", 9962530),
    DECODER(Models.P, "mimi_decoder_int8.onnx", "691f89f074585c828914cecd5396e30e0e2a14dbfa4890bd1b5806d303daeb4e", 22684077),
    ENCODER(Models.P, "mimi_encoder.onnx", "189d737f150a3d72be0818235c2b42f921cb1ad39107d11bb2e7f605fbdc7bc5", 39768446),
    TEXT(Models.P, "text_conditioner.onnx", "693523a9b8e8853a7130676fd0e8189939255411700f0207664715226a26c409", 16388344),
    CONVERTER(Models.V, "converter.onnx", "17c254cb33ca437f192d80e3bdc9cfdde39620aeb995a472345352e393955b64", 32664984),
    REF(Models.V, "ref_encoder.onnx", "2e8b8b34c880b6f5759b31e7a8ee4ac0a5eeeca2362ec5d1270c10793703ad02", 836521);

    static final String P = "https://huggingface.co/KevinAHM/pocket-tts-onnx/resolve/58a6d00cf13d239b6748cb0769f35c580a8f606c/onnx/portuguese/";
    static final String V = "https://huggingface.co/moonbox-dev/OpenVoiceV2-ONNX/resolve/1be2e319a10a88ff2d268eb1ec2977740df729f2/int8/";
    static final Models[] SPEAK = {BUNDLE, TOKENIZER, BOS, MAIN, FLOW, DECODER, ENCODER, TEXT}, SWAP = {CONVERTER, REF};

    final String url, file, sha;
    final long size;

    Models(String base, String file, String sha, long size) { this.url = base + file; this.file = file; this.sha = sha; this.size = size; }

    static File dir(Context c) { return new File(c.getFilesDir(), "models"); }
    File file(Context c) { return new File(dir(c), file); }
    boolean ready(Context c) { return file(c).isFile(); }

    static long missing(Context c, Models[] list) {
        long n = 0;
        for (Models m : list) if (!m.ready(c)) n += m.size;
        return n;
    }

    static void ensure(Context c, Models[] list, Progress p) throws Exception {
        long total = missing(c, list), before = 0;
        for (Models m : list) if (!m.ready(c)) {
            final long b = before;
            m.ensure(c, (d, t) -> p.at(b + d, total));
            before += m.size;
        }
    }

    interface Progress { void at(long done, long total) throws Exception; }

    File ensure(Context c, Progress p) throws Exception {
        File f = file(c);
        if (f.isFile()) return f;
        f.getParentFile().mkdirs();
        File part = new File(f.getPath() + ".part");
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(20000);
        h.setReadTimeout(30000);
        long have = part.length();
        if (have > 0) h.setRequestProperty("Range", "bytes=" + have + "-");
        try {
            int code = h.getResponseCode();
            if (code == 416) { part.delete(); throw new IOException("Download incompleto. Tente de novo."); }
            if (code != 200 && code != 206) throw new IOException("O servidor dos modelos respondeu " + code + ".");
            if (code == 200) have = 0;
            long total = have + Math.max(0, h.getContentLengthLong());
            try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(part, code == 206)) {
                byte[] b = new byte[1 << 16];
                long done = have;
                for (int n; (n = in.read(b)) > 0; ) {
                    out.write(b, 0, n);
                    done += n;
                    p.at(done, total);
                }
                if (total > have && done < total) throw new IOException("A conexão caiu. Tente de novo: o download continua de onde parou.");
            }
        } catch (UnknownHostException e) {
            throw new IOException("Sem internet. Ela só é necessária para baixar a IA na primeira vez.");
        } catch (SocketTimeoutException e) {
            throw new IOException("A conexão está lenta demais. Tente de novo: o download continua de onde parou.");
        } finally { h.disconnect(); }
        if (!hash(part).equals(sha)) {
            part.delete();
            throw new IOException("O arquivo da IA chegou diferente do esperado e foi apagado. Tente de novo.");
        }
        if (!part.renameTo(f)) throw new IOException("Não consegui guardar o modelo no celular.");
        return f;
    }

    private static String hash(File f) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[1 << 16];
            for (int n; (n = in.read(b)) > 0; ) d.update(b, 0, n);
        }
        StringBuilder s = new StringBuilder();
        for (byte x : d.digest()) s.append(String.format("%02x", x & 0xff));
        return s.toString();
    }
}
