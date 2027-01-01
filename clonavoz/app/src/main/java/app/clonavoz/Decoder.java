package app.clonavoz;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import app.clonavoz.core.Audio;
import java.io.*;
import java.nio.*;
import java.util.Arrays;

/** Abre qualquer audio que o Android toca, em mono. */
final class Decoder {
    interface Progress { void at(float f) throws Exception; }

    static Audio read(Context c, Uri uri, int maxSeconds, Progress p) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        float[] all = new float[1 << 18];
        int len = 0, rate = 0;
        try {
            try { ex.setDataSource(c, uri, null); }
            catch (IOException e) { throw new IOException("Não consegui abrir esse arquivo. Veja se ele toca no celular ou escolha outro."); }
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount() && fmt == null; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("audio/")) { ex.selectTrack(i); fmt = f; }
            }
            if (fmt == null) throw new IOException("Esse arquivo não tem áudio que eu consiga abrir.");
            long dur = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0;
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            codec.configure(fmt, null, null, 0);
            codec.start();
            MediaFormat of = codec.getOutputFormat();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inEnd = false;
            while (true) {
                if (!inEnd) {
                    int i = codec.dequeueInputBuffer(5000);
                    if (i >= 0) {
                        int n = ex.readSampleData(codec.getInputBuffer(i), 0);
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inEnd = true;
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int o = codec.dequeueOutputBuffer(info, 5000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { of = codec.getOutputFormat(); continue; }
                if (o < 0) { p.at(0); continue; }
                if (info.size > 0) {
                    int ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    boolean flt = of.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            && of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT;
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    ByteBuffer b = codec.getOutputBuffer(o);
                    b.position(info.offset).limit(info.offset + info.size);
                    b = b.slice().order(ByteOrder.nativeOrder());
                    int n = info.size / (ch * (flt ? 4 : 2));
                    if (len + n > all.length) all = Arrays.copyOf(all, Math.max(all.length * 2, len + n));
                    for (int i = 0; i < n; i++) {
                        float v = 0;
                        for (int k = 0; k < ch; k++) v += flt ? b.getFloat((i * ch + k) * 4) : b.getShort((i * ch + k) * 2) / 32768f;
                        all[len++] = v / ch;
                    }
                }
                codec.releaseOutputBuffer(o, false);
                p.at(dur > 0 ? Math.min(1f, info.presentationTimeUs / (float) dur) : 0);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || (rate > 0 && len >= (long) maxSeconds * rate)) break;
            }
            if (rate == 0 || len < rate) throw new IOException("O áudio é curto demais ou não pôde ser lido.");
            return new Audio(Arrays.copyOf(all, (int) Math.min(len, (long) maxSeconds * rate)), rate);
        } finally {
            if (codec != null) codec.release();
            ex.release();
        }
    }
}
