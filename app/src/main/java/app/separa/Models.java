package app.separa;

import android.content.Context;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;

/** Modelos de IA, baixados uma unica vez para o armazenamento interno do app. */
enum Models {
    STEMS4("https://huggingface.co/StemSplitio/htdemucs-onnx/resolve/d54ed9eb60e258ea82131c6ee14578628816456a/htdemucs_fp16weights.onnx",
            "d05c269d0178d2a72ad484b10b11dd370193fc923201c3b27a99f848745db70a", 166),
    STEMS6("https://huggingface.co/StemSplitio/htdemucs-6s-onnx/resolve/49df9b6989cf2150840ea65b0bef77a2e471b678/htdemucs_6s_fp16weights.onnx",
            "7ce55792e2231c93fbf92de95f5fd5b3a5e6c89f7db690dfd693e8f1dce56869", 136),
    DRUMS("https://huggingface.co/b33zy/drumsep-v2-onnx/resolve/592d7cc503b4adb75b6a9ef5514fe6bbe40367d3/drumsep_v2_w10_f16w.onnx",
            "b05779ea756870f3fe359c63ac501dd12caf3b24d66237b1404bb4dd5b32839a", 168);

    interface Progress { void at(long done, long total) throws Exception; }

    final String url, sha;
    final int mb;

    Models(String url, String sha, int mb) { this.url = url; this.sha = sha; this.mb = mb; }

    File file(Context c) { return new File(new File(c.getFilesDir(), "models"), name() + ".onnx"); }
    boolean ready(Context c) { return file(c).isFile(); }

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
