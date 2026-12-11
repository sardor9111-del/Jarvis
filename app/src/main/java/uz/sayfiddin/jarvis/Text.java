package uz.sayfiddin.jarvis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Matnni solishtirish uchun tayyorlash: kichik harf, kirill→lotin, apostroflarsiz. */
public final class Text {
    private Text() {}

    private static final String[][] CYR = {
            {"ё", "yo"}, {"ю", "yu"}, {"я", "ya"}, {"ш", "sh"}, {"щ", "sh"}, {"ч", "ch"},
            {"ц", "ts"}, {"ў", "o"}, {"ғ", "g"}, {"қ", "q"}, {"ҳ", "h"}, {"ж", "j"},
            {"а", "a"}, {"б", "b"}, {"в", "v"}, {"г", "g"}, {"д", "d"}, {"е", "e"},
            {"з", "z"}, {"и", "i"}, {"й", "y"}, {"к", "k"}, {"л", "l"}, {"м", "m"},
            {"н", "n"}, {"о", "o"}, {"п", "p"}, {"р", "r"}, {"с", "s"}, {"т", "t"},
            {"у", "u"}, {"ф", "f"}, {"х", "x"}, {"ъ", ""}, {"ы", "i"}, {"ь", ""},
            {"э", "e"}
    };

    /** "Vahob Tog‘am" → "vahob togam";  "Ваҳоб тоғам" → "vahob togam". */
    public static String norm(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.ROOT);
        // O'zbek kirill yozuvida "е" so'z boshida va unlidan keyin "ye" o'qiladi: "етти" → "yetti"
        t = t.replaceAll("(^|[^\\p{L}]|[аеёиоуэюяўы])е", "$1ye");
        for (String[] p : CYR) t = t.replace(p[0], p[1]);
        // barcha apostrof turlarini olib tashlaymiz: o' g' o‘ oʻ ’ `  ́
        t = t.replaceAll("['‘’ʻʼ`́]", "");
        t = t.replaceAll("[^a-z0-9 ]", " ");
        return t.replaceAll("\\s+", " ").trim();
    }

    public static List<String> tokens(String normalized) {
        if (normalized == null || normalized.isEmpty()) return new ArrayList<>();
        return new ArrayList<>(Arrays.asList(normalized.split(" ")));
    }

    public static int lev(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + c);
            }
            int[] tmp = prev; prev = cur; cur = tmp;
        }
        return prev[b.length()];
    }

    /** 0..1 o'xshashlik. */
    public static double sim(String a, String b) {
        if (a.isEmpty() && b.isEmpty()) return 1;
        int m = Math.max(a.length(), b.length());
        return 1.0 - (double) lev(a, b) / m;
    }

    /** So'zni qo'shimchalarsiz qilish: "togamga" → "togam", "telegramni" → "telegram". */
    public static String stripSuffix(String w) {
        String[] suf = {"gacha", "dagi", "ning", "lari", "larga", "larni", "ga", "ka", "qa", "ni", "da", "dan", "ta"};
        for (String s : suf) {
            if (w.length() > s.length() + 2 && w.endsWith(s)) return w.substring(0, w.length() - s.length());
        }
        return w;
    }

    /**
     * So'rov (masalan "vahob togam") kontakt nomiga (masalan "vahob togam") qanchalik mos.
     * Har bir so'rov so'zi uchun nomdagi eng yaqin so'z olinadi.
     */
    public static double nameScore(String query, String name) {
        List<String> q = tokens(query), n = tokens(name);
        if (q.isEmpty() || n.isEmpty()) return 0;
        if (name.equals(query)) return 1.0;
        double sum = 0;
        for (String qw : q) {
            String qs = stripSuffix(qw);
            double best = 0;
            for (String nw : n) {
                double s = Math.max(sim(qw, nw), sim(qs, nw));
                if (nw.length() >= 3 && (qw.startsWith(nw) || nw.startsWith(qs))) s = Math.max(s, 0.85);
                best = Math.max(best, s);
            }
            sum += best;
        }
        double score = sum / q.size();
        // nomdagi so'zlar ko'p bo'lsa ozgina jarima
        if (n.size() > q.size()) score -= 0.03 * (n.size() - q.size());
        return score;
    }

    /** Lotin o'zbekchani rus harflariga o'giradi — ruscha ovoz o'zbekcha gapni shunday to'g'riroq o'qiydi. */
    public static String toCyrillic(String s) {
        if (s == null) return "";
        String t = s.replace('\u2019', '\'').replace('\u02BB', '\'').replace('\u02BC', '\'').replace('`', '\'').replace('\u2018', '\'');
        String[][] multi = {
                {"o'", "у"}, {"O'", "У"}, {"g'", "г"}, {"G'", "Г"}, {"sh", "ш"}, {"Sh", "Ш"}, {"SH", "Ш"},
                {"ch", "ч"}, {"Ch", "Ч"}, {"CH", "Ч"}, {"ya", "я"}, {"Ya", "Я"}, {"yo", "ё"}, {"Yo", "Ё"},
                {"yu", "ю"}, {"Yu", "Ю"}, {"ye", "е"}, {"Ye", "Е"}, {"ng", "нг"}};
        for (String[] m : multi) t = t.replace(m[0], m[1]);
        String lat = "abdefghijklmnopqrstuvxyzABDEFGHIJKLMNOPQRSTUVXYZ";
        String cyr = "абдэфгхижклмнопкрстувхйзАБДЭФГХИЖКЛМНОПКРСТУВХЙЗ";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            int k = lat.indexOf(c);
            if (k < 0) { sb.append(c == '\'' ? 'ъ' : c); continue; }
            char out = cyr.charAt(k);
            // «e» so'z ichida «е», so'z boshida «э»
            if ((c == 'e' || c == 'E') && i > 0 && Character.isLetter(t.charAt(i - 1))) out = c == 'e' ? 'е' : 'Е';
            sb.append(out);
        }
        return sb.toString();
    }
}
