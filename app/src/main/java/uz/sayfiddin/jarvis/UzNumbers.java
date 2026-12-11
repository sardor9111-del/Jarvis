package uz.sayfiddin.jarvis;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** O'zbekcha son so'zlarini raqamga aylantirish: "yetti ottiz" → [7, 30], "yigirma besh" → [25]. */
public final class UzNumbers {
    private UzNumbers() {}

    private static final Map<String, Integer> UNITS = new LinkedHashMap<>();
    private static final Map<String, Integer> TENS = new LinkedHashMap<>();

    static {
        UNITS.put("nol", 0); UNITS.put("bir", 1); UNITS.put("ikki", 2); UNITS.put("uch", 3);
        UNITS.put("tort", 4); UNITS.put("besh", 5); UNITS.put("olti", 6); UNITS.put("yetti", 7);
        UNITS.put("sakkiz", 8); UNITS.put("toqqiz", 9);
        TENS.put("on", 10); TENS.put("yigirma", 20); TENS.put("ottiz", 30); TENS.put("qirq", 40);
        TENS.put("ellik", 50); TENS.put("oltmish", 60); TENS.put("yetmish", 70);
        TENS.put("sakson", 80); TENS.put("toqson", 90);
    }

    private static final String[] SUFFIXES = {
            "gacha", "dagi", "inchi", "nchi", "tadan", "dan", "ning", "ta", "da", "ga", "ni", "ka", "si", "i"
    };

    /** Bitta so'zni songa: "yettida" → 7, "ottizga" → 30, "12" → 12; son bo'lmasa null. */
    static Integer word(String w) {
        try {
            if (w.matches("\\d{1,6}")) return Integer.parseInt(w);
            if (w.matches("\\d{1,6}[a-z]+")) return Integer.parseInt(w.replaceAll("[a-z]+", ""));
        } catch (NumberFormatException e) {
            return null;
        }
        Integer v = lookup(w);
        if (v != null) return v;
        for (String s : SUFFIXES) {
            if (w.endsWith(s) && w.length() > s.length()) {
                v = lookup(w.substring(0, w.length() - s.length()));
                if (v != null) return v;
            }
        }
        return null;
    }

    private static Integer lookup(String w) {
        if (UNITS.containsKey(w)) return UNITS.get(w);
        if (TENS.containsKey(w)) return TENS.get(w);
        if (w.equals("yuz")) return 100;
        return null;
    }

    /** Matndagi barcha sonlar ketma-ket: o'nliklar keyingi birlik bilan qo'shiladi. */
    public static List<Integer> parse(List<String> tokens) {
        List<Integer> out = new ArrayList<>();
        Integer acc = null;
        for (String t : tokens) {
            Integer v = word(t);
            if (v == null) {
                if (acc != null) { out.add(acc); acc = null; }
                continue;
            }
            if (acc == null) {
                acc = v;
            } else if (v == 100) {
                acc = acc * 100;
            } else if (acc >= 10 && acc % 10 == 0 && v < 10) {
                acc += v; // "yigirma" + "besh"
                out.add(acc); acc = null;
            } else if (acc >= 100 && v < 100) {
                acc += v;
            } else {
                out.add(acc); acc = v;
            }
        }
        if (acc != null) out.add(acc);
        return out;
    }

    private static final String[] U_W = {"nol", "bir", "ikki", "uch", "to'rt", "besh", "olti", "yetti", "sakkiz", "to'qqiz"};
    private static final String[] T_W = {"", "o'n", "yigirma", "o'ttiz", "qirq", "ellik", "oltmish", "yetmish", "sakson", "to'qson"};

    /** Ovozli javob uchun: 45 → "qirq besh". 0..999999 */
    public static String toWords(int n) {
        if (n < 0) return "minus " + toWords(-n);
        if (n < 10) return U_W[n];
        StringBuilder sb = new StringBuilder();
        if (n >= 1000) { sb.append(n / 1000 == 1 ? "" : toWords(n / 1000) + " ").append("ming "); n %= 1000; }
        if (n >= 100) { sb.append(n / 100 == 1 ? "" : U_W[n / 100] + " ").append("yuz "); n %= 100; }
        if (n >= 10) { sb.append(T_W[n / 10]).append(' '); n %= 10; }
        if (n > 0) sb.append(U_W[n]);
        return sb.toString().trim();
    }
}
