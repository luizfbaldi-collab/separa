import app.clonavoz.core.*;
import java.io.File;
import java.nio.file.*;

/** Roda o nucleo do Clona Voz com os modelos reais. */
public class Voz {
    public static void main(String[] a) throws Exception {
        File p = new File("p"), v = new File("v");
        Tokenizer t = new Tokenizer(new File(p, "tokenizer.model"));
        for (String l : Files.readAllLines(Paths.get("frases.txt"))) {
            StringBuilder b = new StringBuilder();
            for (long i : t.encode(l)) b.append(i).append(' ');
            System.out.println("TOK " + b.toString().trim());
        }
        for (String s : new String[]{"Custa R$ 1.250,50 às 10h30.", "São 21 pessoas, 50% do total — 3,5 por sala.", "Em 1999, o 1º lugar fez 100 pontos!", "R$ 0,99 e R$ 2.000.000"})
            System.out.println("LIMPO " + TextPrep.clean(s));
        String texto = new String(Files.readAllBytes(Paths.get("texto.txt")), "UTF-8").trim();
        for (String r : new String[]{"a", "b"}) {
            try (Pocket k = new Pocket(p, java.util.Collections.singletonMap(Mood.NORMAL, Audio.read(new File("ref_" + r + ".wav"))))) {
                long t0 = System.nanoTime();
                Audio o = k.speak(texto, 1, 1, 1, f -> { });
                System.out.printf("TTS %s: %.1f s de audio em %.1f s%n", r, o.seconds(), (System.nanoTime() - t0) / 1e9);
                o.write(new File("tts_" + r + ".wav"), "Voz sintetica gerada por IA (Clona Voz)");
                String[] curtas = {"Oi!", "Bom dia!", "Prévia rápida.", "Tudo bem?", "Não, obrigado.", "Que notícia boa!", "Pode entrar.", "Até amanhã.", "Feliz aniversário!", "Onde você está?"};
                for (int i = 0; i < curtas.length; i++) {
                    Audio q = k.speak(curtas[i], 1, 1, 5 + i, f -> { });
                    System.out.printf("CURTA %s %s %.2f s%n", r, curtas[i], q.seconds());
                    q.write(new File("curta_" + r + (char) (97 + i) + ".wav"), null);
                }
                if (r.equals("b")) for (Mood m : Mood.values())
                    k.speak("[" + m.key + "] " + texto, 1, 1, 1, f -> { }).write(new File("emo_" + m.key + ".wav"), null);
                if (r.equals("b")) for (double q : new double[]{0.7, 1.5}) Effects.speed(o, q).write(new File("vel_" + q + ".wav"), null);
            }
        }
        for (int i = 0; i < 4; i++) {
            Audio o = Audio.read(new File("tts_b.wav"));
            float[][] y = Effects.loud(i == 3 ? Space.apply(o, 0, 0, 0.5, 0.3, 0.35) : Space.apply(o, 0.5, i, 0, 0.3, 0), o.rate);
            Audio.write(new File("emo_fx" + new String[]{"Sala", "Salao", "Igreja", "Eco"}[i] + ".wav"), y, o.rate, null);
        }
        for (String n : new String[]{"tts_a", "tts_b", "emo_triste", "emo_bravo"}) {
            Audio o = Audio.read(new File(n + ".wav"));
            float k = 0;
            for (float q : o.x) k = Math.max(k, Math.abs(q));
            System.out.printf("NORMAL %s %.1f LUFS, pico %.2f%n", n, Effects.lufs(o), k);
        }
        for (int d : new int[]{-12, 0, 3, 6, 10}) {
            Audio o = Audio.read(new File("tts_b.wav"));
            Audio y = new Audio(Effects.loud(new float[][]{o.x}, o.rate, Effects.TARGET + d)[0], o.rate);
            System.out.printf("NORMAL volume %d dB -> %.1f LUFS%n", d, Effects.lufs(y));
            y.write(new File("emo_vol" + (d < 0 ? "m" : "") + Math.abs(d) + ".wav"), null);
        }
        for (String n : new String[]{"ref_a", "ref_b"}) {
            Audio o = Audio.read(new File(n + ".wav"));
            double b = Pace.of(o);
            System.out.printf("RITMO %s %.2f silabas/s; esticado 0.7 -> %.2f (ideal %.2f), 1.3 -> %.2f (ideal %.2f)%n", n, b, Pace.of(Effects.speed(o, .7)), b * .7, Pace.of(Effects.speed(o, 1.3)), b * 1.3);
        }
        for (String n : new String[]{"tts_a", "tts_b", "emo_normal", "emo_triste", "emo_animado"}) System.out.printf("RITMO %s %.2f silabas/s%n", n, Pace.of(Audio.read(new File(n + ".wav"))));
        try (VoiceSwap s = new VoiceSwap(v)) {
            long t0 = System.nanoTime();
            Audio o = s.convert(Audio.read(new File("tts_a.wav")), Audio.read(new File("ref_b.wav")), f -> { });
            o = Effects.clean(o);
            System.out.printf("NORMAL troca %.1f LUFS%n", Effects.lufs(o));
            System.out.printf("TROCA: %.1f s de audio em %.1f s%n", o.seconds(), (System.nanoTime() - t0) / 1e9);
            o.write(new File("vc_ab.wav"), null);
        }
    }
}
