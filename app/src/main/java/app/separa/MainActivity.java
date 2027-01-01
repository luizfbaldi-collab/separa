package app.separa;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.WindowManager;
import android.webkit.*;
import app.separa.core.*;
import java.io.*;
import java.nio.file.Files;
import java.util.concurrent.*;
import org.json.*;

public final class MainActivity extends Activity {
    private static final String PAGE = "file:///android_asset/index.html";
    private WebView web;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile Uri picked;
    private volatile String pickedName = "";
    private volatile Player player;
    private volatile JSONObject song;
    private volatile File songDir;
    private AudioManager audio;
    private AudioFocusRequest focus;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!SepService.running) {
            if (SepService.marker(this).delete())
                SepService.error = "A última separação foi interrompida pelo Android, quase sempre por falta de memória. Feche outros apps e tente de novo.";
            Library.clean(this);
        }
        audio = getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setOnAudioFocusChangeListener(f -> { if (f < 0) pause(); }).build();
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        web = new WebView(this);
        web.setBackgroundColor(0xFF15181C);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setTextZoom(100);
        s.setAllowContentAccess(false);
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return true; }
            @Override public void onPageFinished(WebView v, String u) { if (picked != null) announce(); }
        });
        web.loadUrl(PAGE);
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
        pickedName = "Música";
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null)
                pickedName = c.getString(0).replaceAll("\\.[A-Za-z0-9]{2,5}$", "");
        } catch (RuntimeException ignored) { }
        announce();
    }

    private void announce() { event("picked", pickedName); }

    private void event(String type, String value) {
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript("window.onNative&&onNative(" + JSONObject.quote(type) + "," + JSONObject.quote(value) + ")", null); });
    }

    private void pause() { Player p = player; if (p != null) p.pause(); awake(false); }

    private void awake(boolean on) {
        runOnUiThread(() -> {
            if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    private synchronized void closePlayer() {
        Player p = player;
        player = null;
        if (p != null) try { p.close(); } catch (IOException ignored) { }
        awake(false);
    }

    @Override protected void onStop() { super.onStop(); pause(); }

    @Override protected void onDestroy() {
        closePlayer();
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

    private File[] files(JSONObject m, File dir) throws JSONException {
        JSONArray st = m.getJSONArray("stems");
        File[] f = new File[st.length()];
        for (int i = 0; i < f.length; i++) f[i] = new File(dir, st.getJSONObject(i).getString("key") + ".wav");
        return f;
    }

    private void saving(Callable<String> job) {
        io.execute(() -> {
            try { event("saved", job.call()); }
            catch (Exception e) { event("saveError", e.getMessage() == null ? e.toString() : e.getMessage()); }
        });
    }

    /** Chamado pela tela (assets/index.html), que e a unica pagina carregada. */
    private final class Bridge {
        @JavascriptInterface public void pick() {
            runOnUiThread(() -> {
                try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), 1); }
                catch (ActivityNotFoundException e) { event("saveError", "Este celular não tem um seletor de arquivos."); }
            });
        }

        @JavascriptInterface public int downloadMb(String mode, boolean six) {
            int mb = 0;
            for (Models m : SepService.needed(mode, six)) if (!m.ready(MainActivity.this)) mb += m.mb;
            return mb;
        }

        @JavascriptInterface public boolean start(String mode, boolean six) {
            Uri u = picked;
            if (u == null) return false;
            closePlayer();
            if (Build.VERSION.SDK_INT >= 33) runOnUiThread(() -> requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 2));
            return SepService.start(MainActivity.this, u, pickedName, mode, six);
        }

        @JavascriptInterface public void cancel() { SepService.cancel = true; }

        @JavascriptInterface public String status() throws JSONException {
            return new JSONObject().put("running", SepService.running).put("stage", SepService.stage).put("progress", SepService.progress)
                    .put("eta", SepService.eta).put("error", SepService.error).put("done", SepService.doneId).toString();
        }

        @JavascriptInterface public void ack() { SepService.error = ""; SepService.doneId = ""; }
        @JavascriptInterface public String library() { return Library.list(MainActivity.this).toString(); }
        @JavascriptInterface public void remove(String id) { closePlayer(); Library.delete(Library.dir(MainActivity.this, id)); }

        @JavascriptInterface public String open(String id) {
            closePlayer();
            try {
                JSONObject m = Library.meta(MainActivity.this, id);
                File d = Library.dir(MainActivity.this, id);
                player = new Player(new Mixer(files(m, d)));
                song = m;
                songDir = d;
                return m.toString();
            } catch (Exception e) { return ""; }
        }

        @JavascriptInterface public void close() { closePlayer(); }

        @JavascriptInterface public void play() {
            Player p = player;
            if (p == null) return;
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
            p.play();
            awake(true);
        }

        @JavascriptInterface public void pause() { MainActivity.this.pause(); }
        @JavascriptInterface public void seek(double sec) { Player p = player; if (p != null) p.seek((long) (sec * WavWriter.RATE)); }
        @JavascriptInterface public void gain(int i, float g) { Player p = player; if (p != null) p.mixer.gain(i, g); }
        @JavascriptInterface public void mute(int i, boolean v) { Player p = player; if (p != null) p.mixer.mute(i, v); }
        @JavascriptInterface public void solo(int i, boolean v) { Player p = player; if (p != null) p.mixer.solo(i, v); }
        @JavascriptInterface public void tempo(float v) { Player p = player; if (p != null) p.tempo(v); }
        @JavascriptInterface public void pitch(int v) { Player p = player; if (p != null) p.pitch(v); }
        @JavascriptInterface public void loop(double a, double b) {
            Player p = player;
            if (p != null) p.loop((long) (a * WavWriter.RATE), (long) (b * WavWriter.RATE));
        }

        @JavascriptInterface public String tick() throws JSONException {
            Player p = player;
            if (p == null) return "";
            JSONArray l = new JSONArray();
            for (float v : p.mixer.levels()) l.put(Math.round(v * 100));
            return new JSONObject().put("pos", p.position() / (double) WavWriter.RATE).put("playing", p.playing()).put("levels", l).toString();
        }

        /** tracks: [{"i":0,"name":"Voz"}, ...] */
        @JavascriptInterface public void saveTracks(String tracks) {
            JSONObject m = song;
            File d = songDir;
            if (m == null) return;
            saving(() -> {
                JSONArray a = new JSONArray(tracks);
                File[] f = files(m, d);
                for (int k = 0; k < a.length(); k++) {
                    JSONObject t = a.getJSONObject(k);
                    event("saving", t.getString("name"));
                    Library.save(MainActivity.this, m.getString("name"), Library.safe(t.getString("name")),
                            o -> Files.copy(f[t.getInt("i")].toPath(), o));
                }
                return a.length() == 1 ? a.getJSONObject(0).getString("name") : a.length() + " faixas";
            });
        }

        @JavascriptInterface public void saveMix() {
            Player p = player;
            JSONObject m = song;
            File d = songDir;
            if (p == null || m == null) return;
            saving(() -> {
                event("saving", "Minha mixagem");
                try (Mixer x = p.mixer.copyFor(files(m, d))) {
                    Library.save(MainActivity.this, m.getString("name"), "Minha mixagem", o -> {
                        o.write(WavWriter.header(x.frames));
                        float[][] b = new float[2][4096];
                        byte[] out = new byte[4096 * 4];
                        for (long pos = 0; pos < x.frames; pos += 4096) {
                            int n = (int) Math.min(4096, x.frames - pos);
                            x.render(pos, b, n);
                            for (int i = 0, q = 0; i < n; i++) for (int c = 0; c < 2; c++) {
                                int v = (int) (b[c][i] * 32767);
                                out[q++] = (byte) v; out[q++] = (byte) (v >> 8);
                            }
                            o.write(out, 0, n * 4);
                        }
                    });
                }
                return "Minha mixagem";
            });
        }
    }
}
