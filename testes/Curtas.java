import app.clonavoz.core.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;

/** Gera frases curtas com cada preparo de texto. */
public class Curtas {
    public static void main(String[] a) throws Exception {
        List<String> l = Files.readAllLines(Paths.get("curtas.txt"));
        for (String r : new String[]{"a", "b"}) try (Pocket k = new Pocket(new File("p"), Collections.singletonMap(Mood.NORMAL, Audio.read(new File("ref_" + r + ".wav"))))) {
            for (int i = 0; i < l.size(); i++) k.speak(l.get(i), 1, 1, 100 + i, f -> { }).write(new File(String.format("k_%s_%s%02d.wav", a[0], r, i)), null);
        }
    }
}
