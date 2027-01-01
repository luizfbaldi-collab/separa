package app.clonavoz;

import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.WindowManager;
import android.webkit.*;
import app.clonavoz.core.*;
import java.io.*;
import java.util.concurrent.*;
import org.json.*;

public final class MainActivity extends Activity {
    private WebView web;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile Uri picked;
    private volatile int opening; // muda quando a pessoa desiste ou escolhe outro arquivo
    private volatile String pickedName = "";
    private MediaRecorder recorder;
    private long recStart;
    private MediaPlayer player;
    private AudioManager audio;
    private AudioFocusRequest focus;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!JobService.running && JobService.marker(this).exists()) {
            JobService.error = ExitInfo.explain(this, JobService.marker(this));
            JobService.marker(this).delete();
        }
        audio = getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setOnAudioFocusChangeListener(f -> { if (f < 0) stopPlay(); }).build();
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        if (getResources().getBoolean(R.bool.teste)) WebView.setWebContentsDebuggingEnabled(true); // so na versao de teste
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.bg));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setTextZoom(100);
        s.setAllowContentAccess(false);
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
            @Override public void onPageFinished(WebView v, String u) { if (picked != null) event("picked", pickedName); }
        });
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
        take(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); take(i); }

    @SuppressWarnings("deprecation")
    private void take(Intent i) {
        if (i != null && Intent.ACTION_SEND.equals(i.getAction())) {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null && "content".equals(u.getScheme())) use(u);
        }
    }

    @Override protected void onActivityResult(int q, int r, Intent d) {
        if (q == 1 && r == RESULT_OK && d != null && d.getData() != null) use(d.getData());
    }

    private void use(Uri u) {
        picked = u;
        pickedName = "Áudio";
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) pickedName = c.getString(0).replaceAll("\\.[A-Za-z0-9]{2,5}$", "");
        } catch (RuntimeException ignored) { }
        event("picked", pickedName);
    }

    private void event(String type, String value) {
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript("window.onNative&&onNative(" + JSONObject.quote(type) + "," + JSONObject.quote(value) + ")", null); });
    }

    @Override public void onRequestPermissionsResult(int q, String[] p, int[] r) {
        if (q == 3) event(r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED ? "mic" : "error", "Sem permissão para usar o microfone. Libere nas configurações do app.");
    }

    private File editFile() { return new File(getCacheDir(), "edicao.wav"); }

    /** Deixa o audio pronto para o editor e manda a forma de onda para a tela. */
    private void edit(Audio a) throws Exception {
        if (a.seconds() < 1) throw new IOException("O áudio precisa ter pelo menos 1 segundo.");
        a.write(editFile(), null);
        JSONArray p = new JSONArray();
        for (int v : Cut.peaks(a, (int) Math.max(600, Math.min(60000, a.seconds() * 200)))) p.put(v);
        event("edit", new JSONObject().put("seconds", a.seconds()).put("peaks", p).toString());
    }

    private void dropCuts() {
        if (JobService.running) return; // pode estar lendo o trecho
        File[] l = getCacheDir().listFiles((d, n) -> n.startsWith("trecho-"));
        if (l != null) for (File f : l) f.delete();
    }

    private File recFile() { return new File(getCacheDir(), "gravacao.m4a"); }

    private synchronized void endRecording(boolean keep) {
        MediaRecorder r = recorder;
        if (r == null) return;
        recorder = null;
        boolean ok = true;
        try { r.stop(); } catch (RuntimeException e) { ok = false; }
        r.release();
        runOnUiThread(() -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
        if (!keep) return;
        if (!ok) { event("error", "A gravação ficou curta demais."); return; }
        picked = Uri.fromFile(recFile());
        pickedName = "Gravação";
        event("picked", pickedName);
    }

    private synchronized void stopPlay() {
        MediaPlayer p = player;
        player = null;
        if (p != null) p.release();
    }

    @Override protected void onStop() { super.onStop(); endRecording(true); stopPlay(); }

    @Override protected void onDestroy() {
        endRecording(false);
        stopPlay();
        audio.abandonAudioFocusRequest(focus);
        io.shutdown();
        web.destroy();
        web = null;
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        web.evaluateJavascript("window.onBack?onBack():false", v -> { if (!"true".equals(v)) finish(); });
    }

    private interface Task { void run() throws Exception; }

    private void work(Task t) {
        io.execute(() -> {
            try { t.run(); }
            catch (CancellationException e) { /* a pessoa desistiu */ }
            catch (OutOfMemoryError e) { event("error", "Esse áudio é grande demais para este celular."); }
            catch (Throwable e) { event("error", e.getMessage() == null ? e.toString() : e.getMessage()); }
        });
    }

    /** Chamado pela tela (assets/index.html), a unica pagina carregada. */
    private final class Bridge {
        @JavascriptInterface public void pick() {
            runOnUiThread(() -> {
                try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), 1); }
                catch (ActivityNotFoundException e) { event("error", "Este celular não tem um seletor de arquivos."); }
            });
        }

        @JavascriptInterface public void unpick() { picked = null; opening++; dropCuts(); }

        @JavascriptInterface public void loadEdit() {
            Uri u = picked;
            if (u == null) return;
            final int id = ++opening, last[] = {-1};
            // em linha propria: um arquivo da nuvem que trave nao segura o resto do app
            new Thread(() -> {
                try {
                    Audio a = Decoder.read(MainActivity.this, u, 600, f -> {
                        if (id != opening) throw new CancellationException();
                        int k = (int) (f * 90);
                        if (k != last[0]) { last[0] = k; event("load", String.valueOf(k)); }
                    }).to(24000);
                    event("load", "95");
                    if (id == opening) edit(a);
                } catch (CancellationException e) { /* a pessoa desistiu */
                } catch (OutOfMemoryError e) { if (id == opening) event("error", "Esse áudio é grande demais para este celular.");
                } catch (Throwable e) { if (id == opening) event("error", e.getMessage() == null ? e.toString() : e.getMessage()); }
            }, "abrir").start();
        }

        @JavascriptInterface public void loadVoice(String id) {
            work(() -> edit(Audio.read(Store.file(MainActivity.this, "voices", id, ".wav"))));
        }

        /** segs: [[inicio, fim], ...] em segundos. use: "play" ouve, "pick" usa como audio escolhido, ou o id da voz a trocar. */
        @JavascriptInterface public void cut(String segs, String use) {
            work(() -> {
                JSONArray a = new JSONArray(segs);
                double[][] s = new double[a.length()][];
                for (int i = 0; i < s.length; i++) s[i] = new double[]{a.getJSONArray(i).getDouble(0), a.getJSONArray(i).getDouble(1)};
                Audio c = Cut.render(Audio.read(editFile()), s);
                if (use.equals("play")) c.write(Store.file(MainActivity.this, "preview", "0", ".wav"), null);
                else if (use.equals("pick")) {
                    dropCuts();
                    File f = new File(getCacheDir(), "trecho-" + System.currentTimeMillis() + ".wav");
                    c.write(f, null);
                    picked = Uri.fromFile(f);
                } else {
                    if (c.seconds() < 5) throw new IOException("A voz precisa ficar com pelo menos 5 segundos.");
                    JSONObject m = Store.meta(MainActivity.this, "voices", use);
                    File f = Store.file(MainActivity.this, "voices", use, ".wav"), t = new File(f.getPath() + ".tmp");
                    c.write(t, null);
                    if (!t.renameTo(f)) throw new IOException("Não consegui guardar o corte.");
                    Store.put(MainActivity.this, "voices", use, m.put("seconds", c.seconds()));
                }
                event("cut", use);
            });
        }

        /** false = pediu permissao; a tela tenta de novo quando vier o evento "mic". */
        @SuppressWarnings("deprecation")
        @JavascriptInterface public boolean record() {
            if (checkSelfPermission("android.permission.RECORD_AUDIO") != PackageManager.PERMISSION_GRANTED) {
                runOnUiThread(() -> requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 3));
                return false;
            }
            stopPlay();
            synchronized (MainActivity.this) {
                if (recorder != null) return true;
                MediaRecorder r = new MediaRecorder();
                try {
                    r.setAudioSource(MediaRecorder.AudioSource.MIC);
                    r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                    r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                    r.setAudioSamplingRate(44100);
                    r.setAudioEncodingBitRate(160000);
                    r.setOutputFile(recFile().getPath());
                    r.prepare();
                    r.start();
                } catch (IOException | RuntimeException e) {
                    r.release();
                    event("error", "Não consegui usar o microfone. Veja se outro app está gravando.");
                    return false;
                }
                recorder = r;
                recStart = SystemClock.elapsedRealtime();
            }
            runOnUiThread(() -> getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            return true;
        }

        @JavascriptInterface public void stopRecord() { endRecording(true); }

        @JavascriptInterface public void addVoice(String name) {
            Uri u = picked;
            if (u == null) return;
            work(() -> {
                Audio a = Decoder.read(MainActivity.this, u, 120, f -> { }).trim(60);
                if (a.seconds() < 5) throw new IOException("A amostra tem só " + Math.round(a.seconds()) + " s de fala. Use pelo menos 5 segundos.");
                String id = String.valueOf(System.currentTimeMillis());
                a.write(Store.file(MainActivity.this, "voices", id, ".wav"), null);
                Store.put(MainActivity.this, "voices", id, new JSONObject().put("name", name).put("seconds", a.seconds()).put("consent", System.currentTimeMillis()));
                picked = null;
                event("voice", id);
            });
        }

        /** Amostra da mesma voz com uma emocao. */
        @JavascriptInterface public void addMood(String id, String mood) {
            Uri u = picked;
            Mood m = Mood.of(mood);
            if (u == null || m == null) return;
            work(() -> {
                Audio a = Decoder.read(MainActivity.this, u, 120, f -> { }).trim(60);
                if (a.seconds() < 5) throw new IOException("A amostra tem só " + Math.round(a.seconds()) + " s de fala. Use pelo menos 5 segundos.");
                a.write(Store.mood(MainActivity.this, id, m), null);
                picked = null;
                event("mood", mood);
            });
        }

        @JavascriptInterface public void removeMood(String id, String mood) {
            Mood m = Mood.of(mood);
            if (m != null) Store.mood(MainActivity.this, id, m).delete();
        }

        @JavascriptInterface public String list(String kind) { return Store.list(MainActivity.this, kind).toString(); }
        @JavascriptInterface public void remove(String kind, String id) { stopPlay(); Store.remove(MainActivity.this, kind, id); }

        @JavascriptInterface public int downloadMb(boolean text) {
            return (int) Math.ceil(Models.missing(MainActivity.this, text ? Models.SPEAK : Models.SWAP) / 1e6);
        }

        private boolean start(String voice, String text, Uri src, String title, double speed, double strength, boolean preview) {
            stopPlay();
            if (Build.VERSION.SDK_INT >= 33) runOnUiThread(() -> requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2));
            return JobService.start(MainActivity.this, voice, text, src, title, speed, strength, preview);
        }

        @JavascriptInterface public boolean speak(String voice, String text, String title, double speed, double strength, boolean preview) {
            return start(voice, text, null, title, speed, strength, preview);
        }

        @JavascriptInterface public boolean swap(String voice, double speed, boolean preview) {
            Uri u = picked;
            return u != null && start(voice, null, u, pickedName, speed, 1, preview);
        }

        @JavascriptInterface public boolean effect(String id, String fx, boolean preview) {
            stopPlay();
            return JobService.effect(MainActivity.this, id, fx, preview);
        }

        @JavascriptInterface public void cancel() { JobService.cancel = true; }
        @JavascriptInterface public void ack() { JobService.error = ""; JobService.doneId = ""; }

        @JavascriptInterface public String status() throws JSONException {
            return new JSONObject().put("running", JobService.running).put("stage", JobService.stage).put("progress", JobService.progress)
                    .put("error", JobService.error).put("done", JobService.doneId).toString();
        }

        @JavascriptInterface public void play(String kind, String id) {
            stopPlay();
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
            synchronized (MainActivity.this) {
                MediaPlayer p = new MediaPlayer();
                try {
                    p.setDataSource(Store.file(MainActivity.this, kind, id, ".wav").getPath());
                    p.prepare();
                    p.start();
                    player = p;
                } catch (IOException | RuntimeException e) { p.release(); event("error", "Não consegui tocar esse áudio."); }
            }
        }

        @JavascriptInterface public void stop() { stopPlay(); }

        /** Posicao de 0 a 1, ou -1 quando nada toca. Gravando: segundos + 1000. */
        @JavascriptInterface public double tick() {
            synchronized (MainActivity.this) {
                if (recorder != null) return 1000 + (SystemClock.elapsedRealtime() - recStart) / 1000.0;
                try { return player != null && player.isPlaying() ? player.getCurrentPosition() / (double) Math.max(1, player.getDuration()) : -1; }
                catch (IllegalStateException e) { return -1; }
            }
        }

        @JavascriptInterface public void save(String kind, String id) {
            work(() -> {
                JSONObject m = Store.meta(MainActivity.this, kind, id);
                String n = kind.equals("voices") ? "Voz " + m.getString("name") : m.getString("name") + " (voz IA " + m.getString("voice") + ")";
                Store.export(MainActivity.this, Store.file(MainActivity.this, kind, id, ".wav"), n);
                event("saved", n);
            });
        }
    }
}
