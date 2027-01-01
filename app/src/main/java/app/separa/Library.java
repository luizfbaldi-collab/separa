package app.separa;

import android.content.*;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.*;

final class Library {
    static File root(Context c) { return new File(c.getFilesDir(), "songs"); }

    static File dir(Context c, String id) {
        if (!id.matches("[0-9]+")) throw new IllegalArgumentException("id");
        return new File(root(c), id);
    }

    static JSONObject meta(Context c, String id) throws Exception {
        return new JSONObject(new String(Files.readAllBytes(new File(dir(c, id), "meta.json").toPath()), StandardCharsets.UTF_8));
    }

    static JSONArray list(Context c) {
        JSONArray a = new JSONArray();
        String[] ids = root(c).list();
        if (ids == null) return a;
        java.util.Arrays.sort(ids, java.util.Collections.reverseOrder());
        for (String id : ids) try {
            JSONObject m = meta(c, id), o = new JSONObject();
            long bytes = 0;
            File[] fs = dir(c, id).listFiles();
            if (fs != null) for (File f : fs) bytes += f.length();
            JSONArray keys = new JSONArray(), st = m.getJSONArray("stems");
            for (int i = 0; i < st.length(); i++) keys.put(st.getJSONObject(i).getString("key"));
            a.put(o.put("id", id).put("name", m.getString("name")).put("seconds", m.getDouble("seconds")).put("bytes", bytes).put("keys", keys));
        } catch (Exception ignored) { /* pasta incompleta: nao aparece */ }
        return a;
    }

    /** Apaga restos de separacoes interrompidas. */
    static void clean(Context c) {
        File[] ds = root(c).listFiles();
        if (ds != null) for (File d : ds) if (!new File(d, "meta.json").isFile()) delete(d);
    }

    static void delete(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File x : k) delete(x);
        f.delete();
    }

    static String safe(String s) {
        s = s.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").trim();
        if (s.length() > 80) s = s.substring(0, 80).trim();
        return s.isEmpty() ? "Musica" : s;
    }

    interface Body { void write(OutputStream o) throws Exception; }

    /** Salva em Musica/Separa/<nome da musica>/ */
    static void save(Context c, String song, String track, Body body) throws Exception {
        ContentResolver r = c.getContentResolver();
        String s = safe(song);
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, s + " - " + track + ".wav");
        v.put(MediaStore.MediaColumns.MIME_TYPE, "audio/x-wav");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Separa/" + s);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri u = r.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
        if (u == null) throw new IOException("O Android não deixou criar o arquivo.");
        try {
            try (OutputStream o = r.openOutputStream(u)) {
                if (o == null) throw new IOException("O Android não deixou gravar o arquivo.");
                body.write(o);
            }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            r.update(u, v, null, null);
        } catch (Exception e) { r.delete(u, null, null); throw e; }
    }
}
