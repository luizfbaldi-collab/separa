package app.separa;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.*;
import app.separa.core.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CancellationException;
import org.json.*;

/** Faz a separacao em segundo plano, com notificacao. */
public final class SepService extends Service {
    private static final String CH = "sep";
    static volatile boolean running, cancel;
    static volatile String stage = "", error = "", doneId = "";
    static volatile float progress;
    static volatile long eta = -1;
    private long lastNote;

    static File marker(Context c) { return new File(c.getFilesDir(), "running"); }

    static Models[] needed(String mode, boolean six) {
        Models m = six && !mode.equals("vocal") ? Models.STEMS6 : Models.STEMS4;
        return mode.equals("drums") ? new Models[]{m, Models.DRUMS} : new Models[]{m};
    }

    static synchronized boolean start(Context c, Uri uri, String name, String mode, boolean six) {
        if (running) return false;
        running = true; cancel = false; error = ""; doneId = ""; stage = "Preparando"; progress = 0; eta = -1;
        Intent i = new Intent(c, SepService.class).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra("name", name).putExtra("mode", mode).putExtra("six", six);
        try { c.startForegroundService(i); }
        catch (RuntimeException e) { running = false; error = "O Android não deixou iniciar a separação. Tente de novo."; return false; }
        return true;
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CH, "Separação de músicas", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        if (i == null || i.getData() == null) { running = false; stopSelf(); return START_NOT_STICKY; }
        new Thread(() -> work(i), "separacao").start();
        return START_NOT_STICKY;
    }

    private Notification note() {
        PendingIntent p = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_note).setContentTitle(stage)
                .setProgress(100, (int) (progress * 100), false).setContentIntent(p).setOngoing(true).setOnlyAlertOnce(true).build();
    }

    private void at(String s, float p) {
        if (cancel) throw new CancellationException();
        boolean changed = !s.equals(stage);
        stage = s; progress = p;
        if (changed) try { java.nio.file.Files.write(marker(this).toPath(), s.getBytes(java.nio.charset.StandardCharsets.UTF_8)); } catch (java.io.IOException ignored) { }
        long now = SystemClock.elapsedRealtime();
        if (changed || now - lastNote > 1000) {
            lastNote = now;
            getSystemService(NotificationManager.class).notify(1, note());
        }
    }

    private void work(Intent i) {
        PowerManager.WakeLock wl = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "separa:job");
        wl.acquire(6 * 3600 * 1000L);
        String id = String.valueOf(System.currentTimeMillis());
        File dir = Library.dir(this, id);
        try {
            marker(this).createNewFile();
            separate(i, id, dir);
            doneId = id;
        } catch (CancellationException e) {
            Library.delete(dir);
        } catch (OutOfMemoryError e) {
            Library.delete(dir);
            error = "Faltou memória. Feche outros apps e tente de novo.";
        } catch (Throwable e) {
            Library.delete(dir);
            android.util.Log.e("Separa", "falha", e);
            error = e.getMessage() == null ? e.toString() : e.getMessage();
        } finally {
            marker(this).delete();
            wl.release();
            running = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void separate(Intent in, String id, File dir) throws Exception {
        String mode = in.getStringExtra("mode");
        boolean six = in.getBooleanExtra("six", false), vocal = mode.equals("vocal"), drums = mode.equals("drums");
        Models[] need = needed(mode, six);
        for (Models m : need) m.ensure(this, (d, t) -> at("Baixando a IA (só na primeira vez)", t > 0 ? d / (float) t : 0));
        if (!dir.mkdirs()) throw new IOException("Não consegui criar a pasta da música.");
        File mix = new File(dir, "mix.tmp");
        Decoder.toWav(this, in.getData(), mix, f -> at("Lendo a música", f));

        // ordem de saida dos modelos
        String[] base = need[0] == Models.STEMS6
                ? new String[]{"drums", "bass", "other", "vocals", "guitar", "piano"}
                : new String[]{"drums", "bass", "other", "vocals"};
        String[] kit = {"kick", "snare", "cymbals", "toms"};
        int tracks = vocal ? 2 : base.length + (drums ? 4 : 0);
        if (dir.getUsableSpace() < mix.length() * (tracks + 1L))
            throw new IOException("Falta espaço: libere uns " + (mix.length() * (tracks + 1L) / 1000000) + " MB no celular.");

        long frames;
        try (WavReader r = new WavReader(mix); WavReader orig = new WavReader(mix)) {
            frames = r.frames;
            if (vocal) split(need[0], r, new String[]{"vocals", "instrumental"}, dir, base.length, orig, "Removendo a voz");
            else split(need[0], r, base, dir, base.length, null, "Separando os instrumentos");
        }
        if (drums) try (WavReader r = new WavReader(new File(dir, "drums.wav"))) {
            split(Models.DRUMS, r, kit, dir, 4, null, "Separando a bateria por peças");
        }
        eta = -1;
        List<String> order = new ArrayList<>();
        if (vocal) Collections.addAll(order, "vocals", "instrumental");
        else {
            order.add("vocals");
            if (drums) { Collections.addAll(order, kit); new File(dir, "drums.wav").delete(); }
            else order.add("drums");
            order.add("bass");
            if (base.length == 6) { order.add("guitar"); order.add("piano"); }
            order.add("other");
        }
        mix.delete();
        JSONArray st = new JSONArray();
        for (int k = 0; k < order.size(); k++) {
            at("Montando o player", k / (float) order.size());
            JSONArray pk = new JSONArray();
            for (int v : Peaks.of(new File(dir, order.get(k) + ".wav"), 240)) pk.put(v);
            st.put(new JSONObject().put("key", order.get(k)).put("peaks", pk));
        }
        JSONObject meta = new JSONObject().put("name", in.getStringExtra("name"))
                .put("seconds", frames / (double) WavWriter.RATE).put("stems", st);
        Files.write(new File(dir, "meta.json").toPath(), meta.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Com orig != null grava voz e (original - voz); senao grava todas as saidas do modelo. */
    private void split(Models which, WavReader src, String[] names, File dir, int stems, WavReader orig, String label) throws Exception {
        at(label, 0);
        eta = -1;
        WavWriter[] w = new WavWriter[names.length];
        try (SegmentModel m = which == Models.DRUMS ? new OrtModel.Drums(which.file(this)) : new OrtModel.Demucs(which.file(this), stems)) {
            for (int i = 0; i < w.length; i++) w[i] = new WavWriter(new File(dir, names[i] + ".wav"));
            float[][] o = orig == null ? null : new float[2][m.segment()];
            long t0 = SystemClock.elapsedRealtime();
            Chunker.run(src, m, (x, n, pos) -> {
                if (orig == null) {
                    for (int s = 0; s < w.length; s++) w[s].write(x[s][0], x[s][1], n);
                } else {
                    float[][] v = x[3];
                    orig.read(pos, o, n);
                    for (int c = 0; c < 2; c++) for (int k = 0; k < n; k++) o[c][k] -= v[c][k];
                    w[0].write(v[0], v[1], n);
                    w[1].write(o[0], o[1], n);
                }
            }, (d, t) -> {
                if (d > 0) eta = (SystemClock.elapsedRealtime() - t0) / d * (t - d) / 1000;
                at(label, d / (float) t);
            });
        } finally { for (WavWriter x : w) if (x != null) x.close(); }
    }
}
