package app.clonavoz;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.*;
import app.clonavoz.core.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import org.json.JSONObject;

/** Gera os audios em segundo plano, com notificacao. */
public final class JobService extends Service {
    private static final String CH = "job", NOTE = "Voz sintetica gerada por IA (Clona Voz)";
    static volatile boolean running, cancel;
    static volatile String stage = "", error = "", doneId = "";
    static volatile double progress;
    private long lastNote;

    static File marker(Context c) { return new File(c.getFilesDir(), "running"); }

    /** text != null: texto em voz. Senao, converte o audio de src. */
    static synchronized boolean start(Context c, String voice, String text, Uri src, String title, double speed, double strength, boolean preview) {
        if (running) return false;
        running = true; cancel = false; error = ""; doneId = ""; stage = "Preparando"; progress = 0;
        Intent i = new Intent(c, JobService.class).putExtra("voice", voice).putExtra("text", text).putExtra("title", title)
                .putExtra("speed", speed).putExtra("strength", strength).putExtra("preview", preview);
        if (src != null) i.setData(src).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { c.startForegroundService(i); }
        catch (RuntimeException e) { running = false; error = "O Android não deixou começar. Tente de novo."; return false; }
        return true;
    }

    /** Aplica reverb e delay em um audio ja criado. fx: {reverb, room, delay, time, repeat}. */
    static synchronized boolean effect(Context c, String source, String fx, boolean preview) {
        if (running) return false;
        running = true; cancel = false; error = ""; doneId = ""; stage = "Preparando"; progress = 0;
        try { c.startForegroundService(new Intent(c, JobService.class).putExtra("source", source).putExtra("fx", fx).putExtra("preview", preview)); }
        catch (RuntimeException e) { running = false; error = "O Android não deixou começar. Tente de novo."; return false; }
        return true;
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CH, "Criação de áudios", NotificationManager.IMPORTANCE_LOW));
        startForeground(1, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        if (i == null) { running = false; stopSelf(); return START_NOT_STICKY; }
        new Thread(() -> work(i), "voz").start();
        return START_NOT_STICKY;
    }

    private Notification note() {
        PendingIntent p = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_note).setContentTitle(stage)
                .setProgress(100, (int) (progress * 100), false).setContentIntent(p).setOngoing(true).setOnlyAlertOnce(true).build();
    }

    private void at(String s, double p) {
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
        PowerManager.WakeLock wl = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "clonavoz:job");
        wl.acquire(2 * 3600 * 1000L);
        String id = String.valueOf(System.currentTimeMillis());
        try {
            marker(this).createNewFile();
            create(i, id);
            doneId = i.getBooleanExtra("preview", false) ? "previa" : id;
        } catch (CancellationException e) {
            Store.remove(this, "audios", id);
        } catch (OutOfMemoryError e) {
            Store.remove(this, "audios", id);
            error = "Faltou memória. Feche outros apps ou use um áudio mais curto.";
        } catch (Throwable e) {
            Store.remove(this, "audios", id);
            android.util.Log.e("ClonaVoz", "falha", e);
            error = e.getMessage() == null ? e.toString() : e.getMessage();
        } finally {
            marker(this).delete();
            wl.release();
            running = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void effect(Intent i, String id) throws Exception {
        String source = i.getStringExtra("source");
        boolean preview = i.getBooleanExtra("preview", false);
        JSONObject f = new JSONObject(i.getStringExtra("fx")), m = Store.meta(this, "audios", source);
        at("Aplicando o efeito", 0.1);
        Audio a = Audio.read(Store.file(this, "audios", source, ".wav"));
        int rate = a.rate;
        if (preview && a.seconds() > 15) a = new Audio(Arrays.copyOf(a.x, rate * 15), rate);
        float[][] y = f.getDouble("reverb") <= 0 && f.getDouble("delay") <= 0 ? new float[][]{a.x} : Space.apply(a, f.getDouble("reverb"), f.getInt("room"), f.getDouble("delay"), f.getDouble("time"), f.getDouble("repeat"));
        a = null;
        at("Ajustando o volume", 0.5);
        double volume = f.getDouble("volume");
        y = f.getBoolean("normalize") ? Effects.loud(y, rate, Effects.TARGET + volume) : Effects.volume(y, rate, volume);
        at("Guardando", 0.9);
        Audio.write(Store.file(this, preview ? "preview" : "audios", id, ".wav"), y, rate, NOTE);
        if (preview) return;
        String name = m.getString("name");
        Store.put(this, "audios", id, new JSONObject().put("name", name.endsWith(" ajustado") ? name : name + " ajustado").put("voice", m.getString("voice"))
                .put("kind", "fx").put("seconds", y[0].length / (double) rate));
    }

    private void create(Intent i, String id) throws Exception {
        if (i.getStringExtra("source") != null) { effect(i, id); return; }
        String voice = i.getStringExtra("voice"), text = i.getStringExtra("text");
        JSONObject v = Store.meta(this, "voices", voice);
        Models.ensure(this, text != null ? Models.SPEAK : Models.SWAP, (d, t) -> at("Baixando a IA (só na primeira vez)", d / (double) t));
        boolean preview = i.getBooleanExtra("preview", false);
        double speed = Math.max(0.5, Math.min(2, i.getDoubleExtra("speed", 1))), strength = i.getDoubleExtra("strength", 1);
        Audio ref = Audio.read(Store.file(this, "voices", voice, ".wav")), out;
        if (text != null) {
            at("Aprendendo a voz", 0);
            Map<Mood, Audio> refs = new EnumMap<>(Mood.class);
            refs.put(Mood.NORMAL, ref);
            for (Mood.Part q : Mood.split(text)) {
                File f = Store.mood(this, voice, q.mood);
                if (q.mood != Mood.NORMAL && f.isFile() && !refs.containsKey(q.mood)) refs.put(q.mood, Audio.read(f));
            }
            try (Pocket p = new Pocket(Models.dir(this), refs)) {
                at("Criando o áudio", 0);
                out = p.speak(text, speed, strength, System.nanoTime(), f -> at("Criando o áudio", f));
            }
        } else {
            at("Lendo o áudio", 0);
            Audio src = Decoder.read(this, i.getData(), preview ? 10 : 600, (d) -> at("Lendo o áudio", d));
            at("Trocando a voz", 0);
            try (VoiceSwap s = new VoiceSwap(Models.dir(this))) { out = s.convert(src, ref, f -> at("Trocando a voz", f)); }
            out = Effects.clean(Effects.speed(out, speed));
        }
        at("Guardando", 1);
        if (preview) { out.write(Store.file(this, "preview", "0", ".wav"), NOTE); return; }
        out.write(Store.file(this, "audios", id, ".wav"), NOTE);
        Store.put(this, "audios", id, new JSONObject().put("name", i.getStringExtra("title")).put("voice", v.getString("name"))
                .put("kind", text != null ? "text" : "swap").put("seconds", out.seconds()));
    }
}
