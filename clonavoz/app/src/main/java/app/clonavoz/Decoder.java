package app.clonavoz;

import android.content.Context;
import android.media.*;
import android.net.Uri;
import android.os.SystemClock;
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
        float part = 0;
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
            short[] s16 = new short[0];
            float[] f32 = new float[0];
            long alive = SystemClock.elapsedRealtime(), max = Long.MAX_VALUE;
            while (len < max) {
                for (int i; !inEnd && (i = codec.dequeueInputBuffer(0)) >= 0; ) { // enche a fila: o decodificador nunca espera
                    int n = ex.readSampleData(codec.getInputBuffer(i), 0);
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        inEnd = true;
                    } else {
                        codec.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0);
                        ex.advance();
                    }
                }
                int o = codec.dequeueOutputBuffer(info, 10000);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { of = codec.getOutputFormat(); continue; }
                if (o < 0) {
                    p.at(part);
                    if (SystemClock.elapsedRealtime() - alive > 10000) {
                        if (rate > 0 && len > rate) break; // parou no fim sem avisar: fica com o que leu
                        throw new IOException("O celular não conseguiu ler esse áudio. Tente outro arquivo ou outro formato.");
                    }
                    continue;
                }
                if (info.size > 0) {
                    alive = SystemClock.elapsedRealtime();
                    int ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    boolean flt = of.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            && of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT;
                    if (rate == 0) {
                        rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        max = (long) maxSeconds * rate;
                        if (dur > 0) all = new float[(int) Math.min(max, dur / 1000000.0 * rate) + rate];
                    }
                    ByteBuffer b = codec.getOutputBuffer(o);
                    b.position(info.offset).limit(info.offset + info.size);
                    b = b.slice().order(ByteOrder.nativeOrder());
                    int q = info.size / (flt ? 4 : 2), n = q / ch;
                    if (len + n > all.length) all = Arrays.copyOf(all, Math.max(all.length + all.length / 2, len + n));
                    if (flt) {
                        if (f32.length < q) f32 = new float[q];
                        b.asFloatBuffer().get(f32, 0, q);
                    } else {
                        if (s16.length < q) s16 = new short[q];
                        b.asShortBuffer().get(s16, 0, q);
                    }
                    for (int i = 0, j = 0; i < n; i++) {
                        float v = 0;
                        for (int k = 0; k < ch; k++, j++) v += flt ? f32[j] : s16[j] / 32768f;
                        all[len++] = v / ch;
                    }
                }
                codec.releaseOutputBuffer(o, false);
                long end = dur > 0 ? Math.min(dur, maxSeconds * 1000000L) : 0;
                if (end > 0) part = Math.max(part, Math.min(1f, info.presentationTimeUs / (float) end));
                p.at(part);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
            if (rate == 0 || len < rate) throw new IOException("O áudio é curto demais ou não pôde ser lido.");
            return new Audio(Arrays.copyOf(all, (int) Math.min(len, (long) maxSeconds * rate)), rate);
        } finally {
            if (codec != null) codec.release();
            ex.release();
        }
    }
}
