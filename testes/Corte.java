import app.clonavoz.core.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;

public class Corte {
    public static void main(String[] a) throws Exception {
        List<String> l = Files.readAllLines(Paths.get("corte.txt"));
        try (VoiceSwap s = Boolean.getBoolean("swap") ? new VoiceSwap(new File("v")) : null) {
            for (String r : new String[]{"a", "b"}) {
                Audio ref = Audio.read(new File("ref_" + r + ".wav"));
                try (Pocket k = new Pocket(new File("p"), Collections.singletonMap(Mood.NORMAL, ref))) {
                    for (int i = 0; i < l.size(); i++) for (int t = 0; t < 4; t++) {
                        Audio o = k.speak(l.get(i), 1, 1, 1000 * i + t, f -> { });
                        if (s != null) o = Effects.clean(s.convert(o, ref, f -> { }));
                        o.write(new File(String.format("w_%s%02d%d.wav", r, i, t)), null);
                    }
                }
            }
        }
    }
}
