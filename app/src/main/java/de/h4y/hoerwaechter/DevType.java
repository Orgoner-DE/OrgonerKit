package de.h4y.hoerwaechter;

import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.Context;

/** Gerätetypen – die App stellt sich je nach bestätigtem Typ auf die passende Wiederverbindung ein. */
@android.annotation.SuppressLint("MissingPermission") // jede Stelle prüft die Berechtigung vorher oder fängt die Ausnahme ab
public final class DevType {
    private DevType() {}

    // Werte bleiben stabil (gespeichert in den Einstellungen)
    public static final int AUTO = 0, HEARING = 1, AUDIO = 2, INPUT = 3, CAR = 4, TV = 5, WATCH = 6, OTHER = 7, SPEAKER = 8, KEYBOARD = 9;

    /** Anzeige-Reihenfolge im Auswahlfenster. */
    public static final int[] ORDER = {AUDIO, SPEAKER, INPUT, KEYBOARD, CAR, TV, WATCH, HEARING, OTHER};

    public static String name(int t) {
        switch (t) {
            case HEARING: return "Hörhilfe";
            case AUDIO: return "Kopfhörer";
            case SPEAKER: return "Lautsprecher";
            case INPUT: return "Maus";
            case KEYBOARD: return "Tastatur";
            case CAR: return "Auto";
            case TV: return "Fernseher";
            case WATCH: return "Uhr";
            case AUTO: return "Automatisch";
            default: return "Sonstiges";
        }
    }

    /** Profile für den System-Modus: ASHA 21, LE Audio 22, A2DP 2, Headset 1, HID 4. */
    public static int[] profiles(int t) {
        switch (t) {
            case HEARING: return new int[]{21, 22};
            case AUDIO: case SPEAKER: case CAR: return new int[]{2, 1, 22};
            case INPUT: case KEYBOARD: return new int[]{4};
            default: return new int[]{2, 1, 4, 22};
        }
    }

    /** Kann eine normale App den Aufbau per LE anstoßen? (Klassische Audio-Geräte verbinden selbst.) */
    public static boolean leNudge(int t) { return t != AUDIO && t != SPEAKER && t != CAR && t != TV; }

    public static boolean isAudio(int t) { return t == AUDIO || t == SPEAKER || t == CAR || t == TV; }

    public static int of(Context c, String addr) {
        int t = Prefs.devType(c, addr);
        return t == AUTO ? Prefs.devTypeGuess(c, addr) : t;
    }

    /** Erkennung über Bluetooth-Geräteklasse und Name. */
    public static int guess(BluetoothDevice d, String name) {
        if (BtState.looksLikeHearingAid(name)) return HEARING;
        try {
            BluetoothClass bc = d.getBluetoothClass();
            if (bc != null) {
                int major = bc.getMajorDeviceClass(), dev = bc.getDeviceClass();
                if (dev == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO || dev == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE) return CAR;
                if (dev == BluetoothClass.Device.AUDIO_VIDEO_VIDEO_DISPLAY_AND_LOUDSPEAKER || dev == BluetoothClass.Device.AUDIO_VIDEO_VIDEO_MONITOR) return TV;
                if (dev == BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER || dev == BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO
                        || dev == BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO) return SPEAKER;
                if (major == BluetoothClass.Device.Major.AUDIO_VIDEO) return AUDIO;
                if (major == BluetoothClass.Device.Major.PERIPHERAL) return (dev & 0x40) != 0 ? KEYBOARD : INPUT;
                if (major == BluetoothClass.Device.Major.WEARABLE || major == BluetoothClass.Device.Major.HEALTH) return WATCH;
            }
        } catch (Exception ignored) {}
        return OTHER;
    }
}
