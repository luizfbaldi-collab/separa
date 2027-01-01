import app.clonavoz.core.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;

public class Pontos {
    public static void main(String[] a) throws Exception {
        List<String> l = Files.readAllLines(Paths.get("pontos.txt"));
        for (String r : new String[]{"a", "b"}) try (Pocket k = new Pocket(new File("p"), Collections.singletonMap(Mood.NORMAL, Audio.read(new File("ref_" + r + ".wav"))))) {
            for (int i = 0; i < l.size(); i++) k.speak(l.get(i), 1, 1, 100 + i / 2, f -> { }).write(new File(String.format("z_%s_%s%02d.wav", a[0], r, i)), null);
        }
        System.out.println("PAUSAS " + a[0] + " pedidas " + Punct.asked + " encontradas " + Punct.found);
    }
}
