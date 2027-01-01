package app.separa;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import app.separa.core.*;
import java.io.*;
import java.nio.*;

/** Abre qualquer audio que o Android toca e grava WAV 44,1 kHz estereo. */
final class Decoder {
    interface Progress { void at(float f) throws Exception; }

    static void toWav(Context c, Uri uri, File out, Progress p) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try (WavWriter w = new WavWriter(out)) {
            ex.setDataSource(c, uri, null);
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
            Resampler rs = null;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inEnd = false;
            float[] l = new float[0], r = l;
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
                    if (rs == null) rs = new Resampler(of.getInteger(MediaFormat.KEY_SAMPLE_RATE), w);
                    ByteBuffer b = codec.getOutputBuffer(o);
                    b.position(info.offset).limit(info.offset + info.size);
                    b = b.slice().order(ByteOrder.nativeOrder());
                    int n = info.size / (ch * (flt ? 4 : 2));
                    if (l.length < n) { l = new float[n]; r = new float[n]; }
                    for (int i = 0; i < n; i++) {
                        int q = i * ch, q2 = ch > 1 ? q + 1 : q;
                        l[i] = flt ? b.getFloat(q * 4) : b.getShort(q * 2) / 32768f;
                        r[i] = flt ? b.getFloat(q2 * 4) : b.getShort(q2 * 2) / 32768f;
                    }
                    rs.push(l, r, n);
                }
                codec.releaseOutputBuffer(o, false);
                p.at(dur > 0 ? Math.min(1f, info.presentationTimeUs / (float) dur) : 0);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
            if (rs != null) rs.finish();
            if (w.frames() < WavWriter.RATE) throw new IOException("A música é curta demais ou não pôde ser lida.");
        } finally {
            if (codec != null) codec.release();
            ex.release();
        }
    }
}
