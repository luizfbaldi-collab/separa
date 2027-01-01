import app.clonavoz.core.*;
import java.io.File;
import java.nio.file.*;

/** Mede o pico de memoria de cada funcao. */
public class Mem {
    public static void main(String[] a) throws Exception {
        long t0 = System.nanoTime();
        Audio r = Audio.read(new File("ref_b.wav")), o;
        if (a[0].equals("troca")) try (VoiceSwap s = new VoiceSwap(new File("v"))) {
            Audio x = Audio.read(new File("ref_a.wav"));
            float[] l = new float[x.rate * 30];
            for (int i = 0; i < l.length; i++) l[i] = x.x[i % x.x.length];
            o = s.convert(new Audio(l, x.rate), r, f -> { });
        } else try (Pocket p = new Pocket(new File("p"), java.util.Collections.singletonMap(Mood.NORMAL, r))) {
            o = p.speak(new String(Files.readAllBytes(Paths.get("texto.txt")), "UTF-8"), 1, 1, 1, f -> { });
        }
        for (String l : Files.readAllLines(Paths.get("/proc/self/status"))) if (l.startsWith("VmHWM"))
            System.out.printf("MEM %s arena=%s seg=%s %s MB  %.0f s de audio em %.1f s%n", a[0], System.getProperty("arena"), System.getProperty("seg"),
                    Long.parseLong(l.replaceAll("\\D", "")) / 1024, o.seconds(), (System.nanoTime() - t0) / 1e9);
    }
}
