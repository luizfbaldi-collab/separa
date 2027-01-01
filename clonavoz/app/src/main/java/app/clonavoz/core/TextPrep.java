package app.clonavoz.core;

import java.util.*;
import java.util.regex.*;

/** Deixa o texto do jeito que o modelo foi treinado: numeros por extenso e frases curtas. */
public final class TextPrep {
    private static final String[] U = {"zero", "um", "dois", "três", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez", "onze", "doze", "treze",
            "quatorze", "quinze", "dezesseis", "dezessete", "dezoito", "dezenove"};
    private static final String[] D = {"", "", "vinte", "trinta", "quarenta", "cinquenta", "sessenta", "setenta", "oitenta", "noventa"};
    private static final String[] C = {"", "cento", "duzentos", "trezentos", "quatrocentos", "quinhentos", "seiscentos", "setecentos", "oitocentos", "novecentos"};

    public static String number(long n) {
        if (n < 20) return U[(int) n];
        if (n < 100) return D[(int) n / 10] + (n % 10 > 0 ? " e " + U[(int) n % 10] : "");
        if (n == 100) return "cem";
        if (n < 1000) return C[(int) n / 100] + (n % 100 > 0 ? " e " + number(n % 100) : "");
        if (n < 1000000) return (n < 2000 ? "mil" : number(n / 1000) + " mil") + tail(n % 1000);
        if (n < 1000000000) return (n < 2000000 ? "um milhão" : number(n / 1000000) + " milhões") + tail(n % 1000000);
        if (n < 1000000000000L) return (n < 2000000000L ? "um bilhão" : number(n / 1000000000) + " bilhões") + tail(n % 1000000000);
        return digits(Long.toString(n));
    }

    private static String tail(long r) {
        if (r == 0) return "";
        return (r < 100 || (r < 1000 && r % 100 == 0) ? " e " : " ") + number(r);
    }

    private static String digits(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) b.append(b.length() > 0 ? " " : "").append(U[c - '0']);
        return b.toString();
    }

    /** Aceita "1.234", "12,5" e "007". */
    private static String spoken(String s) {
        String[] p = s.split(",", 2);
        String i = p[0].replace(".", "");
        String r = i.length() > 12 || (i.length() > 1 && i.charAt(0) == '0') ? digits(i) : number(Long.parseLong(i));
        if (p.length < 2) return r;
        return r + " vírgula " + (p[1].charAt(0) == '0' || p[1].length() > 3 ? digits(p[1]) : number(Long.parseLong(p[1])));
    }

    private interface Rep { String of(Matcher m); }

    private static String sub(String s, String re, Rep f) {
        Matcher m = Pattern.compile(re, Pattern.CASE_INSENSITIVE).matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) m.appendReplacement(b, Matcher.quoteReplacement(f.of(m)));
        return m.appendTail(b).toString();
    }

    private static final String N = "(\\d{1,3}(?:\\.\\d{3})+|\\d+)";

    public static String clean(String s) {
        s = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC);
        s = s.replaceAll("[“”\"«»*_#`]", "").replaceAll("[‘’]", "'").replace("…", "...").replaceAll("\\s*[—–]\\s*", ", ");
        s = sub(s, "R\\$\\s*" + N + "(?:,(\\d{2}))?(?!\\d)", m -> {
            long r = Long.parseLong(m.group(1).replace(".", "")), c = m.group(2) == null ? 0 : Long.parseLong(m.group(2));
            String a = r == 0 && c > 0 ? "" : spoken(m.group(1)) + (r == 1 ? " real" : r >= 1000000 && r % 1000000 == 0 ? " de reais" : " reais");
            String b = c == 0 ? "" : number(c) + (c == 1 ? " centavo" : " centavos");
            return a + (a.isEmpty() || b.isEmpty() ? "" : " e ") + b;
        });
        s = sub(s, "\\b([01]?\\d|2[0-3])(?:h|:)([0-5]\\d)\\b", m -> hour(m.group(1)) + (m.group(2).equals("00") ? "" : " e " + number(Long.parseLong(m.group(2)))));
        s = sub(s, "\\b([01]?\\d|2[0-3])h\\b", m -> hour(m.group(1)));
        s = sub(s, N + "(,\\d+)?\\s*%", m -> spoken(m.group(1) + (m.group(2) == null ? "" : m.group(2))) + " por cento");
        s = sub(s, "\\b(\\d{1,2})[ºo°](?![a-zà-ú])", m -> m.group(1).equals("1") ? "primeiro" : number(Long.parseLong(m.group(1))));
        // "2 casas" vira "duas casas"; "2 dias" continua "dois dias"
        s = sub(s, "\\b" + N + "(?=\\s+(?!(?:dias?|mapas?|problemas?|sistemas?|temas?|programas?|gramas?|quilogramas?|planetas?|cinemas?)\\b)\\p{L}+as?\\b)",
                m -> spoken(m.group(1)).replaceAll("\\bum$", "uma").replaceAll("\\bdois$", "duas").replaceAll("entos\\b", "entas"));
        s = sub(s, N + "(,\\d+)?", m -> spoken(m.group(1) + (m.group(2) == null ? "" : m.group(2))));
        s = s.replace("&", " e ").replace("%", " por cento").replace("@", " arroba ").replace("+", " mais ").replace("=", " igual a ");
        s = s.replaceAll("[^\\p{L}\\p{M}\\s.,;:!?'()/-]", " ").replaceAll("[()/]", ", ");
        return s.replaceAll("\\s+", " ").replaceAll("\\s+([.,;:!?])", "$1").replaceAll(",(\\s*,)+", ",").replaceAll(",\\s*([.!?])", "$1").trim();
    }

    private static String hour(String h) {
        int v = Integer.parseInt(h);
        return v == 1 ? "uma hora" : v == 2 ? "duas horas" : v == 21 ? "vinte e uma horas" : v == 22 ? "vinte e duas horas" : number(v) + " horas";
    }

    public static List<String> chunks(String text, Tokenizer t, int max) {
        List<String> parts = new ArrayList<>();
        for (String s : text.split("(?<=[.!?])\\s+")) fit(s, t, max, 0, parts);
        // cada frase sai separada, para ter a entonacao do seu sinal; as curtas se juntam a uma do mesmo tipo
        List<String> out = new ArrayList<>();
        String cur = "";
        for (String p : parts) {
            String j = cur.isEmpty() ? p : cur + " " + p;
            if (Boolean.getBoolean("pack") && !cur.isEmpty() && t.encode(j).length <= max - 2) { cur = j; continue; }
            boolean small = words(cur) <= 4 || words(p) <= 4, same = !cur.isEmpty() && (kind(cur) == kind(p) || words(cur) <= 2);
            if (!cur.isEmpty() && !(small && same && t.encode(j).length <= max - 2)) { out.add(finish(cur)); cur = p; } else cur = j;
        }
        if (!cur.trim().isEmpty()) out.add(finish(cur));
        return out;
    }

    private static int words(String s) { return s.isEmpty() ? 0 : s.split(" ").length; }

    private static char kind(String s) {
        char c = s.charAt(s.length() - 1);
        return c == '?' || c == '!' ? c : '.';
    }

    private static void fit(String s, Tokenizer t, int max, int level, List<String> out) {
        s = s.trim();
        if (s.isEmpty() || !Pattern.compile("\\p{L}").matcher(s).find()) return;
        if (t.encode(s).length <= max - 2) { out.add(s); return; }
        if (level == 0) {
            for (String p : s.split("(?<=[,;:])\\s+")) fit(p, t, max, 1, out);
            return;
        }
        String cur = "";
        for (String w : s.split(" ")) {
            String j = cur.isEmpty() ? w : cur + " " + w;
            if (!cur.isEmpty() && t.encode(j).length > max - 2) { out.add(cur); cur = w; } else cur = j;
        }
        if (!cur.isEmpty()) out.add(cur);
    }

    private static String finish(String s) {
        s = s.trim();
        s = s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
        if (",;:".indexOf(s.charAt(s.length() - 1)) >= 0) s = s.substring(0, s.length() - 1);
        return Character.isLetterOrDigit(s.charAt(s.length() - 1)) ? s + "." : s;
    }
}
