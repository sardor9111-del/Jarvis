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
        if (wakesCsv == null || wakesCsv.trim().isEmpty()) wakesCsv = DEFAULT;
        for (String wRaw : wakesCsv.split(",")) {
            String wake = Text.norm(wRaw).replace(" ", "");
            if (wake.isEmpty()) continue;
            double need = wake.length() <= 5 ? 0.8 : 0.72;
            for (int i = 0; i < tok.size(); i++) {
                StringBuilder sb = new StringBuilder();
                for (int j = i; j < Math.min(tok.size(), i + 3); j++) {
                    sb.append(tok.get(j));
                    String cand = sb.toString();
                    if (cand.length() + 2 >= wake.length()
                            && (Text.sim(cand, wake) >= need || Text.sim(Text.stripSuffix(cand), wake) >= need)) return j;
                    if (cand.length() > wake.length() + 3) break;
                }
            }
        }
        return -1;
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
