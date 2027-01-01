package app.separa.core;

import java.io.*;
import java.nio.*;

/** WAV PCM 16-bit, estereo, 44,1 kHz. */
public final class WavWriter implements Closeable {
    public static final int RATE = 44100;
    private final RandomAccessFile f;
    private final OutputStream o;
    private long frames;
    private byte[] buf = new byte[0];
    private boolean closed;

    public WavWriter(File file) throws IOException {
        f = new RandomAccessFile(file, "rw");
        f.setLength(0);
        f.write(header(0));
        o = new BufferedOutputStream(new FileOutputStream(f.getFD()), 1 << 16);
    }

    public static byte[] header(long frames) {
        int data = (int) Math.min(0xFFFFFFFFL - 36, frames * 4);
        ByteBuffer b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(data + 36).put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '});
        b.putInt(16).putShort((short) 1).putShort((short) 2).putInt(RATE).putInt(RATE * 4).putShort((short) 4).putShort((short) 16);
        b.put(new byte[]{'d', 'a', 't', 'a'}).putInt(data);
        return b.array();
    }

    public void write(float[] l, float[] r, int n) throws IOException {
        if (buf.length < n * 4) buf = new byte[n * 4];
        for (int i = 0, p = 0; i < n; i++) {
            int a = s16(l[i]), b = s16(r[i]);
            buf[p++] = (byte) a; buf[p++] = (byte) (a >> 8);
            buf[p++] = (byte) b; buf[p++] = (byte) (b >> 8);
        }
        o.write(buf, 0, n * 4);
        frames += n;
    }

    static int s16(float x) { return Math.max(-32768, Math.min(32767, Math.round(x * 32768f))); }

    public long frames() { return frames; }

    @Override public void close() throws IOException {
        if (closed) return;
        closed = true;
        o.flush();
        f.seek(0);
        f.write(header(frames));
        f.close();
    }
}
