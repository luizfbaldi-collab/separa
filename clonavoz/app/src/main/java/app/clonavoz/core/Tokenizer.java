package app.clonavoz.core;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** SentencePiece unigram com bytes de reserva; le direto o tokenizer.model. */
public final class Tokenizer {
    private final Map<String, Integer> ids = new HashMap<>();
    private final List<Float> scores = new ArrayList<>();
    private final int[] bytes = new int[256];
    private int longest;
    private float min;

    public Tokenizer(File model) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(model.toPath())).order(ByteOrder.LITTLE_ENDIAN);
        while (b.hasRemaining()) {
            int tag = (int) varint(b);
            if (tag != 10) { skip(b, tag); continue; }
            int end = (int) varint(b);
            end += b.position();
            String piece = "";
            float score = 0;
            int type = 1;
            while (b.position() < end) {
                int t = (int) varint(b);
                if (t == 10) {
                    byte[] s = new byte[(int) varint(b)];
                    b.get(s);
                    piece = new String(s, StandardCharsets.UTF_8);
                } else if (t == 21) score = b.getFloat();
                else if (t == 24) type = (int) varint(b);
                else skip(b, t);
            }
            int id = scores.size();
            scores.add(score);
            if (type == 6) bytes[Integer.parseInt(piece.substring(3, 5), 16)] = id;
            else if (type == 1 || type == 4) {
                ids.put(piece, id);
                longest = Math.max(longest, piece.length());
                min = Math.min(min, score);
            }
        }
    }

    private static long varint(ByteBuffer b) {
        long v = 0;
        for (int s = 0; ; s += 7) {
            byte x = b.get();
            v |= (long) (x & 127) << s;
            if (x >= 0) return v;
        }
    }

    private static void skip(ByteBuffer b, int tag) throws IOException {
        int n;
        switch (tag & 7) {
            case 0: varint(b); return;
            case 1: n = 8; break;
            case 2: n = (int) varint(b); break;
            case 5: n = 4; break;
            default: throw new IOException("tokenizer.model invalido");
        }
        b.position(b.position() + n);
    }

    public long[] encode(String text) {
        String s = "\u2581" + text.replace(' ', '\u2581');
        int n = s.length();
        float[] best = new float[n + 1];
        int[] from = new int[n + 1], id = new int[n + 1];
        Arrays.fill(best, Float.NEGATIVE_INFINITY);
        best[0] = 0;
        for (int i = 0; i < n; i++) {
            if (best[i] == Float.NEGATIVE_INFINITY) continue;
            int one = Character.charCount(s.codePointAt(i));
            boolean single = false;
            for (int j = i + 1; j <= Math.min(n, i + longest); j++) {
                Integer k = ids.get(s.substring(i, j));
                if (k == null) continue;
                if (j == i + one) single = true;
                float v = best[i] + scores.get(k);
                if (v > best[j]) { best[j] = v; from[j] = i; id[j] = k; }
            }
            if (!single && best[i] + min - 10 > best[i + one]) {
                best[i + one] = best[i] + min - 10;
                from[i + one] = i;
                id[i + one] = -1;
            }
        }
        ArrayDeque<Long> out = new ArrayDeque<>();
        for (int j = n; j > 0; j = from[j]) {
            if (id[j] >= 0) out.addFirst((long) id[j]);
            else {
                byte[] u = s.substring(from[j], j).getBytes(StandardCharsets.UTF_8);
                for (int q = u.length - 1; q >= 0; q--) out.addFirst((long) bytes[u[q] & 255]);
            }
        }
        long[] r = new long[out.size()];
        int i = 0;
        for (long v : out) r[i++] = v;
        return r;
    }
}
