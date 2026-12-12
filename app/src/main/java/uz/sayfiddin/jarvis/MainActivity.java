package uz.sayfiddin.jarvis;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements Bus.Listener {

    private static final int REQ_PERMS = 1;
    private static final int REQ_ZIP = 2;

    private TextView status, log;
    private ProgressBar progress;
    private Button toggle;
    private SharedPreferences prefs;

    private static final String HELP =
            "Qanday ishlatiladi: avval «Hey Jarvis» deng, keyin buyruqni. Masalan:\n\n"
            + "• «Hey Jarvis, Vahob tog'amga qo'ng'iroq qil»\n"
            + "• «Hey Jarvis, Sardorga SMS yoz masjidga boramiz» → «Yuboraymi?» → «Ha»\n"
            + "• «Hey Jarvis, onamga xabar yubor» → «Nima deb yozay?» → matnni aytasiz\n"
            + "• «Hey Jarvis, Telegramni och» / «Telegramda yoz salom qalaysan»\n"
            + "• «Hey Jarvis, budilnik qo'y soat olti yarimga»\n"
            + "• «Hey Jarvis, taymer besh daqiqa»\n"
            + "• «Hey Jarvis, chiroqni yoq» / «chiroqni o'chir»\n"
            + "• «Hey Jarvis, ovozni balandlat» / «pasaytir»\n"
            + "• «Hey Jarvis, soat necha?» / «bugun nechanchi sana?»\n"
            + "• «Hey Jarvis, kamerani och» / «Play Marketni och»\n"
            + "• «Hey Jarvis, YouTube'da Shoxrux qo'shiqlarini qidir»\n"
            + "• «Hey Jarvis, to'xta»\n\n"
            + "Faqat «Hey Jarvis» deb to'xtasangiz — «dit» ovozi chiqadi, keyin buyruqni ayting. Buyruqni Google tanib "
            + "oladi (internet kerak), shuning uchun o'zbekcha gapni ancha aniq tushunadi.\n"
            + "Jarvis sizni yaxshi tanimasa: «Chaqiruv so'zini o'rgatish» ni bosing va «Hey Jarvis» ni 3 marta ayting.\n"
            + "«Buyruq aytish» tugmasi yoki bildirishnomadagi «Gapiring» — chaqiruv so'zisiz buyruq beradi.\n"
            + "Javob ovozi eshitilmasa: «Ovozli javobni sinash» ni bosing va jurnalni o'qing.\n"
            + "Jurnalda «(chaqiruvsiz)» qatorlari — telefon nimani eshitganini ko'rsatadi. «Jarvis» boshqacha "
            + "eshitilsa, o'sha so'zni chaqiruv so'zlariga vergul bilan qo'shib qo'ying.";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(JarvisService.PREFS, MODE_PRIVATE);

        status = findViewById(R.id.status);
        log = findViewById(R.id.log);
        progress = findViewById(R.id.progress);
        toggle = findViewById(R.id.btnToggle);
        ((TextView) findViewById(R.id.help)).setText(HELP);

        EditText wake = findViewById(R.id.wakeWords);
        wake.setText(prefs.getString("wake", JarvisService.DEFAULT_WAKE));
        findViewById(R.id.btnSaveWake).setOnClickListener(v -> {
            String w = wake.getText().toString().trim().replaceAll("\\s*[,;/|\\n]+\\s*", ", ");
            if (w.replaceAll("[, ]", "").isEmpty()) w = JarvisService.DEFAULT_WAKE;
            prefs.edit().putString("wake", w).apply();
            wake.setText(w);
            Toast.makeText(this, "Saqlandi: " + w, Toast.LENGTH_SHORT).show();
        });

        CheckBox speak = findViewById(R.id.cbSpeak);
        speak.setChecked(prefs.getBoolean("speak", true));
        speak.setOnCheckedChangeListener((c, on) -> prefs.edit().putBoolean("speak", on).apply());

        CheckBox google = findViewById(R.id.cbGoogle);
        google.setChecked(prefs.getBoolean("google", true));
        google.setOnCheckedChangeListener((c, on) -> prefs.edit().putBoolean("google", on).apply());

        findViewById(R.id.btnTeach).setOnClickListener(v -> {
            if (!JarvisService.running) { Toast.makeText(this, "Avval Jarvisni yoqing.", Toast.LENGTH_SHORT).show(); return; }
            toService(JarvisService.ACTION_TEACH);
            Toast.makeText(this, "«Hey Jarvis» deb 3 marta ayting, har safar signalni kuting.", Toast.LENGTH_LONG).show();
        });

        toggle.setOnClickListener(v -> {
            if (JarvisService.running) {
                startService(new Intent(this, JarvisService.class).setAction(JarvisService.ACTION_STOP));
                toggle.postDelayed(this::refresh, 500);
            } else {
                startJarvis();
            }
        });
        findViewById(R.id.btnPerms).setOnClickListener(v -> askPermissions());
        findViewById(R.id.btnOverlay).setOnClickListener(v -> open(
                new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())),
                new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)));
        findViewById(R.id.btnBattery).setOnClickListener(v -> open(
                new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())),
                new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
        findViewById(R.id.btnImport).setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            open(i, null, REQ_ZIP);
        });
        findViewById(R.id.btnTest).setOnClickListener(v -> testDialog());
        findViewById(R.id.btnListen).setOnClickListener(v -> toService(JarvisService.ACTION_LISTEN));
        findViewById(R.id.btnSayTest).setOnClickListener(v -> toService(JarvisService.ACTION_SAY_TEST));
        findViewById(R.id.btnTts).setOnClickListener(v -> open(
                new Intent("com.android.settings.TTS_SETTINGS"), new Intent(Settings.ACTION_SETTINGS)));

        if (missingPermissions().length > 0) askPermissions();
    }

    private void toService(String action) {
        if (!JarvisService.running) { Toast.makeText(this, "Avval yordamchini yoqing", Toast.LENGTH_SHORT).show(); return; }
        startService(new Intent(this, JarvisService.class).setAction(action));
    }

    private void open(Intent first, Intent fallback) { open(first, fallback, -1); }

    private void open(Intent first, Intent fallback, int req) {
        try {
            if (req >= 0) startActivityForResult(first, req); else startActivity(first);
        } catch (Exception e) {
            if (fallback != null) {
                try { startActivity(fallback); return; } catch (Exception ignored) {}
            }
            Toast.makeText(this, "Bu sozlamani ochib bo'lmadi", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Bus.setListener(this);
        log.setText(Bus.history());
        ((EditText) findViewById(R.id.wakeWords)).setText(prefs.getString("wake", JarvisService.DEFAULT_WAKE));
        refresh();
    }

    @Override
    protected void onPause() {
        Bus.setListener(null);
        super.onPause();
    }

    private void refresh() {
        toggle.setText(JarvisService.running ? "Yordamchini o'chirish" : "Yordamchini yoqish");
        StringBuilder sb = new StringBuilder("Holat: ").append(Bus.state());
        if (!Settings.canDrawOverlays(this)) sb.append("\n⚠ «Boshqa ilovalar ustida» ruxsati berilmagan");
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (!pm.isIgnoringBatteryOptimizations(getPackageName())) sb.append("\n⚠ Batareya cheklovi yoqilgan");
        if (missingPermissions().length > 0) sb.append("\n⚠ Ba'zi ruxsatlar berilmagan");
        if (!ModelManager.ready(this)) sb.append("\nOvoz modeli hali yuklanmagan (birinchi yoqishda internet kerak)");
        status.setText(sb.toString());
    }

    private void startJarvis() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Avval mikrofonga ruxsat bering", Toast.LENGTH_LONG).show();
            askPermissions();
            return;
        }
        try {
            startForegroundService(new Intent(this, JarvisService.class));
        } catch (Exception e) {
            Toast.makeText(this, "Yordamchini ishga tushirib bo'lmadi: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
        toggle.postDelayed(this::refresh, 500);
    }

    private String[] missingPermissions() {
        List<String> want = new ArrayList<>();
        want.add(Manifest.permission.RECORD_AUDIO);
        want.add(Manifest.permission.READ_CONTACTS);
        want.add(Manifest.permission.CALL_PHONE);
        want.add(Manifest.permission.SEND_SMS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) want.add(Manifest.permission.POST_NOTIFICATIONS);
        List<String> missing = new ArrayList<>();
        for (String p : want) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
        return missing.toArray(new String[0]);
    }

    private void askPermissions() {
        String[] m = missingPermissions();
        if (m.length == 0) { Toast.makeText(this, "Hamma ruxsatlar bor", Toast.LENGTH_SHORT).show(); return; }
        requestPermissions(m, REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        refresh();
    }

    private void testDialog() {
        if (!JarvisService.running) { Toast.makeText(this, "Avval yordamchini yoqing", Toast.LENGTH_SHORT).show(); return; }
        EditText e = new EditText(this);
        e.setHint("masalan: soat necha");
        new AlertDialog.Builder(this)
                .setTitle("Buyruqni yozing")
                .setView(e)
                .setPositiveButton("Bajarish", (d, w) -> startService(new Intent(this, JarvisService.class)
                        .setAction(JarvisService.ACTION_TEXT)
                        .putExtra(JarvisService.EXTRA_TEXT, e.getText().toString())))
                .setNegativeButton("Bekor", null)
                .show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_ZIP || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        progress.setVisibility(View.VISIBLE);
        new Thread(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                ModelManager.importZip(this, in, -1);
                runOnUiThread(() -> Toast.makeText(this, "Model qo'shildi. Yordamchini qayta yoqing.", Toast.LENGTH_LONG).show());
            } catch (Exception ex) {
                Bus.log("Import xatosi: " + ex.getMessage());
                runOnUiThread(() -> Toast.makeText(this, "Model qo'shilmadi: " + ex.getMessage(), Toast.LENGTH_LONG).show());
            }
            runOnUiThread(() -> { progress.setVisibility(View.GONE); refresh(); });
        }).start();
    }

    // Bus.Listener
    @Override public void onLog(String line) {
        log.setText(Bus.history());   // oxirgi 150 qator
        if (line != null && line.contains("Chaqiruv so'zlari:"))   // o'rgatish tugadi — maydonni yangilaymiz
            ((EditText) findViewById(R.id.wakeWords)).setText(prefs.getString("wake", JarvisService.DEFAULT_WAKE));
    }

    @Override public void onState(String s) { refresh(); }

    @Override
    public void onProgress(int p) {
        progress.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
        progress.setProgress(p);
    }
}
