package uz.sayfiddin.jarvis;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.FileReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** O'zbek ovoz modelini (Vosk, ~49 MB) yuklab olish va ochish. Bir marta kerak, keyin internetsiz ishlaydi. */
public final class ModelManager {
    private ModelManager() {}

    public static final String MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-uz-0.22.zip";

    public static File dir(Context c) { return new File(c.getFilesDir(), "model-uz"); }

    public static boolean ready(Context c) {
        File d = dir(c);
        return new File(d, "am").isDirectory() && new File(d, "conf").isDirectory();
    }

    public static void download(Context c) throws IOException {
        Bus.log("Ovoz modeli yuklab olinmoqda (~49 MB), bir marta...");
        HttpURLConnection con = (HttpURLConnection) new URL(MODEL_URL).openConnection();
        con.setConnectTimeout(20000);
        con.setReadTimeout(60000);
        con.setInstanceFollowRedirects(true);
        try {
            int code = con.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("Server javobi: " + code);
            long total = con.getContentLengthLong();
            try (InputStream in = con.getInputStream()) {
                unzip(c, in, total);
            }
        } finally {
            con.disconnect();
        }
    }

    public static void importZip(Context c, InputStream in, long total) throws IOException {
        if (in == null) throw new IOException("Faylni ochib bo'lmadi");
        Bus.log("Model fayldan ochilmoqda...");
        unzip(c, in, total);
    }

    private static synchronized void unzip(Context c, InputStream raw, long total) throws IOException {
        File tmp = new File(c.getFilesDir(), "model-tmp");
        deleteRec(tmp);
        if (!tmp.mkdirs()) throw new IOException("Papka yaratib bo'lmadi");
        String canonTmp = tmp.getCanonicalPath() + File.separator;

        Counting counting = new Counting(new BufferedInputStream(raw, 1 << 16));
        int lastPct = -1;
        try (ZipInputStream zin = new ZipInputStream(counting)) {
            ZipEntry e;
            byte[] buf = new byte[1 << 16];
            while ((e = zin.getNextEntry()) != null) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("To'xtatildi");
                File out = new File(tmp, e.getName());
                if (!out.getCanonicalPath().startsWith(canonTmp)) throw new IOException("Noto'g'ri zip fayl");
                if (e.isDirectory()) { out.mkdirs(); continue; }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (OutputStream os = new FileOutputStream(out)) {
                    int n;
                    while ((n = zin.read(buf)) > 0) {
                        os.write(buf, 0, n);
                        if (total > 0) {
                            int pct = (int) Math.min(99, counting.count * 100 / total);
                            if (pct != lastPct) { lastPct = pct; Bus.progress(pct); }
                        }
                    }
                }
            }
        } catch (IOException ex) {
            deleteRec(tmp);
            Bus.progress(100);
            throw ex;
        }

        // zip ichida odatda bitta "vosk-model-small-uz-0.22/" papka bo'ladi
        File root = tmp;
        if (!new File(root, "am").isDirectory()) {
            File[] kids = tmp.listFiles();
            if (kids != null) for (File k : kids) if (new File(k, "am").isDirectory()) root = k;
        }
        if (!new File(root, "am").isDirectory()) {
            deleteRec(tmp);
            Bus.progress(100);
            throw new IOException("Bu zip ichida Vosk modeli topilmadi");
        }
        String name = root == tmp ? "" : root.getName();
        File target = dir(c);
        deleteRec(target);
        if (!root.renameTo(target)) {
            deleteRec(tmp);
            Bus.progress(100);
            throw new IOException("Modelni joyiga qo'yib bo'lmadi");
        }
        deleteRec(tmp);
        try (FileOutputStream o = new FileOutputStream(new File(target, "jarvis-model.txt"))) {
            o.write((name.isEmpty() ? "noma'lum" : name).getBytes("UTF-8"));
        } catch (IOException ignored) {}
        Bus.progress(100);
        Bus.log("Ovoz modeli tayyor: " + describe(c));
    }

    /**
     * Telefondagi tinglash modeli qaysi va qaysi tilda. Til modelning lug'atidan tekshiriladi:
     * o'zbekcha so'zlar («salom», «qanday», «rahmat») bor bo'lsa — o'zbekcha.
     */
    public static String describe(Context c) {
        File d = dir(c);
        String name = "vosk-model-small-uz-0.22";            // ilova o'zi shu modelni yuklaydi
        File nf = new File(d, "jarvis-model.txt");
        if (nf.isFile()) {
            try (BufferedReader r = new BufferedReader(new FileReader(nf))) {
                String l = r.readLine();
                if (l != null && !l.trim().isEmpty()) name = l.trim();
            } catch (IOException ignored) {}
        }
        int lang = uzbekWords(d);
        String what = lang > 0 ? "o'zbekcha" : lang == 0 ? "O'ZBEKCHA EMAS" : (name.contains("-uz") ? "o'zbekcha" : "tili noma'lum");
        return name + " (" + what + ")";
    }

    /** 1 — lug'atda o'zbekcha so'zlar bor, 0 — yo'q, -1 — lug'at fayli topilmadi. */
    static int uzbekWords(File d) {
        File[] cand = {new File(d, "graph/words.txt"), new File(d, "words.txt"), new File(d, "graph/phones/words.txt")};
        for (File f : cand) {
            if (!f.isFile()) continue;
            int hits = 0;
            try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                String l;
                while ((l = r.readLine()) != null) {
                    int sp = l.indexOf(' ');
                    String w = sp > 0 ? l.substring(0, sp) : l;
                    if (w.equals("salom") || w.equals("qanday") || w.equals("rahmat") || w.equals("qilaman")) hits++;
                    if (hits >= 2) return 1;
                }
            } catch (IOException ignored) {}
            return 0;
        }
        return -1;
    }

    static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRec(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static final class Counting extends FilterInputStream {
        volatile long count;
        Counting(InputStream in) { super(in); }
        @Override public int read() throws IOException { int b = super.read(); if (b >= 0) count++; return b; }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) count += n;
            return n;
        }
    }
}
