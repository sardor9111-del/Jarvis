package uz.sayfiddin.jarvis;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.graphics.drawable.Icon;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.telecom.TelecomManager;
import android.telephony.SmsManager;
import android.telephony.SubscriptionManager;
import android.widget.Toast;

import org.json.JSONObject;
import org.vosk.LibVosk;
import org.vosk.LogLevel;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fonda doim tinglab turadigan yordamchi.
 * Chaqiruv so'zi ("Hey Jarvis") eshitilsa — keyingi gap buyruq sifatida bajariladi.
 */
public class JarvisService extends Service implements RecognitionListener, TextToSpeech.OnInitListener {

    public static final String ACTION_STOP = "uz.sayfiddin.jarvis.STOP";
    public static final String ACTION_TEXT = "uz.sayfiddin.jarvis.TEXT";
    public static final String EXTRA_TEXT = "text";
    public static final String ACTION_LISTEN = "uz.sayfiddin.jarvis.LISTEN";   // chaqiruv so'zisiz buyruq
    public static final String ACTION_SAY_TEST = "uz.sayfiddin.jarvis.SAY_TEST";
    public static final String PREFS = "jarvis";
    public static final String DEFAULT_WAKE = Wake.DEFAULT;

    private static final String ACTION_SMS_SENT = "uz.sayfiddin.jarvis.SMS_SENT";

    public static volatile boolean running = false;

    private static final String CHANNEL = "jarvis";
    private static final int NOTIF_ID = 7;
    private static final long COMMAND_WINDOW_MS = 8000;
    private static final long CONFIRM_WINDOW_MS = 12000;
    private static final long MAX_SPEECH_MS = 20000;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    private volatile Model model;
    private Recognizer recognizer;
    private SpeechService speech;
    private TextToSpeech tts;
    private boolean ttsOk;
    private boolean ttsRussian;                // ruscha ovoz tanlangan — matn rus harflarida o'qiladi
    private PowerManager.WakeLock wakeLock;
    private AudioManager audio;
    private boolean smsReceiverRegistered;

    private long awaitCommandUntil;
    private Runnable pendingAction;           // "Yuboraymi?" — tasdiq kutilmoqda
    private long pendingUntil;
    private Contact pendingSmsTo;             // "Nima deb yozay?" — SMS matni kutilmoqda
    private long pendingSmsUntil;
    private String pendingSuffix;             // "Kimga qo'ng'iroq qilay?" — javobga qo'shiladigan buyruq
    private long pendingSuffixUntil;

    private boolean pausedBySpeech;
    private boolean stoppedByCall;
    private final Map<String, Runnable> afterSpeech = new HashMap<>();
    private int utteranceSeq;
    private boolean volumeHintShown;

    private volatile List<Contact> contacts = new ArrayList<>();
    private volatile long contactsLoadedAt;

    static final class Contact {
        final String name, norm, number;
        Contact(String name, String number) { this.name = name; this.norm = Text.norm(name); this.number = number; }
    }

    // ------------------------------------------------------------------ hayot sikli

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (!startAsForeground()) return;      // xizmat o'zini to'xtatdi
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:listen");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();
        registerSmsReceiver();
        tts = new TextToSpeech(this, this);
        LibVosk.setLogLevel(LogLevel.WARNINGS);
        Bus.state("Ishga tushmoqda...");
        bg.execute(this::loadModelAndContacts);
        h.postDelayed(callWatcher, 2000);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_LISTEN.equals(intent.getAction())) {
            awaitCommandUntil = SystemClock.uptimeMillis() + COMMAND_WINDOW_MS;
            Bus.log("Buyruqni ayting (8 soniya)...");
            beep();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_SAY_TEST.equals(intent.getAction())) {
            sayTest();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_TEXT.equals(intent.getAction())) {
            String t = intent.getStringExtra(EXTRA_TEXT);
            if (t != null && !t.trim().isEmpty()) {
                Bus.log("Yozildi: " + t);
                onHeard(t, true);
            }
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        h.removeCallbacksAndMessages(null);
        stopListening();
        bg.shutdownNow();
        Model m = model;
        model = null;
        if (m != null) {
            try { m.close(); } catch (Exception ignored) {}
        }
        if (tts != null) tts.shutdown();
        if (smsReceiverRegistered) {
            try { unregisterReceiver(smsSent); } catch (Exception ignored) {}
        }
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        Bus.state("o'chiq");
        Bus.log("Yordamchi o'chirildi.");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    /** @return false bo'lsa, xizmat ishga tushmadi va to'xtatildi. */
    private boolean startAsForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Jarvis tinglayapti", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, JarvisService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent listen = PendingIntent.getService(this, 2, new Intent(this, JarvisService.class).setAction(ACTION_LISTEN),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle("Jarvis tinglayapti")
                .setContentText("Chaqiruv: " + prefs().getString("wake", DEFAULT_WAKE))
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_mic), "Gapiring", listen).build())
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_mic), "To'xtatish", stop).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTIF_ID, n);
            }
            return true;
        } catch (Exception e) {
            // Android 14+: mikrofon xizmatini faqat ilova ochiq va mikrofon ruxsati bor paytda boshlash mumkin
            Bus.log("Fonda ishga tushib bo'lmadi: " + e.getMessage());
            Bus.state("Ishga tushmadi — ilovani ochib, mikrofon ruxsatini bering");
            stopSelf();
            return false;
        }
    }

    private SharedPreferences prefs() { return getSharedPreferences(PREFS, MODE_PRIVATE); }

    private String wakes() { return prefs().getString("wake", DEFAULT_WAKE); }

    // ------------------------------------------------------------------ model va tinglash

    private void loadModelAndContacts() {
        loadContacts();
        try {
            if (!ModelManager.ready(this)) {
                Bus.state("Ovoz modeli yuklanmoqda...");
                ModelManager.download(this);
            }
            Model m = new Model(ModelManager.dir(this).getAbsolutePath());
            if (!running) { m.close(); return; }
            model = m;
            h.post(this::startListening);
        } catch (Throwable e) {
            Bus.log("Model xatosi: " + e.getMessage());
            Bus.state("Model yo'q — internetni tekshiring yoki modelni fayldan qo'shing. «Buyruqni yozib sinash» ishlaydi.");
        }
    }

    private void startListening() {
        if (!running || model == null || speech != null || stoppedByCall) return;
        try {
            recognizer = new Recognizer(model, 16000.0f);
            speech = new SpeechService(recognizer, 16000.0f);
            if (!speech.startListening(this)) throw new IllegalStateException("mikrofon band");
            applyPause();
            Bus.state("Tinglayapman. Chaqiruv so'zi: " + wakes());
        } catch (Exception e) {
            stopListening();
            Bus.log("Mikrofon xatosi: " + e.getMessage());
            Bus.state("Mikrofon ishlamadi — 5 soniyadan keyin qayta urinaman");
            h.postDelayed(this::startListening, 5000);
        }
    }

    private void stopListening() {
        if (speech != null) {
            try { speech.stop(); speech.shutdown(); } catch (Exception ignored) {}
            speech = null;
        }
        if (recognizer != null) {
            try { recognizer.close(); } catch (Exception ignored) {}
            recognizer = null;
        }
    }

    private void applyPause() {
        if (speech != null) speech.setPause(pausedBySpeech);
    }

    /** Telefon gaplashuvi paytida mikrofonni bo'shatib turamiz. */
    private final Runnable callWatcher = new Runnable() {
        @Override public void run() {
            int mode = audio.getMode();
            boolean inCall = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
                    || mode == AudioManager.MODE_RINGTONE;
            if (inCall && !stoppedByCall) {
                stoppedByCall = true;
                stopListening();
                Bus.state("Qo'ng'iroq ketmoqda — tinglash to'xtatildi");
            } else if (!inCall && stoppedByCall) {
                stoppedByCall = false;
                startListening();
            }
            h.postDelayed(this, 2000);
        }
    };

    // Vosk RecognitionListener (natijalar asosiy oqimda keladi)
    @Override public void onPartialResult(String hypothesis) {}

    @Override public void onResult(String hypothesis) { onHeard(textOf(hypothesis), false); }

    @Override public void onFinalResult(String hypothesis) { onHeard(textOf(hypothesis), false); }

    @Override public void onError(Exception e) {
        Bus.log("Tinglash xatosi: " + e.getMessage());
        stopListening();
        h.postDelayed(this::startListening, 3000);
    }

    @Override public void onTimeout() {
        stopListening();
        h.postDelayed(this::startListening, 500);
    }

    private static String textOf(String json) {
        try { return new JSONObject(json).optString("text", ""); } catch (Exception e) { return ""; }
    }

    // ------------------------------------------------------------------ eshitilgan gapni tahlil

    /** @param typed true — «Buyruqni yozib sinash» oynasidan; chaqiruv so'zi shart emas. */
    private void onHeard(String raw, boolean typed) {
        if (raw == null || raw.trim().isEmpty()) return;
        String n = Text.norm(raw);
        long now = SystemClock.uptimeMillis();
        List<String> tok = Text.tokens(n);
        int w = Wake.end(tok, wakes());

        // 1) tasdiq kutilmoqda ("Yuboraymi?")
        if (pendingAction != null && now < pendingUntil && w < 0) {
            Bus.log("Javob: " + raw);
            if (Wake.isNo(tok)) {
                pendingAction = null;
                say("Bekor qildim.", null);
            } else if (Wake.isYes(tok)) {
                Runnable r = pendingAction;
                pendingAction = null;
                r.run();
            } else {
                say("Ha yoki yo'q deng.", () -> pendingUntil = SystemClock.uptimeMillis() + CONFIRM_WINDOW_MS);
            }
            return;
        }
        // 2) SMS matni kutilmoqda ("Nima deb yozay?")
        if (pendingSmsTo != null && now < pendingSmsUntil && w < 0) {
            Contact to = pendingSmsTo;
            pendingSmsTo = null;
            if (Wake.isNo(tok) && tok.size() <= 2) { say("Bekor qildim.", null); return; }
            confirmSms(to, raw.trim());
            return;
        }
        // 3) savolga javob ("Kimga qo'ng'iroq qilay?" → "Onamga")
        if (pendingSuffix != null && now < pendingSuffixUntil && w < 0) {
            String suffix = pendingSuffix;
            pendingSuffix = null;
            Bus.log("Javob: " + raw);
            if (Wake.isNo(tok) && tok.size() <= 2) { say("Bekor qildim.", null); return; }
            handleCommand(n + " " + suffix);
            return;
        }
        // 4) chaqiruv so'zi
        if (w >= 0) {
            Bus.log("Eshitdim: " + raw);
            List<String> rest = tok.subList(w + 1, tok.size());
            if (rest.isEmpty()) {
                awaitCommandUntil = now + COMMAND_WINDOW_MS;
                beep();
            } else {
                handleCommand(String.join(" ", rest));
            }
            return;
        }
        // 5) chaqiruvdan keyingi gap yoki yozib sinash
        if (typed || now < awaitCommandUntil) {
            awaitCommandUntil = 0;
            if (!typed) Bus.log("Eshitdim: " + raw);
            handleCommand(n);
            return;
        }
        // Chaqiruv so'zi sozlash uchun: model nimani eshitganini jurnalda ko'rsatamiz
        Bus.log("(chaqiruvsiz) " + (raw.length() > 60 ? raw.substring(0, 60) + "…" : raw));
    }

    private void askThen(String question, String suffix) {
        say(question, () -> {
            pendingSuffix = suffix;
            pendingSuffixUntil = SystemClock.uptimeMillis() + CONFIRM_WINDOW_MS;
        });
    }

    // ------------------------------------------------------------------ buyruqni bajarish

    private void handleCommand(String normalized) {
        Command c = CommandParser.parse(normalized);
        Bus.log("Buyruq: " + c);
        switch (c.type) {
            case CALL: doCall(c.target); break;
            case SMS: doSms(c.target, c.body); break;
            case TELEGRAM_OPEN:
                if (!openPackage(TELEGRAM)) say("Telegram o'rnatilmagan.", null);
                break;
            case TELEGRAM_SEND: doTelegramSend(c.body); break;
            case OPEN_APP: doOpenApp(c.target); break;
            case ALARM: doAlarm(c.a, c.b); break;
            case TIMER: doTimer(c.a); break;
            case FLASH_ON: torch(true); break;
            case FLASH_OFF: torch(false); break;
            case VOLUME_UP: volume(AudioManager.ADJUST_RAISE, 3); break;
            case VOLUME_DOWN: volume(AudioManager.ADJUST_LOWER, 3); break;
            case VOLUME_MUTE: volume(AudioManager.ADJUST_MUTE, 1); break;
            case SEARCH: doSearch(c.target); break;
            case YOUTUBE: doYoutube(c.target); break;
            case TIME: sayTime(); break;
            case DATE: sayDate(); break;
            case STOP:
                pendingAction = null; pendingSmsTo = null; pendingSuffix = null; awaitCommandUntil = 0;
                if (tts != null) tts.stop();
                afterSpeech.clear();
                pausedBySpeech = false;
                applyPause();
                break;
            case WIFI:
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) launch(new Intent(Settings.Panel.ACTION_WIFI));
                else launch(new Intent(Settings.ACTION_WIFI_SETTINGS));
                break;
            case BLUETOOTH: launch(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); break;
            case HELP:
                say("Men qo'ng'iroq qilaman, SMS yozaman, ilova ochaman, budilnik va taymer qo'yaman, chiroqni yoqaman, vaqtni aytaman.", null);
                break;
            default:
                say("Tushunmadim.", null);
        }
    }

    // --- qo'ng'iroq
    private void doCall(String who) {
        if (who.isEmpty()) { askThen("Kimga qo'ng'iroq qilay?", "qongiroq qil"); return; }
        Contact ct = findContact(who);
        if (ct == null) { say(who + " kontaktlarda topilmadi.", null); return; }
        say(ct.name + "ga qo'ng'iroq qilyapman.", () -> placeCall(ct.number));
    }

    private void placeCall(String number) {
        Uri uri = Uri.fromParts("tel", number, null);
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            try {
                // TelecomManager fonda ham, ekran qulflangan paytda ham qo'ng'iroq qiladi (oyna ochish shart emas)
                TelecomManager tm = getSystemService(TelecomManager.class);
                if (tm != null) { tm.placeCall(uri, null); return; }
            } catch (SecurityException e) {
                Bus.log("Qo'ng'iroq xatosi: " + e.getMessage());
            }
        }
        launch(new Intent(Intent.ACTION_DIAL, uri));
    }

    // --- SMS
    private void doSms(String who, String body) {
        if (who.isEmpty()) { askThen("Kimga yozay?", "sms yoz"); return; }
        Contact ct = findContact(who);
        if (ct == null) { say(who + " kontaktlarda topilmadi.", null); return; }
        if (body.isEmpty()) {
            say(ct.name + "ga nima deb yozay?", () -> {
                pendingSmsTo = ct;
                pendingSmsUntil = SystemClock.uptimeMillis() + CONFIRM_WINDOW_MS;
            });
            return;
        }
        confirmSms(ct, body);
    }

    private void confirmSms(Contact ct, String body) {
        String text = capitalize(body);
        Bus.log("SMS tayyor → " + ct.name + " (" + ct.number + "): " + text);
        say(ct.name + "ga: " + text + ". Yuboraymi?", () -> {
            pendingAction = () -> sendSms(ct, text);
            pendingUntil = SystemClock.uptimeMillis() + CONFIRM_WINDOW_MS;
        });
    }

    private void openSmsApp(Contact ct, String text) {
        launch(new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(ct.number))).putExtra("sms_body", text));
    }

    private void sendSms(Contact ct, String text) {
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            say("SMS ruxsati yo'q, xabarlar ilovasini ochyapman.", () -> openSmsApp(ct, text));
            return;
        }
        int sub = SubscriptionManager.getDefaultSmsSubscriptionId();
        if (sub == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            // Ikki SIM kartali telefonda «har safar so'rash» tanlangan — SIMni o'zingiz tanlaysiz
            say("Qaysi SIM karta ekanini tanlang.", () -> openSmsApp(ct, text));
            return;
        }
        try {
            SmsManager sm;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                sm = getSystemService(SmsManager.class).createForSubscriptionId(sub);
            } else {
                sm = SmsManager.getSmsManagerForSubscriptionId(sub);
            }
            ArrayList<String> parts = sm.divideMessage(text);
            ArrayList<PendingIntent> sent = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                sent.add(i == parts.size() - 1
                        ? PendingIntent.getBroadcast(this, 10, new Intent(ACTION_SMS_SENT).setPackage(getPackageName())
                                .putExtra("to", ct.name), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)
                        : null);
            }
            sm.sendMultipartTextMessage(ct.number, null, parts, sent, null);
            Bus.log("SMS jo'natilmoqda → " + ct.name);
        } catch (Exception e) {
            Bus.log("SMS xatosi: " + e.getMessage());
            say("SMS yuborilmadi. Xabarlar ilovasini ochyapman.", () -> openSmsApp(ct, text));
        }
    }

    private final BroadcastReceiver smsSent = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String to = i.getStringExtra("to");
            if (getResultCode() == Activity.RESULT_OK) {
                Bus.log("SMS yuborildi → " + to);
                say("Yuborildi.", null);
            } else {
                Bus.log("SMS yuborilmadi → " + to + " (kod " + getResultCode() + ")");
                say("SMS yuborilmadi. Balans yoki aloqani tekshiring.", null);
            }
        }
    };

    private void registerSmsReceiver() {
        IntentFilter f = new IntentFilter(ACTION_SMS_SENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(smsSent, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(smsSent, f);
        }
        smsReceiverRegistered = true;
    }

    // --- Telegram
    private static final String[] TELEGRAM = {"org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram"};

    private void doTelegramSend(String body) {
        String pkg = firstInstalled(TELEGRAM);
        if (pkg == null) { say("Telegram o'rnatilmagan.", null); return; }
        if (body.isEmpty()) { openPackage(pkg); return; }
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(pkg)
                .putExtra(Intent.EXTRA_TEXT, capitalize(body));
        say("Kimga yuborishni Telegramda tanlang.", () -> launch(i));
    }

    // --- ilovalar
    /** Ilovaning o'zbekcha aytilishi → paket nomlari (birinchi o'rnatilgani ochiladi). */
    private static final Map<String, String[]> APP_ALIASES = new LinkedHashMap<>();

    static {
        APP_ALIASES.put("playmarket", new String[]{"com.android.vending"});
        APP_ALIASES.put("playstore", new String[]{"com.android.vending"});
        APP_ALIASES.put("youtube", new String[]{"com.google.android.youtube"});
        APP_ALIASES.put("yutub", new String[]{"com.google.android.youtube"});
        APP_ALIASES.put("instagram", new String[]{"com.instagram.android"});
        APP_ALIASES.put("whatsapp", new String[]{"com.whatsapp"});
        APP_ALIASES.put("vatsap", new String[]{"com.whatsapp"});
        APP_ALIASES.put("galereya", new String[]{"com.sec.android.gallery3d", "com.google.android.apps.photos"});
        APP_ALIASES.put("rasmlar", new String[]{"com.sec.android.gallery3d", "com.google.android.apps.photos"});
        APP_ALIASES.put("kalkulyator", new String[]{"com.sec.android.app.popupcalculator", "com.google.android.calculator"});
        APP_ALIASES.put("xarita", new String[]{"com.google.android.apps.maps"});
        APP_ALIASES.put("brauzer", new String[]{"com.android.chrome", "com.sec.android.app.sbrowser"});
        APP_ALIASES.put("chrome", new String[]{"com.android.chrome"});
        APP_ALIASES.put("kontaktlar", new String[]{"com.samsung.android.app.contacts", "com.google.android.contacts"});
        APP_ALIASES.put("xabarlar", new String[]{"com.samsung.android.messaging", "com.google.android.apps.messaging"});
        APP_ALIASES.put("soat", new String[]{"com.sec.android.app.clockpackage", "com.google.android.deskclock"});
    }

    private void doOpenApp(String name) {
        if (name.isEmpty()) { askThen("Qaysi ilovani ochay?", "och"); return; }
        String n = Text.norm(name);
        String flat = n.replace(" ", "");
        if (n.startsWith("kamera") || n.startsWith("fotoapparat")) { launch(new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)); return; }
        if (n.startsWith("sozlama") || n.startsWith("nastroyka")) { launch(new Intent(Settings.ACTION_SETTINGS)); return; }
        if (n.startsWith("telegram")) { if (!openPackage(TELEGRAM)) say("Telegram o'rnatilmagan.", null); return; }
        for (Map.Entry<String, String[]> e : APP_ALIASES.entrySet()) {
            if (Text.sim(flat, e.getKey()) >= 0.8 || Text.sim(Text.stripSuffix(flat), e.getKey()) >= 0.8) {
                if (openPackage(e.getValue())) return;
            }
        }

        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
        ResolveInfo best = null;
        double bestScore = 0;
        for (ResolveInfo ri : apps) {
            String label = Text.norm(String.valueOf(ri.loadLabel(pm)));
            double s = Math.max(Text.nameScore(n, label), Text.sim(flat, label.replace(" ", "")));
            if (s > bestScore) { bestScore = s; best = ri; }
        }
        if (best == null || bestScore < 0.7) { say(name + " ilovasi topilmadi.", null); return; }
        Intent i = pm.getLaunchIntentForPackage(best.activityInfo.packageName);
        if (i != null) launch(i);
    }

    private String firstInstalled(String... pkgs) {
        for (String p : pkgs) if (getPackageManager().getLaunchIntentForPackage(p) != null) return p;
        return null;
    }

    private boolean openPackage(String... pkgs) {
        String p = firstInstalled(pkgs);
        if (p == null) return false;
        return launch(getPackageManager().getLaunchIntentForPackage(p));
    }

    // --- budilnik, taymer
    private void doAlarm(int hour, int min) {
        if (hour < 0) { launch(new Intent(AlarmClock.ACTION_SHOW_ALARMS)); return; }
        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, min)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        if (launch(i))
            say("Budilnik soat " + UzNumbers.toWords(hour) + (min > 0 ? ", " + UzNumbers.toWords(min) : "") + "ga qo'yildi.", null);
        else say("Budilnik qo'yib bo'lmadi.", null);
    }

    private void doTimer(int seconds) {
        if (seconds <= 0) { say("Necha daqiqaga? Masalan: taymer besh daqiqa.", null); return; }
        Intent i = new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                .putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        String how = seconds % 60 == 0 ? UzNumbers.toWords(seconds / 60) + " daqiqa" : UzNumbers.toWords(seconds) + " soniya";
        if (launch(i)) say("Taymer " + how + "ga qo'yildi.", null);
        else say("Taymer qo'yib bo'lmadi.", null);
    }

    // --- chiroq, ovoz
    private void torch(boolean on) {
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (Boolean.TRUE.equals(flash)) { cm.setTorchMode(id, on); return; }
            }
            say("Chiroq topilmadi.", null);
        } catch (Exception e) {
            Bus.log("Chiroq xatosi: " + e.getMessage());
            say("Chiroqni boshqarib bo'lmadi. Kamera band bo'lishi mumkin.", null);
        }
    }

    private void volume(int dir, int times) {
        try {
            for (int i = 0; i < times; i++)
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, i == times - 1 ? AudioManager.FLAG_SHOW_UI : 0);
        } catch (SecurityException e) {
            Bus.log("Ovoz xatosi: " + e.getMessage());
        }
    }

    // --- qidiruv
    private void doSearch(String q) {
        if (q.isEmpty()) { say("Nimani qidiray?", null); return; }
        launch(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))));
    }

    private void doYoutube(String q) {
        if (q.isEmpty()) { if (!openPackage("com.google.android.youtube")) doSearch("youtube"); return; }
        Intent yt = new Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", q);
        if (!launch(yt)) launch(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))));
    }

    // --- vaqt
    private static final String[] MONTHS = {"yanvar", "fevral", "mart", "aprel", "may", "iyun", "iyul", "avgust",
            "sentabr", "oktabr", "noyabr", "dekabr"};
    private static final String[] DAYS = {"yakshanba", "dushanba", "seshanba", "chorshanba", "payshanba", "juma", "shanba"};

    private void sayTime() {
        Calendar c = Calendar.getInstance();
        int hh = c.get(Calendar.HOUR_OF_DAY), mm = c.get(Calendar.MINUTE);
        say("Soat " + UzNumbers.toWords(hh) + (mm > 0 ? ", " + UzNumbers.toWords(mm) + " daqiqa" : "") + ".", null);
    }

    private void sayDate() {
        Calendar c = Calendar.getInstance();
        say("Bugun " + UzNumbers.toWords(c.get(Calendar.DAY_OF_MONTH)) + " " + MONTHS[c.get(Calendar.MONTH)]
                + ", " + DAYS[c.get(Calendar.DAY_OF_WEEK) - 1] + ".", null);
    }

    // ------------------------------------------------------------------ kontaktlar

    private void loadContacts() {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            Bus.log("Kontaktlarga ruxsat berilmagan — qo'ng'iroq va SMS ishlamaydi.");
            return;
        }
        List<Contact> list = new ArrayList<>();
        String[] proj = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER};
        try (Cursor cur = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null, null)) {
            if (cur != null) while (cur.moveToNext()) {
                String name = cur.getString(0), num = cur.getString(1);
                if (name != null && num != null) list.add(new Contact(name, num));
            }
        } catch (Exception e) {
            Bus.log("Kontaktlarni o'qib bo'lmadi: " + e.getMessage());
        }
        contacts = list;
        contactsLoadedAt = SystemClock.uptimeMillis();
        Bus.log("Kontaktlar: " + list.size() + " ta raqam.");
    }

    private Contact findContact(String query) {
        // Ruxsat keyinroq berilgan bo'lsa yoki 10 daqiqa o'tgan bo'lsa — qayta o'qiymiz
        if (contacts.isEmpty() || SystemClock.uptimeMillis() - contactsLoadedAt > 10 * 60_000) loadContacts();
        String q = Text.norm(query);
        Contact best = null;
        double bestScore = 0;
        for (Contact c : contacts) {
            double s = Text.nameScore(q, c.norm);
            if (s > bestScore) { bestScore = s; best = c; }
        }
        Bus.log("Kontakt qidiruvi «" + query + "» → " + (best == null ? "yo'q" : best.name + String.format(Locale.ROOT, " (%.2f)", bestScore)));
        return bestScore >= 0.7 ? best : null;
    }

    // ------------------------------------------------------------------ yordamchi funksiyalar

    private boolean launch(Intent i) {
        if (i == null) return false;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !Settings.canDrawOverlays(this))
            Bus.log("Diqqat: «Boshqa ilovalar ustida ko'rsatish» ruxsati yo'q — telefon qulf/fon holatida ilova ochilmasligi mumkin.");
        try {
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            Bus.log("Ochib bo'lmadi: " + e.getMessage());
            return false;
        }
    }

    private void beep() {
        try {
            ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 150);
            h.postDelayed(tg::release, 400);
        } catch (Exception ignored) {}
    }

    private static String capitalize(String s) {
        s = s.trim();
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------------ gapirish (TTS)

    @Override
    public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS || tts == null) {
            Bus.log("Ovozli javob (TTS) ishlamadi — javoblar ekranda chiqadi. «Ovoz sozlamalari»dan Google ovozini tanlang.");
            return;
        }
        try {
            tts.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        } catch (Exception ignored) {}
        chooseVoice();
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) {}
            @Override public void onDone(String id) { h.post(() -> finishUtterance(id)); }
            @Override public void onError(String id) {
                h.post(() -> { Bus.log("Ovoz chiqmadi (TTS xatosi)."); finishUtterance(id); });
            }
            @Override public void onError(String id, int code) {
                h.post(() -> { Bus.log("Ovoz chiqmadi (TTS xatosi " + code + "). «Ovoz sozlamalari»ni tekshiring."); finishUtterance(id); });
            }
            @Override public void onStop(String id, boolean interrupted) { h.post(() -> finishUtterance(id)); }
        });
        ttsOk = true;
    }

    /**
     * O'zbek ovozi kam telefonda bor. Navbat: o'zbek → turk (lotin harflarini yaxshi o'qiydi) →
     * rus (matn rus harflariga o'girib o'qiladi) → telefon standarti. O'rnatilmagan ovoz tanlanmaydi.
     */
    private void chooseVoice() {
        Locale[] tryLocales = {new Locale("uz", "UZ"), new Locale("uz"), new Locale("tr", "TR"), new Locale("ru", "RU")};
        for (Locale l : tryLocales) {
            int r;
            try { r = tts.setLanguage(l); } catch (Exception e) { continue; }
            if (r < TextToSpeech.LANG_AVAILABLE) continue;
            Voice v = null;
            try { v = tts.getVoice(); } catch (Exception ignored) {}
            if (v != null && v.getFeatures() != null
                    && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
            ttsRussian = "ru".equals(l.getLanguage());
            Bus.log("Ovoz tili: " + l + (v != null ? " (" + v.getName() + ")" : ""));
            return;
        }
        try { tts.setLanguage(Locale.getDefault()); } catch (Exception ignored) {}
        ttsRussian = false;
        Bus.log("O'zbek, turk va rus ovozi topilmadi — telefonning standart ovozi ishlatiladi. "
                + "«Ovoz sozlamalari»da Google ovozini tanlab, turkcha ovozni yuklab oling.");
    }

    private void sayTest() {
        int vol = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (vol == 0) Bus.log("Media ovozi 0 da — telefonning ovoz tugmasi bilan balandlating.");
        if (!prefs().getBoolean("speak", true)) Bus.log("«Ovoz bilan javob bersin» o'chiq.");
        if (tts == null || !ttsOk) Bus.log("Ovoz dvigateli hali tayyor emas yoki ishlamadi.");
        say("Salom! Men Jarvisman. Ovozim eshitilyaptimi?", null);
    }

    private void finishUtterance(String id) {
        if (!afterSpeech.containsKey(id)) return;    // allaqachon tugagan
        Runnable r = afterSpeech.remove(id);
        if (afterSpeech.isEmpty()) {
            // o'z ovozimizni eshitib qolmaslik uchun biroz kutamiz
            h.postDelayed(() -> { if (afterSpeech.isEmpty()) { pausedBySpeech = false; applyPause(); } }, 300);
        }
        if (r != null) r.run();
    }

    private void say(String text, Runnable after) {
        Bus.log("Jarvis: " + text);
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();     // javob doim ekranda ham ko'rinadi
        boolean speak = prefs().getBoolean("speak", true);
        if (!speak || !ttsOk) {
            if (after != null) h.postDelayed(after, 300);
            return;
        }
        if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 && !volumeHintShown) {
            volumeHintShown = true;
            Bus.log("Media ovozi 0 da — javobni eshitish uchun ovozni balandlating.");
        }
        String id = "u" + (++utteranceSeq);
        afterSpeech.put(id, after);
        pausedBySpeech = true;
        applyPause();
        int r = tts.speak(ttsRussian ? Text.toCyrillic(text) : text, TextToSpeech.QUEUE_ADD, null, id);
        if (r != TextToSpeech.SUCCESS) {
            // Gapira olmadi — tinglashni to'xtatib qo'ymaslik uchun darhol davom etamiz
            Bus.log("Ovoz chiqmadi (TTS rad etdi).");
            finishUtterance(id);
            return;
        }
        // Ovoz dvigateli javob bermay qolsa ham mikrofon qotib qolmasin
        h.postDelayed(() -> finishUtterance(id), MAX_SPEECH_MS);
    }
}
