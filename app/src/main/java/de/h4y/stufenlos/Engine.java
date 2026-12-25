package de.h4y.stufenlos;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.Equalizer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stufenlose Medien-Lautstärke: grobe Android-Stufe + stufenlose Absenkung (dB) auf der Gesamtausgabe.
 * Es wird nur abgesenkt, nie verstärkt – kein Übersteuern. Nur im Hauptthread benutzen.
 */
public final class Engine {
    public interface Listener { void onVolume(); }

    public static final int FX_NONE = 0, FX_EQ = 1, FX_DYN = 2;
    private static final int STREAM = AudioManager.STREAM_MUSIC;
    private static Engine inst;

    public static Engine get(Context c) {
        if (inst == null) inst = new Engine(c.getApplicationContext());
        return inst;
    }

    private final Context ctx;
    private final AudioManager am;
    private final SharedPreferences prefs;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private DynamicsProcessing dyn;
    private Equalizer eq;
    private int fx = FX_NONE;
    private float[] table;
    private float minDb, maxDb;
    private float pos, gain, unmutePos;
    private long ownChange;
    private boolean running, limited, tableOld = true;
    private float savedPos = -2;
    /** Ohne Absenkung wird der Effekt ganz abgeschaltet: null Verzögerung, null Rechenzeit. */
    private final Runnable idle = this::fxOff;

    private final Runnable resync = this::resync;
    private final BroadcastReceiver volRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { later(); }
    };
    private final AudioDeviceCallback devCb = new AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) { tableOld = true; later(); }
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) { tableOld = true; later(); }
    };

    private Engine(Context c) {
        ctx = c;
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        prefs = c.getSharedPreferences("stufenlos", Context.MODE_PRIVATE);
        pos = prefs.getFloat("pos", -1f);
        unmutePos = prefs.getFloat("unmute", 0.3f);
    }

    public void start() {
        if (running) return;
        running = true;
        openFx();
        readTable();
        IntentFilter f = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(volRx, f, Context.RECEIVER_EXPORTED);
        else ctx.registerReceiver(volRx, f);
        am.registerAudioDeviceCallback(devCb, h);
        // Seit "Beenden" nichts verändert? Dann genau die alte Einstellung wiederherstellen.
        int rest = prefs.getInt("rest", -1);
        if (rest >= 0) {
            prefs.edit().remove("rest").apply();
            if (rest == index() && pos > 0) { apply(); changed(); return; }
        }
        resync();
    }

    /** Beendet die Absenkung. Vorher eine leisere Stufe wählen, damit es nicht plötzlich lauter wird. */
    public void stop() {
        if (!running) return;
        running = false;
        h.removeCallbacks(resync);
        h.removeCallbacks(idle);
        try { ctx.unregisterReceiver(volRx); } catch (Exception ignored) {}
        am.unregisterAudioDeviceCallback(devCb);
        if (pos > 0 && gain < 0) {
            setIndex(Curve.floorIndex(Curve.toDb(pos, minDb, maxDb), table));
            prefs.edit().putInt("rest", index()).apply();
        }
        closeFx();
        gain = 0;
        save();
    }

    public float pos() { return Math.max(0, pos); }
    public float gainDb() { return gain; }
    /** Tatsächlich eingestellter Pegel (Stufe + Absenkung) in dB. */
    float levelDb() { return table[index()] + gain; }
    public int index() { return am.getStreamVolume(STREAM); }
    public int maxIndex() { return am.getStreamMaxVolume(STREAM); }
    public int fxKind() { return fx; }
    /** true: Android hat eine lautere Einstellung abgelehnt (z. B. Gehörschutz bei Kopfhörern). */
    public boolean limited() { return limited; }
    public void add(Listener l) { listeners.addIfAbsent(l); }
    public void remove(Listener l) { listeners.remove(l); }

    public void setPos(float p) {
        if (!running) start();
        limited = false;
        pos = Math.max(0f, Math.min(1f, p));
        if (pos > 0 && pos < 0.001f) pos = 0.001f;
        if (pos > 0) unmutePos = pos;
        apply();
        changed();
    }

    public void step(float d) {
        // auf 0,1 % runden, damit sich keine Rundungsreste ansammeln
        setPos(Math.round((pos() + d) * 1000f) / 1000f);
    }

    public void toggleMute() { setPos(pos > 0 ? 0 : unmutePos); }

    private void apply() {
        int cur = index();
        int idx = 0;
        float g = 0;
        if (pos > 0) {
            float db = Curve.toDb(pos, minDb, maxDb);
            idx = Curve.ceilIndex(db, table);
            g = fine(db, idx);
        }
        // Reihenfolge so, dass es beim Stufenwechsel nie kurz lauter wird
        if (idx < cur) { setIndex(idx); setGain(g); }
        else { setGain(g); if (idx != cur) setIndex(idx); }
        h.removeCallbacks(resync);
        h.postDelayed(resync, 700);
    }

    private void setIndex(int i) {
        ownChange = SystemClock.uptimeMillis();
        try { am.setStreamVolume(STREAM, i, 0); } catch (SecurityException ignored) {}
    }

    private void later() {
        long wait = Math.max(120, ownChange + 600 - SystemClock.uptimeMillis());
        h.removeCallbacks(resync);
        h.postDelayed(resync, wait);
    }

    /** Gleicht mit Android ab: Lautstärketasten, anderes Ausgabegerät, Gehörschutz-Grenze. */
    void resync() {
        if (!running) return;
        if (tableOld) readTable();
        float oldPos = pos, oldGain = gain;
        boolean oldLimited = limited;
        int cur = index();
        if (pos >= 0) {
            float db = Curve.toDb(pos, minDb, maxDb);
            int want = pos == 0 ? 0 : Curve.ceilIndex(db, table);
            if (cur == want) {
                float g = pos == 0 ? 0 : fine(db, cur);
                if (g != gain) setGain(g);
                if (g != oldGain) changed();
                save();
                return;
            }
            limited = cur < want && SystemClock.uptimeMillis() - ownChange < 1500;
        }
        pos = cur == 0 ? 0 : Curve.toPos(table[cur], minDb, maxDb);
        if (pos > 0) unmutePos = pos;
        setGain(0);
        if (pos != oldPos || gain != oldGain || limited != oldLimited) changed();
        save();
    }

    /** Feinabsenkung; unter 0,15 dB (unhörbar) wird darauf verzichtet, damit der Effekt schlafen kann. */
    private float fine(float db, int idx) {
        float g = db - table[idx];
        return fx == FX_NONE || g > -0.15f ? 0 : g;
    }

    private void changed() {
        for (Listener l : listeners) l.onVolume();
    }

    private void save() {
        if (pos == savedPos) return;
        savedPos = pos;
        prefs.edit().putFloat("pos", pos).putFloat("unmute", unmutePos).apply();
    }

    private void readTable() {
        tableOld = false;
        int max = maxIndex();
        float[] raw = null;
        int[] types = { outputType(), AudioDeviceInfo.TYPE_BUILTIN_SPEAKER };
        for (int type : types) {
            try {
                raw = new float[max + 1];
                for (int i = 1; i <= max; i++) raw[i] = am.getStreamVolumeDb(STREAM, i, type);
                break;
            } catch (Exception e) { raw = null; }
        }
        table = Curve.table(raw, max);
        maxDb = table[max];
        minDb = table[1] - (fx == FX_DYN ? 24 : fx == FX_EQ ? 12 : 0.5f);
    }

    private int outputType() {
        int best = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, rank = 0;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int r;
            switch (d.getType()) {
                case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                case 26: /* BLE_HEADSET */ r = 3; break;
                case AudioDeviceInfo.TYPE_USB_HEADSET:
                case AudioDeviceInfo.TYPE_USB_DEVICE:
                case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: r = 2; break;
                default: r = 0;
            }
            if (r > rank) { rank = r; best = d.getType(); }
        }
        return best;
    }

    // ---- stufenlose Absenkung auf der Gesamtausgabe (Session 0) ----

    /** 4-ms-Blöcke: gemessen die kürzeste Verzögerung (ca. 4 ms; Standard 10 ms, unter 3 ms wieder mehr). */
    static DynamicsProcessing newDyn(int session) {
        return newDyn(session, DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 4f);
    }

    static DynamicsProcessing newDyn(int session, int variant, float frameMs) {
        DynamicsProcessing.Config cfg = new DynamicsProcessing.Config.Builder(
                variant, 2, false, 0, false, 0, false, 0, false)
                .setPreferredFrameDuration(frameMs).build();
        DynamicsProcessing d = new DynamicsProcessing(1000, session, cfg);
        d.setInputGainAllChannelsTo(0);
        d.setEnabled(true);
        return d;
    }

    private void openFx() {
        closeFx();
        try {
            dyn = newDyn(0);
            if (!dyn.getEnabled()) throw new IllegalStateException();
            fx = FX_DYN;
            return;
        } catch (Exception e) { closeFx(); }
        try {
            eq = new Equalizer(1000, 0);
            eq.setEnabled(true);
            if (!eq.getEnabled()) throw new IllegalStateException();
            fx = FX_EQ;
        } catch (Exception e) { closeFx(); }
    }

    private void closeFx() {
        if (dyn != null) { try { dyn.release(); } catch (Exception ignored) {} dyn = null; }
        if (eq != null) { try { eq.release(); } catch (Exception ignored) {} eq = null; }
        fx = FX_NONE;
    }

    void setGain(float db) {
        if (fx == FX_NONE) { gain = 0; return; }
        try { writeGain(db); }
        catch (Exception e) {
            // Audiodienst neu gestartet: Effekt einmal neu aufbauen
            openFx();
            try { if (fx != FX_NONE) writeGain(db); } catch (Exception e2) { closeFx(); }
        }
        gain = fx == FX_NONE ? 0 : db;
        h.removeCallbacks(idle);
        if (gain == 0) h.postDelayed(idle, 2000);
    }

    private void fxOff() {
        if (gain != 0) return;
        try {
            if (dyn != null) dyn.setEnabled(false);
            else if (eq != null) eq.setEnabled(false);
        } catch (Exception ignored) {}
    }

    boolean fxOn() {
        try { return dyn != null ? dyn.getEnabled() : eq != null && eq.getEnabled(); }
        catch (Exception e) { return false; }
    }

    private void writeGain(float db) {
        if (dyn != null) {
            dyn.setInputGainAllChannelsTo(db);
            if (db < 0 && gain == 0) dyn.setEnabled(true);
        } else if (eq != null) {
            short v = (short) Math.max(eq.getBandLevelRange()[0], Math.round(db * 100));
            for (short b = 0; b < eq.getNumberOfBands(); b++) eq.setBandLevel(b, v);
            if (db < 0 && gain == 0) eq.setEnabled(true);
        }
    }
}
