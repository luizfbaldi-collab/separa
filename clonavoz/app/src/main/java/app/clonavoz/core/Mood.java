package app.clonavoz.core;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** Emocoes: ritmo, tom, forca, variacao do modelo e pausa depois da frase. */
public enum Mood {
    NORMAL("normal", 1, 1, 1, 0.7f, 0.10f, "neutro|neutra"),
    ALEGRE("alegre", 1.07f, 1.09f, 1.05f, 0.8f, 0.08f, "feliz|contente"),
    ANIMADO("animado", 1.15f, 1.11f, 1.15f, 0.85f, 0.05f, "animada|empolgado|empolgada"),
    TRISTE("triste", 0.85f, 0.92f, 0.8f, 0.6f, 0.35f, "tristeza|chateado|chateada"),
    CALMO("calmo", 0.9f, 0.96f, 0.9f, 0.55f, 0.28f, "calma|tranquilo|tranquila"),
    BRAVO("bravo", 1.08f, 1.02f, 1.4f, 0.85f, 0.08f, "brava|irritado|irritada|nervoso|nervosa|raiva"),
    SERIO("serio", 0.95f, 0.92f, 1, 0.5f, 0.18f, "seria|firme");

    public final String key;
    final float speed, pitch, gain, temp, pause;
    private final String names;

    Mood(String key, float speed, float pitch, float gain, float temp, float pause, String also) {
        this.key = key; this.speed = speed; this.pitch = pitch; this.gain = gain; this.temp = temp; this.pause = pause;
        names = key + "|" + also;
    }

    public static Mood of(String s) {
        s = Normalizer.normalize(s.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        for (Mood m : values()) if (Arrays.asList(m.names.split("\\|")).contains(s)) return m;
        return null;
    }

    public static final class Part {
        public final Mood mood;
        public final String text;
        public boolean lineEnd;
        Part(Mood mood, String text) { this.mood = mood; this.text = text; }
    }

    private static final Pattern TAG = Pattern.compile("\\[\\s*(\\p{L}+)\\s*]|\\(\\s*(\\p{L}+)\\s*\\)|(?:^|(?<=[.!?]\\s))\\s*[\"“]?(\\p{L}+)[\"”]?\\s*:");

    /** "[alegre] Oi!" vale ate a proxima marca ou ate o fim da linha. */
    public static List<Part> split(String text) {
        List<Part> out = new ArrayList<>();
        for (String line : text.split("[\\r\\n]+")) {
            Mood cur = NORMAL;
            int at = 0;
            Matcher m = TAG.matcher(line);
            while (m.find()) {
                Mood n = of(m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3));
                if (n == null) continue;
                add(out, cur, line.substring(at, m.start()));
                cur = n;
                at = m.end();
            }
            add(out, cur, line.substring(at));
            if (!out.isEmpty()) out.get(out.size() - 1).lineEnd = true;
        }
        return out;
    }

    private static void add(List<Part> out, Mood m, String s) {
        s = s.trim();
        if (Pattern.compile("[\\p{L}\\d]").matcher(s).find()) out.add(new Part(m, s));
    }
}
