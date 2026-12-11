package uz.sayfiddin.jarvis;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Xizmat va oyna o'rtasida jurnal, holat va yuklash foizini uzatish. */
public final class Bus {
    private Bus() {}

    public interface Listener {
        void onLog(String line);
        void onState(String state);
        void onProgress(int percent);
    }

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static volatile Listener listener;
    private static volatile String state = "o'chiq";

    public static void setListener(Listener l) { listener = l; }

    public static String state() { return state; }

    public static synchronized String history() {
        StringBuilder sb = new StringBuilder();
        for (String s : LINES) sb.insert(0, s + "\n");
        return sb.toString();
    }

    public static void log(String s) {
        Log.i("Jarvis", s);
        String line = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + "  " + s;
        synchronized (Bus.class) {
            LINES.addLast(line);
            while (LINES.size() > 150) LINES.removeFirst();
        }
        H.post(() -> { Listener l = listener; if (l != null) l.onLog(line); });
    }

    public static void state(String s) {
        state = s;
        H.post(() -> { Listener l = listener; if (l != null) l.onState(s); });
    }

    public static void progress(int p) {
        H.post(() -> { Listener l = listener; if (l != null) l.onProgress(p); });
    }
}
