package uz.sayfiddin.jarvis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/** Android Studio'da: shu faylga o'ng tugma → Run 'CommandParserTest'. Telefon kerak emas. */
public class CommandParserTest {

    private static void check(String said, String expected) {
        assertEquals(said, expected, CommandParser.parse(Text.norm(said)).toString());
    }

    @Test public void calls() {
        check("Vahob tog'amga qo'ng'iroq qil", "CALL [vahob togam]");
        check("vahob togʻamga qoʻngʻiroq qil", "CALL [vahob togam]");
        check("Ваҳоб тоғамга қўнғироқ қил", "CALL [vahob togam]");
        check("onamga telefon qil", "CALL [onam]");
        check("qo'ng'iroq qil sardorga", "CALL [sardor]");
        check("qo'ng'iroq qil", "CALL");
        check("menga qo'ng'iroq qil", "CALL");
        check("Akmal akaga qo'ng'iroq qil", "CALL [akmal aka]");
    }

    @Test public void sms() {
        check("Vahob tog'amga sms yoz ertaga boraman", "SMS [vahob togam] «ertaga boraman»");
        check("sardorga xabar yubor masjidga boramiz", "SMS [sardor] «masjidga boramiz»");
        check("onamga kech qolaman deb sms yubor", "SMS [onam] «kech qolaman»");
        check("Онамга смс ёз уйга келяпман", "SMS [onam] «uyga kelyapman»");
        check("onamga xabar yubor", "SMS [onam]");
    }

    @Test public void telegram() {
        check("telegramni och", "TELEGRAM_OPEN");
        check("telegramda yoz salom qalaysan", "TELEGRAM_SEND «salom qalaysan»");
    }

    @Test public void alarmsAndTimers() {
        check("budilnik qo'y soat yettiga", "ALARM 7:0");
        check("ertalab olti yarimda uyg'ot", "ALARM 6:30");
        check("soat yetti o'ttizga signal qo'y", "ALARM 7:30");
        check("kechqurun sakkizda budilnik", "ALARM 20:0");
        check("budilnik qo'y soat olti yarimga", "ALARM 6:30");
        check("taymer besh daqiqa", "TIMER 300:0");
        check("besh daqiqaga taymer qo'y", "TIMER 300:0");
        check("yigirma besh minutga taymer qo'y", "TIMER 1500:0");
        check("taymer o'ttiz soniya", "TIMER 30:0");
        check("эртага соат еттида уйғот", "ALARM 7:0");
        check("ўн беш дақиқага таймер қўй", "TIMER 900:0");
        check("yarim soatga taymer qo'y", "TIMER 1800:0");
    }

    @Test public void deviceControls() {
        check("chiroqni yoq", "FLASH_ON");
        check("chiroqni o'chir", "FLASH_OFF");
        check("ovozni balandlat", "VOLUME_UP");
        check("ovozni pasaytir", "VOLUME_DOWN");
        check("wifi", "WIFI");
    }

    @Test public void infoAndSearch() {
        check("soat necha bo'ldi", "TIME");
        check("bugun nechanchi sana", "DATE");
        check("youtubeda shoxrux qo'shiqlarini qidir", "YOUTUBE [shoxrux qoshiqlari]");
        check("ob havoni qidir", "SEARCH [ob havo]");
        check("kamerani och", "OPEN_APP [kamera]");
        check("iltimos kalkulyatorni och", "OPEN_APP [kalkulyator]");
        check("to'xta", "STOP");
        check("nima qila olasan", "HELP");
        check("bugun havo qanday", "UNKNOWN [bugun havo qanday]");
    }

    private static List<String> tok(String s) { return Text.tokens(Text.norm(s)); }

    @Test public void wakeWord() {
        String w = Wake.DEFAULT;
        assertEquals(1, Wake.end(tok("Hey Jarvis"), w));
        assertEquals(1, Wake.end(tok("hey jarvis soat necha"), w));
        assertEquals(0, Wake.end(tok("Jarvis, kamerani och"), w));
        assertEquals(1, Wake.end(tok("jar vis chiroqni yoq"), w));
        assertEquals(0, Wake.end(tok("Жарвис"), w));
        assertEquals(-1, Wake.end(tok("bugun havo yaxshi ekan"), w));
        assertEquals(-1, Wake.end(tok("javob ber"), w));
        assertEquals(-1, Wake.end(tok("darvoza ochiq"), w));
        // telefondagi haqiqiy eshitilish: «ey jarvis soat nechi»
        assertEquals(1, Wake.end(tok("ey jarvis soat nechi"), w));
        assertEquals(Command.Type.TIME, CommandParser.parse("soat nechi").type);
        assertEquals(Command.Type.TIME, CommandParser.parse("soat nechi bo'ldi").type);
        // talaffuzga yaqin shakllar
        assertEquals(1, Wake.end(tok("hay jarbis"), w));
        assertEquals(0, Wake.end(tok("charvis soat nechi"), w));
        assertEquals(0, Wake.end(tok("djarviz"), w));
        assertEquals(0, Wake.end(tok("jorvis chiroqni yoq"), w));
        // foydalanuvchi «/» bilan yozsa ham va standart so'z doim ishlaydi
        assertEquals(1, Wake.end(tok("ey jarvis soat nechi"), "Hey Jarvis / Jarvis"));
        assertEquals(1, Wake.end(tok("ey jarvis"), "yordamchi"));
        assertEquals(0, Wake.end(tok("yordamchi soat nechi"), "yordamchi"));
        assertEquals(-1, Wake.end(tok("jarayon tugadi"), w));
        assertEquals(-1, Wake.end(tok("jamshid kelsin"), w));
        assertEquals(-1, Wake.end(tok("servis markazi"), w));
    }

    @Test public void yesNo() {
        assertTrue(Wake.isYes(tok("ha")));
        assertTrue(Wake.isYes(tok("ha yubor")));
        assertTrue(Wake.isYes(tok("mayli")));
        assertTrue(Wake.isNo(tok("yo'q")));
        assertTrue(Wake.isNo(tok("kerak emas")));
        assertFalse(Wake.isYes(tok("kerak emas")));
        assertTrue(Wake.isNo(tok("bekor qil")));
        assertFalse(Wake.isYes(tok("bilmadim")));
        assertFalse(Wake.isNo(tok("bilmadim")));
    }

    /** Vosk so'zni biroz boshqacha eshitsa ham buyruq tushunilishi kerak. */
    @Test public void misheardWords() {
        check("qungiroq qil onamga", "CALL [onam]");
        check("onamga qongirok qil", "CALL [onam]");
        check("budelnik qoy soat yetti", "ALARM 7:0");
        check("chirokni yoq", "FLASH_ON");
        check("ovozni pastaytir", "VOLUME_DOWN");
        check("taymir besh daqiqa", "TIMER 300:0");
        check("telegirammni och", "TELEGRAM_OPEN");
        check("toxta", "STOP");
        check("sardorga telefon qil", "CALL [sardor]");
    }

    /** Google ovoz tanish raqam va tinish belgilari bilan qaytaradi. */
    @Test public void googleStyleText() {
        check("Soat nechi?", "TIME");
        check("Chiroqni yoq.", "FLASH_ON");
        check("Budilnikni 7:30 ga qo'y", "ALARM 7:30");
        check("5 daqiqaga taymer qo'y", "TIMER 300:0");
        check("Onamga SMS yoz: uyga ketyapman", "SMS [onam] «uyga ketyapman»");
        check("Vahob tog'amga qo'ng'iroq qil.", "CALL [vahob togam]");
    }

    @Test public void contactMatching() {
        assertTrue(Text.nameScore(Text.norm("vahob togam"), Text.norm("Vahob tog'am")) >= 0.99);
        assertTrue(Text.nameScore(Text.norm("vahob togam"), Text.norm("Ваҳоб тоғам")) >= 0.99);
        assertTrue(Text.nameScore(Text.norm("vahob togam"), Text.norm("Vahob tog'am"))
                > Text.nameScore(Text.norm("vahob togam"), Text.norm("Vahob aka")));
        assertTrue(Text.nameScore(Text.norm("vahob togam"), Text.norm("Vali")) < 0.7);
        assertTrue(Text.nameScore(Text.norm("sardor"), Text.norm("Sardor do'stim")) >= 0.7);
    }

    @Test public void numbers() {
        assertEquals(Arrays.asList(7, 30), UzNumbers.parse(tok("yetti o'ttiz")));
        assertEquals(Arrays.asList(25), UzNumbers.parse(tok("yigirma besh")));
        assertEquals("qirq besh", UzNumbers.toWords(45));
        assertEquals("o'n bir", UzNumbers.toWords(11));
        assertEquals("yuz yigirma besh", UzNumbers.toWords(125));
        assertEquals("ming besh yuz", UzNumbers.toWords(1500));
    }
}
