package app.separa.core;

import java.io.*;
import java.nio.*;

/** Leitor dos WAV 16-bit estereo gravados por WavWriter (cabecalho fixo de 44 bytes). */
public final class WavReader implements Closeable {
    private final RandomAccessFile f;
    public final long frames;
    private byte[] buf = new byte[0];

    public WavReader(File file) throws IOException {
        f = new RandomAccessFile(file, "r");
        frames = Math.max(0, (f.length() - 44) / 4);
    }

    /** Le n quadros a partir de pos; completa com silencio depois do fim. */
    public synchronized void read(long pos, float[][] dst, int n) throws IOException {
        int got = (int) Math.max(0, Math.min(n, frames - pos));
        if (buf.length < n * 4) buf = new byte[n * 4];
        if (got > 0) {
            f.seek(44 + pos * 4);
            f.readFully(buf, 0, got * 4);
        }
        ShortBuffer s = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        for (int i = 0; i < got; i++) {
            dst[0][i] = s.get(2 * i) / 32768f;
            dst[1][i] = s.get(2 * i + 1) / 32768f;
        }
        for (int i = got; i < n; i++) dst[0][i] = dst[1][i] = 0f;
    }

    @Override public void close() throws IOException { f.close(); }
}
