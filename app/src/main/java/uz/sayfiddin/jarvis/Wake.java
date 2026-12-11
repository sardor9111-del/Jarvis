package uz.sayfiddin.jarvis;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Chaqiruv so'zini topish va «ha / yo'q» javoblarini tanish. Android'ga bog'liq emas, shuning uchun test qilinadi. */
public final class Wake {
    private Wake() {}

    public static final String DEFAULT = "hey jarvis, jarvis";

    /**
     * Chaqiruv so'zi tugagan token indeksi yoki -1.
     * «jar vis» kabi bo'linib eshitilsa ham, «jarvisga» kabi qo'shimcha bilan eshitilsa ham topadi.
     */
    public static int end(List<String> tok, String wakesCsv) {
        for (String wake : list(wakesCsv)) {
            String ph = phon(wake);
            double need = wake.length() <= 5 ? 0.8 : 0.72;
            double needPh = ph.length() <= 6 ? 0.8 : 0.72;
            for (int i = 0; i < tok.size(); i++) {
                StringBuilder sb = new StringBuilder();
                for (int j = i; j < Math.min(tok.size(), i + 3); j++) {
                    sb.append(tok.get(j));
                    String cand = sb.toString();
                    if (cand.length() + 2 >= wake.length()) {
                        if (Text.sim(cand, wake) >= need || Text.sim(Text.stripSuffix(cand), wake) >= need) return j;
                        String cp = phon(cand);
                        if (cp.length() + 1 >= ph.length()
                                && (Text.sim(cp, ph) >= needPh || Text.sim(phon(Text.stripSuffix(cand)), ph) >= needPh)) return j;
                    }
                    if (cand.length() > wake.length() + 3) break;
                }
            }
        }
        return -1;
    }

    /**
     * Foydalanuvchi so'zlari (vergul, nuqtali vergul, «/» yoki yangi qator bilan) va doim standart so'zlar.
     * Uzunroq so'z birinchi tekshiriladi: «hey jarvis» «jarvis»dan oldin.
     */
    public static List<String> list(String csv) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        String all = (csv == null ? "" : csv) + "," + DEFAULT;
        for (String w : all.split("[,;/|\\n]+|\\s+yoki\\s+")) {
            String n = Text.norm(w).replace(" ", "");
            if (n.length() >= 3) out.add(n);
        }
        List<String> l = new java.util.ArrayList<>(out);
        l.sort((a, b) -> b.length() - a.length());
        return l;
    }

    /** Talaffuzga yaqin shakl: «jarvis», «jarbis», «charvis», «djarviz», «hay jarvis», «ey jarvis» bir xil bo'ladi. */
    static String phon(String s) {
        String t = s.replace("sh", "s").replace("ch", "j").replace("dj", "j").replace("dz", "j").replace("zh", "j")
                .replace("ng", "n").replace('x', 'h').replace('q', 'k').replace('w', 'b').replace('v', 'b')
                .replace('z', 's').replace('c', 'j').replace('y', 'i').replace('e', 'i').replace('o', 'a').replace("h", "");
        StringBuilder sb = new StringBuilder();
        for (char c : t.toCharArray()) if (sb.length() == 0 || sb.charAt(sb.length() - 1) != c) sb.append(c);
        return sb.toString();
    }

    private static final Set<String> YES = new HashSet<>(Arrays.asList(
            "ha", "xa", "haa", "xaa", "albatta", "mayli", "yubor", "yuboring", "ok", "okey", "xop", "hop", "togri",
            "tasdiq", "bajar", "da", "yes"));
    private static final Set<String> NO = new HashSet<>(Arrays.asList(
            "yoq", "yo", "kerakmas", "bekor", "toxta", "yoqe", "kerak", "net", "no"));

    /** «yo'q», «kerak emas», «bekor qil» — rad javobi. Avval tekshiriladi, chunki «ha, kerak emas» rad. */
    public static boolean isNo(List<String> t) {
        String s = String.join(" ", t);
        if (s.contains("kerak emas") || s.contains("kerakmas")) return true;
        for (String w : t) if (NO.contains(w) && !w.equals("kerak")) return true;
        return false;
    }

    public static boolean isYes(List<String> t) {
        if (isNo(t)) return false;
        for (String w : t) if (YES.contains(w)) return true;
        return false;
    }
}
