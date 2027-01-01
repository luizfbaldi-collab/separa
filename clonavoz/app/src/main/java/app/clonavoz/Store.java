package app.clonavoz;

import android.content.*;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import app.clonavoz.core.Mood;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.json.*;

/** Vozes e audios guardados no app: cada item e um <id>.wav com um <id>.json. */
final class Store {
    static File dir(Context c, String kind) {
        if (!kind.equals("voices") && !kind.equals("audios")) throw new IllegalArgumentException("kind");
        File d = new File(c.getFilesDir(), kind);
        d.mkdirs();
        return d;
    }

    static File file(Context c, String kind, String id, String ext) {
        if (kind.equals("preview")) return new File(c.getCacheDir(), "previa.wav");
        if (!id.matches("[0-9]+")) throw new IllegalArgumentException("id");
        return new File(dir(c, kind), id + ext);
    }

    /** Amostra da mesma voz com uma emocao. */
    static File mood(Context c, String id, Mood m) { return file(c, "voices", id, "-" + m.key + ".wav"); }

    static JSONObject meta(Context c, String kind, String id) throws Exception {
        return new JSONObject(new String(Files.readAllBytes(file(c, kind, id, ".json").toPath()), StandardCharsets.UTF_8));
    }

    /** O json e gravado por ultimo: sem ele o item nao existe. */
    static void put(Context c, String kind, String id, JSONObject m) throws Exception {
        Files.write(file(c, kind, id, ".json").toPath(), m.put("id", id).toString().getBytes(StandardCharsets.UTF_8));
    }

    static JSONArray list(Context c, String kind) {
        JSONArray a = new JSONArray();
        String[] n = dir(c, kind).list();
        if (n == null) return a;
        Arrays.sort(n, Collections.reverseOrder());
        for (String f : n) if (f.endsWith(".json")) try {
            String id = f.substring(0, f.length() - 5);
            JSONObject o = meta(c, kind, id);
            if (kind.equals("voices")) {
                JSONArray ms = new JSONArray();
                for (Mood m : Mood.values()) if (mood(c, id, m).isFile()) ms.put(m.key);
                o.put("moods", ms);
            }
            a.put(o);
        } catch (Exception ignored) { }
        return a;
    }

    static void remove(Context c, String kind, String id) {
        file(c, kind, id, ".json").delete();
        file(c, kind, id, ".wav").delete();
        if (kind.equals("voices")) for (Mood m : Mood.values()) mood(c, id, m).delete();
    }

    static String safe(String s) {
        s = s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        if (s.length() > 60) s = s.substring(0, 60).trim();
        return s.isEmpty() ? "Audio" : s;
    }

    /** Copia para Musica/ClonaVoz. */
    static void export(Context c, File src, String name) throws Exception {
        ContentResolver r = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, safe(name) + ".wav");
        v.put(MediaStore.MediaColumns.MIME_TYPE, "audio/x-wav");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/ClonaVoz");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri u = r.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
        if (u == null) throw new IOException("O Android não deixou criar o arquivo.");
        try {
            try (OutputStream o = r.openOutputStream(u)) {
                if (o == null) throw new IOException("O Android não deixou gravar o arquivo.");
                Files.copy(src.toPath(), o);
            }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            r.update(u, v, null, null);
        } catch (Exception e) { r.delete(u, null, null); throw e; }
    }
}
