package de.h4y.hoerwaechter;

import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.Context;

/** Gerätetypen – die App stellt sich je nach Typ auf die passende Wiederverbindung ein. */
public final class DevType {
    private DevType() {}

    public static final int AUTO = 0, HEARING = 1, AUDIO = 2, INPUT = 3, CAR = 4, TV = 5, WATCH = 6, OTHER = 7;
    public static final String[] NAME = {"Automatisch erkennen", "Hörgeräte", "Kopfhörer / Lautsprecher", "Maus / Tastatur",
            "Auto", "Fernseher", "Uhr / Fitness", "Sonstiges"};
    public static final String[] ICON = {"•", "◐", "♫", "⌨", "🚗", "▭", "◷", "•"};

    /** Profile für den System-Modus: ASHA 21, LE Audio 22, A2DP 2, Headset 1, HID 4. */
    public static int[] profiles(int t) {
        switch (t) {
            case HEARING: return new int[]{21, 22};
            case AUDIO: case CAR: return new int[]{2, 1, 22};
            case INPUT: return new int[]{4};
            default: return new int[]{2, 1, 4, 22};
        }
    }

    /** Kann eine normale App den Aufbau per LE anstoßen? (Klassische Audio-Geräte verbinden meist selbst.) */
    public static boolean leNudge(int t) { return t != AUDIO && t != CAR && t != TV; }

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
                if (major == BluetoothClass.Device.Major.AUDIO_VIDEO) return AUDIO;
                if (major == BluetoothClass.Device.Major.PERIPHERAL) return INPUT;
                if (major == BluetoothClass.Device.Major.WEARABLE || major == BluetoothClass.Device.Major.HEALTH) return WATCH;
            }
        } catch (Exception ignored) {}
        return OTHER;
    }
}
