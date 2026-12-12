package uz.sayfiddin.jarvis;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * O'zbekcha gapni buyruqqa aylantiradi. Kirish — Text.norm() dan o'tgan matn
 * (kichik harf, apostroflarsiz): masalan "vahob togamga qongiroq qil".
 */
public final class CommandParser {
    private CommandParser() {}

    private static final Set<String> FILLER = new HashSet<>(Arrays.asList(
            "iltimos", "hozir", "tezda", "ozing", "endi", "tez", "hey", "ey", "qani", "xop"));
    private static final Set<String> VERBS = new HashSet<>(Arrays.asList(
            "qil", "qiling", "qilgin", "qilib", "ber", "bering", "bergin", "yoz", "yozing", "yozgin", "yozib",
            "yubor", "yuboring", "yuborgin", "jonat", "jonating", "jonatgin", "qoy", "qoying", "qoygin",
            "och", "oching", "ochgin", "ochib", "kor", "qidir", "qidiring", "qidirgin", "top", "toping", "topgin",
            "chal", "chalib", "deb", "kerak", "ni"));

    private static final Set<String> SELF = new HashSet<>(Arrays.asList("men", "meni", "menga", "biz", "bizga"));

    public static Command parse(String normalized) {
        List<String> t = Text.tokens(normalized);
        while (!t.isEmpty() && FILLER.contains(t.get(0))) t.remove(0);   // faqat gap boshidagi
        canon(t);
        if (t.isEmpty()) return Command.of(Command.Type.UNKNOWN);
        String s = String.join(" ", t);

        // --- to'xtash / yordam ---
        if (t.size() <= 3 && anyEq(t, "toxta", "toxtat", "toxtating", "bekor", "jim", "stop", "yetarli"))
            return Command.of(Command.Type.STOP);
        if (anyEq(t, "yordam") || s.contains("nima qila olasan") || s.contains("nimalar qila olasan"))
            return Command.of(Command.Type.HELP);

        // --- budilnik ---
        if (anyStarts(t, "budilnik", "budelnik", "uygot", "alarm") || (anyStarts(t, "signal") && anyStarts(t, "qoy")))
            return alarm(t);

        // --- taymer ---
        if (anyStarts(t, "taymer", "taimer", "timer", "taymir"))
            return timer(t);

        // --- vaqt / sana ---
        if ((anyEq(t, "soat", "vaqt") && anyStarts(t, "necha", "nechi", "qancha", "nechchi")) || s.contains("soat nechi"))
            return Command.of(Command.Type.TIME);
        if (anyEq(t, "sana") || (anyEq(t, "bugun") && anyStarts(t, "necha", "qaysi", "sana", "nechanchi")))
            return Command.of(Command.Type.DATE);

        // --- telegram ---
        int tg = indexWhere(t, w -> Text.sim(Text.stripSuffix(w), "telegram") >= 0.75 || w.startsWith("telegram"));
        if (tg >= 0) {
            int v = indexWhere(t, w -> w.startsWith("yoz") || w.startsWith("yubor") || w.startsWith("jonat") || w.startsWith("xabar"));
            if (v < 0) return Command.of(Command.Type.TELEGRAM_OPEN);
            List<String> body = new ArrayList<>();
            for (int i = v + 1; i < t.size(); i++) body.add(t.get(i));
            if (body.isEmpty()) for (int i = 0; i < v; i++) if (i != tg && !t.get(i).startsWith("xabar")) body.add(t.get(i));
            dropVerbs(body);
            return new Command(Command.Type.TELEGRAM_SEND, "", String.join(" ", body), 0, 0);
        }

        // --- qo'ng'iroq ---
        int call = indexWhere(t, w -> w.startsWith("qongiroq") || w.startsWith("qongroq") || w.startsWith("zvon")
                || Text.sim(w, "qongiroq") >= 0.75);
        if (call < 0) {
            int tel = t.indexOf("telefon");
            if (tel >= 0 && tel + 1 < t.size() && t.get(tel + 1).startsWith("qil")) call = tel;
        }
        if (call >= 0) {
            String name = nameBefore(t, call);
            if (name.isEmpty()) name = nameAfter(t, call);
            if (SELF.contains(name)) name = "";   // "menga qo'ng'iroq qil" — kimga ekanini so'raymiz
            return Command.of(Command.Type.CALL, name);
        }

        // --- SMS ---
        int sms = indexWhere(t, w -> w.equals("sms") || w.startsWith("smska") || w.startsWith("esemes")
                || w.startsWith("xabar") || w.equals("eses"));
        if (sms >= 0) return sms(t, sms);

        // --- chiroq ---
        if (anyStarts(t, "chiroq", "fonar", "flesh", "flash")) {
            return anyStarts(t, "ochir") ? Command.of(Command.Type.FLASH_OFF) : Command.of(Command.Type.FLASH_ON);
        }

        // --- ovoz balandligi ---
        if (anyStarts(t, "ovoz", "tovush", "gromkost")) {
            if (anyStarts(t, "balan", "kotar", "oshir", "kuchay", "qattiq")) return Command.of(Command.Type.VOLUME_UP);
            if (anyStarts(t, "past", "pasay", "kamay", "sekin", "tushir")) return Command.of(Command.Type.VOLUME_DOWN);
            if (anyStarts(t, "ochir", "jim", "yop")) return Command.of(Command.Type.VOLUME_MUTE);
        }

        // --- wi-fi / bluetooth ---
        if (anyStarts(t, "wifi", "vayfay", "vaifai", "vifi") || anyEq(t, "wi") || s.contains("vay fay"))
            return Command.of(Command.Type.WIFI);
        if (anyStarts(t, "blutuz", "bluetooth", "blutut", "blyutuz"))
            return Command.of(Command.Type.BLUETOOTH);

        // --- youtube ---
        int yt = indexWhere(t, w -> w.startsWith("youtube") || w.startsWith("yutub") || w.startsWith("yutyub") || w.startsWith("utub"));
        if (yt >= 0 && anyStarts(t, "qidir", "top", "qoy", "kor")) {
            List<String> q = new ArrayList<>(t);
            q.remove(yt);
            dropVerbs(q);
            return Command.of(Command.Type.YOUTUBE, lastStripped(q));
        }

        // --- internetda qidirish ---
        if (anyStarts(t, "qidir") || (anyStarts(t, "gugl", "google", "internet") && anyStarts(t, "top"))) {
            List<String> q = new ArrayList<>(t);
            q.removeIf(w -> w.startsWith("gugl") || w.startsWith("google") || w.startsWith("internet"));
            dropVerbs(q);
            return Command.of(Command.Type.SEARCH, lastStripped(q));
        }

        // --- ilovani ochish ---
        int open = indexWhere(t, w -> w.equals("och") || w.equals("oching") || w.equals("ochgin") || w.equals("ochib")
                || w.equals("ochsang") || w.equals("ishga"));
        if (open > 0) {
            List<String> n = new ArrayList<>(t.subList(0, open));
            return Command.of(Command.Type.OPEN_APP, lastStripped(n));
        }

        return Command.of(Command.Type.UNKNOWN, s);
    }

    // ---------------------------------------------------------------------

    /**
     * Noto'g'ri eshitilgan buyruq so'zlarini to'g'rilaydi: «qongiroq» o'rniga «qungiroq», «budelnik», «taymir»,
     * «chiroqi» kabi. Faqat 5+ harfli so'zlar va juda yaqin (≥ 0.8) o'xshashlik — ismlar buzilmasin.
     */
    /** Uzun buyruq so'zlari: xato eshitilsa ham (bitta-ikkita harf farqi) shu so'zga to'g'rilanadi. */
    static final String[] KEYWORDS = {"qongiroq", "budilnik", "taymer", "telegram", "chiroq", "fonarik",
            "balandlat", "pasaytir", "youtube", "kamera", "sozlama", "yordam", "nechanchi", "toxtat",
            "daqiqa", "soniya", "telefon", "internet", "bluetooth"};

    /**
     * Vosk ba'zan so'zni biroz boshqacha eshitadi: «qungiroq», «budelnik», «chiroqi», «balandlatgin».
     * 5+ harfli so'z kalit so'zga 80% o'xshasa — kalit so'zga almashtiramiz (qo'shimchasi saqlanadi).
     */
    static void canon(List<String> t) {
        for (int i = 0; i < t.size(); i++) {
            String w = t.get(i);
            if (w.length() < 5) continue;
            boolean known = false;
            for (String k : KEYWORDS) if (w.startsWith(k) || k.startsWith(w)) { known = true; break; }
            if (known) continue;
            String core = Text.stripSuffix(w);
            String best = null;
            double bestS = 0;
            boolean viaCore = false;
            for (String k : KEYWORDS) {
                double whole = Text.sim(w, k), part = core.equals(w) ? 0 : Text.sim(core, k);
                if (whole > bestS) { bestS = whole; best = k; viaCore = false; }
                if (part > bestS) { bestS = part; best = k; viaCore = true; }
            }
            if (best != null && bestS >= 0.8)
                t.set(i, viaCore ? best + w.substring(core.length()) : best);   // «qungiroqqa» → «qongiroqqa»
        }
    }

    private static Command sms(List<String> t, int k) {
        int dative = dativeIndex(t, k);
        String name;
        int bodyStart;
        if (dative >= 0) {
            name = joinStripLast(t.subList(0, dative + 1));
            bodyStart = dative + 1;
        } else {
            name = joinStripLast(t.subList(0, k));
            bodyStart = k + 1;
        }
        List<String> body = new ArrayList<>();
        int deb = t.indexOf("deb");
        if (deb > bodyStart && deb < k) {
            body.addAll(t.subList(bodyStart, deb));          // "...ga ertaga boraman deb sms yoz"
        } else {
            for (int i = bodyStart; i < t.size(); i++) if (i != k) body.add(t.get(i));
        }
        dropVerbs(body);
        return new Command(Command.Type.SMS, name, String.join(" ", body), 0, 0);
    }

    private static Command alarm(List<String> t) {
        List<Integer> n = UzNumbers.parse(t);
        if (n.isEmpty()) return new Command(Command.Type.ALARM, "", "", -1, 0);
        int h = n.get(0), m = n.size() > 1 ? n.get(1) : 0;
        if (anyStarts(t, "yarim")) m = 30;
        if (anyStarts(t, "kechqurun", "kechki", "kechda", "tushdan", "kunduzi") && h < 12) h += 12;
        if (h > 23 || m > 59) return new Command(Command.Type.ALARM, "", "", -1, 0);
        return new Command(Command.Type.ALARM, "", "", h, m);
    }

    private static Command timer(List<String> t) {
        List<Integer> n = UzNumbers.parse(t);
        int unit = 60;
        if (anyStarts(t, "soniya", "sekund", "sekun")) unit = 1;
        if (anyStarts(t, "soat")) unit = 3600;
        int amount;
        if (n.isEmpty()) {
            if (anyStarts(t, "yarim")) return new Command(Command.Type.TIMER, "", "", unit / 2, 0);
            return new Command(Command.Type.TIMER, "", "", -1, 0);
        }
        amount = n.get(0) * unit;
        if (anyStarts(t, "yarim")) amount += unit / 2;
        return new Command(Command.Type.TIMER, "", "", amount, 0);
    }

    /** k gacha birinchi "-ga/-ka/-qa" bilan tugagan so'z (kimga). */
    private static int dativeIndex(List<String> t, int k) {
        for (int i = 0; i < k; i++) {
            String w = t.get(i);
            if (w.length() > 3 && (w.endsWith("ga") || w.endsWith("ka") || w.endsWith("qa"))) return i;
        }
        return -1;
    }

    private static String nameBefore(List<String> t, int k) {
        int d = dativeIndex(t, k);
        List<String> n = new ArrayList<>(t.subList(0, d >= 0 ? d + 1 : k));
        return joinStripLast(n);
    }

    private static String nameAfter(List<String> t, int k) {
        List<String> n = new ArrayList<>();
        for (int i = k + 1; i < t.size(); i++) n.add(t.get(i));
        dropVerbs(n);
        return joinStripLast(n);
    }

    private static String joinStripLast(List<String> words) {
        List<String> n = new ArrayList<>(words);
        n.removeIf(VERBS::contains);
        if (n.isEmpty()) return "";
        String last = n.get(n.size() - 1);
        if (last.length() > 3 && (last.endsWith("ga") || last.endsWith("ka") || last.endsWith("qa")))
            n.set(n.size() - 1, last.substring(0, last.length() - 2));
        return String.join(" ", n);
    }

    private static String lastStripped(List<String> words) {
        List<String> n = new ArrayList<>(words);
        n.removeIf(VERBS::contains);
        if (n.isEmpty()) return "";
        String last = n.get(n.size() - 1);
        if (last.length() > 4 && (last.endsWith("ni") || last.endsWith("da") || last.endsWith("ga")))
            n.set(n.size() - 1, last.substring(0, last.length() - 2));
        return String.join(" ", n);
    }

    private static void dropVerbs(List<String> words) {
        while (!words.isEmpty() && VERBS.contains(words.get(0))) words.remove(0);
        while (!words.isEmpty() && VERBS.contains(words.get(words.size() - 1))) words.remove(words.size() - 1);
    }

    interface P { boolean test(String w); }

    private static int indexWhere(List<String> t, P p) {
        for (int i = 0; i < t.size(); i++) if (p.test(t.get(i))) return i;
        return -1;
    }

    private static boolean anyEq(List<String> t, String... ws) {
        for (String w : t) for (String x : ws) if (w.equals(x)) return true;
        return false;
    }

    private static boolean anyStarts(List<String> t, String... ps) {
        for (String w : t) for (String p : ps) if (w.startsWith(p)) return true;
        return false;
    }
}
