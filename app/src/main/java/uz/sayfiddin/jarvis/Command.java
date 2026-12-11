package uz.sayfiddin.jarvis;

/** Tanilgan buyruq. */
public final class Command {
    public enum Type {
        CALL, SMS, TELEGRAM_OPEN, TELEGRAM_SEND, OPEN_APP, ALARM, TIMER, FLASH_ON, FLASH_OFF,
        VOLUME_UP, VOLUME_DOWN, VOLUME_MUTE, SEARCH, YOUTUBE, TIME, DATE, STOP, WIFI, BLUETOOTH,
        HELP, UNKNOWN
    }

    public final Type type;
    /** Kontakt yoki ilova nomi, qidiruv so'zi */
    public final String target;
    /** SMS / Telegram matni */
    public final String body;
    /** Budilnik: soat va daqiqa; taymer: soniyalar (a) */
    public final int a, b;

    Command(Type type, String target, String body, int a, int b) {
        this.type = type;
        this.target = target == null ? "" : target;
        this.body = body == null ? "" : body;
        this.a = a;
        this.b = b;
    }

    static Command of(Type t) { return new Command(t, "", "", 0, 0); }
    static Command of(Type t, String target) { return new Command(t, target, "", 0, 0); }

    @Override
    public String toString() {
        return type + (target.isEmpty() ? "" : " [" + target + "]") + (body.isEmpty() ? "" : " «" + body + "»")
                + (a != 0 || b != 0 ? " " + a + ":" + b : "");
    }
}
