package de.h4y.hoerwaechter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHearingAid;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Hintergrund-Wächter: reagiert auf Bluetooth-Meldungen, protokolliert Abbrüche mit Ausfallzeit
 * und meldet sie per Benachrichtigung. Sendet nichts an die Hörgeräte.
 */
@android.annotation.SuppressLint("MissingPermission") // jede Stelle prüft die Berechtigung vorher oder fängt die Ausnahme ab
public class WatchService extends Service {
    public static volatile boolean running;
    public static volatile long startedAt;

    static final String CH_RUN = "hw_run";
    static final String CH_ALARM = "hw_alarm";
    static final int NOTIF_ID = 7;
    static final String LE_ACTION = "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED";
    static final long POLL_MS = 30_000;

    private Handler h;
    private final Map<String, Boolean> last = new HashMap<>();
    private final Map<String, Long> downSince = new HashMap<>();
    private boolean lastBt = true;
    private final Map<String, Runnable> healChecks = new HashMap<>();
    private final java.util.Set<String> healed = new java.util.HashSet<>();
    private final java.util.Set<String> healedDirect = new java.util.HashSet<>();
    private final java.util.Set<String> waitLogged = new java.util.HashSet<>();
    private RangeGuard guard;
    private static volatile WatchService inst;
    private android.net.wifi.WifiManager.WifiLock wifiLock;
    private final Runnable reEnable = this::reEnableBluetooth;

    public static void start(Context c) {
        Intent i = new Intent(c, WatchService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception e) {
            EventLog.info(c, "Wächter konnte nicht starten: " + e.getClass().getSimpleName());
        }
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, WatchService.class));
    }

    private final Runnable eval = this::evaluate;

    /** Sicherheits-Prüfung selten (Standard 15 min) – alles andere läuft über System-Ereignisse, das spart Akku. */
    private long pollMs() { return Math.max(5, Prefs.pollMin(this)) * 60_000L; }

    // ---- Autoverbindung: 30-s-Fenster, danach zeitlich begrenztes passives Warten ----
    private final Map<String, Long> windowStart = new HashMap<>();
    private final Map<String, Long> lastWindow = new HashMap<>();
    private final Map<String, Runnable> passiveEnd = new HashMap<>();
    /** Fenster, die durch einen echten Abbruch ausgelöst wurden (nur dann ist ein Bluetooth-Neustart sinnvoll). */
    private final java.util.Set<String> fromDrop = new java.util.HashSet<>();

    private BtState.Dev find(String addr) {
        for (BtState.Dev d : BtState.get(this).snapshot()) if (d.addr.equals(addr)) return d;
        return null;
    }


    private boolean deviceIdle() {
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        return pm != null && pm.isDeviceIdleMode();
    }

    private int windowSecNow() { return Prefs.windowSec(this); }

    private void startWindow(String addr, String name, String who) { startWindow(addr, name, who, true); }

    private void startWindow(String addr, String name, String who, boolean drop) {
        if (!running || windowStart.containsKey(addr) || !Prefs.autoHeal(this)) return;
        long now = System.currentTimeMillis();
        windowStart.put(addr, now);
        lastWindow.put(addr, now);
        if (drop) { fromDrop.add(addr); EventLog.add(this, EventLog.HEAL, addr, name, "Autoverbindung: " + windowSecNow() + " s Wiederverbinden", 0); }
        else fromDrop.remove(addr);
        attempt(addr, name, who);
    }

    private void attempt(String addr, String name, String who) {
        Long st = windowStart.get(addr);
        if (!running || st == null) return;
        BtState.Dev me = find(addr);
        if (me == null || me.connected()) { windowStart.remove(addr); return; }
        if (System.currentTimeMillis() - st >= windowSecNow() * 1000L) {
            windowStart.remove(addr);
            afterWindow(addr, name, who);
            return;
        }
        if (BtState.get(this).btOn() && !Healer.busy() && !Healer.inCall(this)) {
            if (Sys.ready()) Sys.profile(this, addr, name, "connect", null);
            else if (DevType.leNudge(DevType.of(this, addr))) Healer.nudgeQuiet(this, addr);
        }
        h.postDelayed(() -> attempt(addr, name, who), Math.max(5, Prefs.gapSec(this)) * 1000L);
    }

    private void afterWindow(String addr, String name, String who) {
        // Bluetooth-Neustart nur nach echtem Abbruch – nie, weil ein ausgeschaltetes Gerät beim Bildschirm-an fehlt
        if (Prefs.restartLast(this) && fromDrop.remove(addr)) { healedDirect.add(addr); tryHeal(addr, who); }
        int pm = Prefs.passiveMin(this);
        if (pm > 0 && guard != null && Prefs.rangeGuard(this) && DevType.leNudge(DevType.of(this, addr))) {
            guard.arm(addr, name);
            Runnable old = passiveEnd.remove(addr);
            if (old != null) h.removeCallbacks(old);
            Runnable r = () -> {
                passiveEnd.remove(addr);
                if (guard != null && guard.isArmed(addr)) {
                    guard.disarm(addr);
                    EventLog.add(this, EventLog.RAW, addr, name, name + ": Warten beendet – kein Funkaufwand mehr, neuer Versuch beim Einschalten des Bildschirms", 0);
                }
            };
            passiveEnd.put(addr, r);
            h.postDelayed(r, pm * 60_000L);
        }
    }

    private void stopWindow(String addr) {
        windowStart.remove(addr);
        Runnable r = passiveEnd.remove(addr);
        if (r != null) h.removeCallbacks(r);
    }

    /** Bildschirm an = Nutzer ist da: günstiger Moment für einen neuen kurzen Versuch (max. alle 2 min). */
    private void onScreenOn() {
        if (!Prefs.autoHeal(this) || !Prefs.screenRetry(this) || !BtState.get(this).btOn()) return;
        long now = System.currentTimeMillis();
        for (BtState.Dev d : BtState.get(this).snapshot()) {
            if (d.connected()) continue;
            Long lw = lastWindow.get(d.addr);
            if (lw != null && now - lw < 120_000) continue;
            startWindow(d.addr, d.name, d.name, false);
        }
    }
    private long sysReadySince;
    private boolean debugOffDone;

    /** Automatik: System-Modus verbinden und danach Kabelloses Debugging wieder ausschalten. */
    private void autoSystem() {
        if (!Sys.ready()) { sysReadySince = 0; Sys.tryBind(); return; }
        if (sysReadySince == 0) sysReadySince = System.currentTimeMillis();
        if (debugOffDone || !Prefs.autoSys(this) || !Prefs.debugOff(this) || !AutoStart.hasWss(this) || !AutoStart.wirelessOn(this)) return;
        if (System.currentTimeMillis() - sysReadySince < 20_000) return;
        debugOffDone = true;
        AutoStart.setWireless(this, false);
        EventLog.info(this, "Automatik: Kabelloses Debugging nach dem Shizuku-Start ausgeschaltet");
        h.postDelayed(() -> {
            if (!Sys.running()) {
                AutoStart.setWireless(this, true);
                Prefs.setDebugOff(this, false);
                EventLog.info(this, "Automatik: Shizuku braucht hier das Kabellose Debugging – wieder eingeschaltet, Option „danach ausschalten“ deaktiviert");
            }
        }, 25_000);
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            // Akku: im Tiefschlaf (Doze) oder ohne gewählte Geräte nichts tun – System-Ereignisse wecken uns ohnehin
            if (!deviceIdle() && !Prefs.watched(WatchService.this).isEmpty()) {
                autoSystem();
                BtState.get(WatchService.this).connectProxies();
                evaluate();
            }
            h.postDelayed(this, pollMs());
        }
    };

    private final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try { handle(i); } catch (Exception ignored) {}
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        Crash.install(this);
        h = new Handler(Looper.getMainLooper());
        createChannels(this);
        Sys.init(this);
        Sys.tryBind();
        try {
            Notification n = runNotif("Wächter startet …");
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Exception e) {
            EventLog.info(this, "Hintergrund-Wächter nicht erlaubt: " + e.getClass().getSimpleName()
                    + " – Bluetooth-Berechtigung (Geräte in der Nähe) erteilen.");
            stopSelf();
            return;
        }
        running = true;
        startedAt = System.currentTimeMillis();

        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        f.addAction(BluetoothHearingAid.ACTION_CONNECTION_STATE_CHANGED);
        f.addAction(LE_ACTION);
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(rx, f);

        inst = this;
        applyWifiBoost();
        guard = new RangeGuard(this, h, (addr, name) -> {
            // Hörgerät ist wieder in Reichweite: mit Systemrechten Profil sofort verbinden,
            // und falls es sich trotzdem nicht verbindet, greift nach 20 s die Auto-Reparatur.
            if (Sys.ready()) Sys.profile(this, addr, name, "connect", null);
            if (Prefs.autoHeal(this)) {
                waitLogged.remove(addr);
                Runnable old = healChecks.remove(addr);
                if (old != null) h.removeCallbacks(old);
                startWindow(addr, name, name);
            }
        });

        BtState bt = BtState.get(this);
        bt.connectProxies();
        lastBt = bt.btOn();
        // Startzustand nach kurzer Wartezeit (Profil-Proxys brauchen einen Moment)
        h.postDelayed(() -> {
            List<BtState.Dev> s = BtState.get(this).snapshot();
            int con = 0;
            for (BtState.Dev d : s) { last.put(d.addr, d.connected()); if (d.connected()) con++; }
            EventLog.info(this, "Überwachung gestartet – " + con + "/" + s.size() + " verbunden");
            updateRunNotif(s);
            h.postDelayed(poll, pollMs());
        }, 2500);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override public void onDestroy() {
        inst = null;
        h.removeCallbacks(reEnable);
        if (wifiLock != null && wifiLock.isHeld()) try { wifiLock.release(); } catch (Exception ignored) {}
        if (running) {
            running = false;
            try { unregisterReceiver(rx); } catch (Exception ignored) {}
            if (guard != null) guard.disarmAll();
            EventLog.info(this, "Überwachung beendet");
        }
        if (h != null) h.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    // ---- Bluetooth bleibt an ----

    @SuppressWarnings("deprecation")
    private void reEnableBluetooth() {
        if (!running || !Prefs.btKeepOn(this) || Healer.busy()) return;
        if (BtState.get(this).btOn()) return;
        if (android.provider.Settings.Global.getInt(getContentResolver(), android.provider.Settings.Global.AIRPLANE_MODE_ON, 0) == 1) return;
        boolean ok = false;
        try {
            android.bluetooth.BluetoothManager bm = getSystemService(android.bluetooth.BluetoothManager.class);
            if (bm != null && bm.getAdapter() != null) ok = bm.getAdapter().enable();
        } catch (Exception ignored) {}
        if (!ok && Sys.ready()) {
            new Thread(() -> Sys.execSync(Build.VERSION.SDK_INT >= 33 ? "cmd bluetooth_manager enable" : "svc bluetooth enable", 10)).start();
            ok = true;
        }
        EventLog.add(this, EventLog.HEAL, "", "", ok ? "Bluetooth automatisch wieder eingeschaltet (Bluetooth bleibt an)" : "Bluetooth konnte nicht automatisch eingeschaltet werden", 0);
    }

    // ---- WLAN-Boost ----

    @SuppressWarnings("deprecation")
    public static void applyWifiBoost() {
        WatchService w = inst;
        if (w == null) return;
        try {
            if (Prefs.wifiBoost(w)) {
                if (w.wifiLock == null) {
                    android.net.wifi.WifiManager wm = w.getApplicationContext().getSystemService(android.net.wifi.WifiManager.class);
                    if (wm == null) return;
                    w.wifiLock = wm.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "HoerWaechter:boost");
                    w.wifiLock.setReferenceCounted(false);
                }
                if (!w.wifiLock.isHeld()) w.wifiLock.acquire();
            } else if (w.wifiLock != null && w.wifiLock.isHeld()) {
                w.wifiLock.release();
            }
        } catch (Exception ignored) {}
    }

    private void handle(Intent i) {
        String a = i.getAction();
        if (a == null) return;
        if (Intent.ACTION_USER_PRESENT.equals(a) || Intent.ACTION_SCREEN_ON.equals(a)) { onScreenOn(); return; }
        BtState bt = BtState.get(this);
        if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(a)) {
            int st = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
            if (st == BluetoothAdapter.STATE_OFF) {
                EventLog.add(this, EventLog.BT_OFF, "", "", "Bluetooth am Handy ausgeschaltet", 0);
                if (guard != null) guard.forgetAll();
                if (Prefs.btKeepOn(this) && !Healer.busy()) { h.removeCallbacks(reEnable); h.postDelayed(reEnable, 8000); }
            } else if (st == BluetoothAdapter.STATE_ON) {
                EventLog.add(this, EventLog.BT_ON, "", "", "Bluetooth am Handy eingeschaltet", 0);
                bt.connectProxies();
            }
            schedule();
            return;
        }
        BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
        if (d == null) return;
        String addr = d.getAddress();
        boolean watched = Prefs.isWatched(this, addr);
        String what;
        if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(a)) {
            bt.setAcl(addr, true);
            what = "Grundverbindung (ACL) aufgebaut";
        } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(a)) {
            bt.setAcl(addr, false);
            what = "Grundverbindung (ACL) getrennt";
        } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(a)) {
            int b = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1);
            what = b == BluetoothDevice.BOND_BONDED ? "gekoppelt" : b == BluetoothDevice.BOND_NONE ? "Kopplung entfernt" : "Kopplung läuft";
        } else {
            boolean isLe = LE_ACTION.equals(a);
            int st = i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            String prof = isLe ? "LE Audio" : "ASHA-Streaming";
            if (!watched && st == BluetoothProfile.STATE_CONNECTED) {
                // Hörgeräte-Profil verbunden → ist ein Hörgerät, automatisch aufnehmen
                if (Prefs.addWatched(this, addr, true)) {
                    EventLog.info(this, "Hörgerät automatisch erkannt: " + bt.name(d));
                    watched = true;
                }
            }
            what = prof + ": " + stateName(st);
        }
        if (watched) EventLog.add(this, EventLog.RAW, addr, bt.name(d), what, 0);
        if (watched) schedule();
    }

    private static String stateName(int st) {
        switch (st) {
            case BluetoothProfile.STATE_CONNECTED: return "verbunden";
            case BluetoothProfile.STATE_CONNECTING: return "verbindet …";
            case BluetoothProfile.STATE_DISCONNECTING: return "trennt …";
            case BluetoothProfile.STATE_DISCONNECTED: return "getrennt";
            default: return "Status " + st;
        }
    }

    private void schedule() {
        h.removeCallbacks(eval);
        h.postDelayed(eval, 1500);
    }

    private void evaluate() {
        if (!running) return;
        BtState bt = BtState.get(this);
        boolean btOn = bt.btOn();
        List<BtState.Dev> s = bt.snapshot();
        long now = System.currentTimeMillis();
        NotificationManager nm = getSystemService(NotificationManager.class);
        for (BtState.Dev d : s) {
            boolean c = d.connected();
            Boolean prev = last.get(d.addr);
            last.put(d.addr, c);
            if (prev == null || prev == c) continue;
            String who = d.name + (d.side.isEmpty() ? "" : " (" + BtState.sideName(d.side) + ")");
            if (!c) {
                downSince.put(d.addr, now);
                if (btOn) {
                    EventLog.add(this, EventLog.DROP, d.addr, d.name, who + " getrennt", 0);
                    if (Prefs.alarmOn(this)) alarm(nm, d, who);
                    if (Prefs.autoHeal(this)) startWindow(d.addr, d.name, who);
                } else {
                    EventLog.add(this, EventLog.RAW, d.addr, d.name, who + " getrennt (Bluetooth aus)", 0);
                }
            } else {
                Long t = downSince.remove(d.addr);
                long dur = t == null ? 0 : now - t;
                EventLog.add(this, EventLog.BACK, d.addr, d.name, who + " wieder verbunden", dur);
                Runnable hc = healChecks.remove(d.addr);
                if (hc != null) h.removeCallbacks(hc);
                healed.remove(d.addr);
                healedDirect.remove(d.addr);
                stopWindow(d.addr);
                waitLogged.remove(d.addr);
                if (guard != null && guard.isArmed(d.addr)) h.postDelayed(() -> guard.disarm(d.addr), 5000);
                if (nm != null) nm.cancel(alarmId(d.addr));
            }
        }
        // Kein Dauer-Warten mehr für alle Geräte: gewartet wird nur nach einem Abbruch und zeitlich begrenzt (Akku).
        lastBt = btOn;
        updateRunNotif(s);
    }

    // ---- Auto-Reparatur: Status überschreiben durch Bluetooth-Neustart ----

    private void scheduleHeal(String addr, String who) {
        Runnable old = healChecks.remove(addr);
        if (old != null) h.removeCallbacks(old);
        Runnable r = () -> tryHeal(addr, who);
        healChecks.put(addr, r);
        h.postDelayed(r, Prefs.healDelaySec(this) * 1000L);
    }

    private void tryHeal(String addr, String who) {
        healChecks.remove(addr);
        if (!running) return;
        if (Healer.inCall(this)) { // während eines Gesprächs nicht eingreifen – in 60 s erneut prüfen
            Runnable later = () -> tryHeal(addr, who);
            healChecks.put(addr, later);
            h.postDelayed(later, 60_000);
            return;
        }
        BtState bt = BtState.get(this);
        if (!bt.btOn() || Healer.busy()) return;
        List<BtState.Dev> s = bt.snapshot();
        BtState.Dev me = null;
        int others = 0, othersConnected = 0;
        for (BtState.Dev d : s) {
            if (d.addr.equals(addr)) me = d;
            else { others++; if (d.connected()) othersConnected++; }
        }
        if (me == null || me.connected()) return;
        // Außer Reichweite? Dann bringt ein Neustart nichts – der Reichweiten-Wächter verbindet automatisch.
        // (Ist die andere Seite verbunden, ist das Gerät sicher in Reichweite – dann trotzdem reparieren.)
        if (Prefs.rangeGuard(this) && guard != null && guard.isArmed(addr) && !guard.seen(addr) && othersConnected == 0) {
            if (waitLogged.add(addr))
                EventLog.add(this, EventLog.RAW, addr, me.name, me.name + " außer Reichweite – verbindet automatisch, sobald es zurück ist", 0);
            return;
        }
        if (healed.contains(addr)) return; // nur ein Versuch pro Abbruch
        if (Prefs.healOneSide(this) && others > 0 && othersConnected == 0) {
            EventLog.add(this, EventLog.RAW, addr, me.name, "Auto-Reparatur übersprungen: beide Seiten getrennt (Ladegerät oder ausgeschaltet?)", 0);
            return;
        }
        if (!Prefs.healAllowed(this)) {
            EventLog.add(this, EventLog.HEAL, addr, me.name, "Auto-Reparatur pausiert: Limit 3 Neustarts pro Stunde erreicht", 0);
            return;
        }
        // Stufe 1 (System-Modus): Profil direkt neu verbinden, 15 s warten
        if (Sys.ready() && !healedDirect.contains(addr)) {
            healedDirect.add(addr);
            final String nm0 = me.name;
            Sys.profile(this, addr, nm0, "connect", null);
            Runnable again = () -> tryHeal(addr, who);
            healChecks.put(addr, again);
            h.postDelayed(again, 15_000);
            return;
        }
        // Stufe 2: Bluetooth-Neustart
        healed.add(addr);
        Prefs.noteHeal(this);
        Healer.restartBluetooth(this, "automatisch – " + who + " seit " + Prefs.healDelaySec(this) + " s getrennt", (ok, msg) -> {
            if (!ok) {
                NotificationManager nm = getSystemService(NotificationManager.class);
                if (nm == null) return;
                Notification.Builder b = new Notification.Builder(this, CH_ALARM)
                        .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                        .setContentTitle("Auto-Reparatur fehlgeschlagen")
                        .setContentText(msg)
                        .setStyle(new Notification.BigTextStyle().bigText(msg))
                        .setContentIntent(openApp(0))
                        .setAutoCancel(true);
                try { nm.notify(99, b.build()); } catch (Exception ignored) {}
            }
        });
    }

    private static int alarmId(String addr) { return 100 + (addr.hashCode() & 0xff); }

    private void alarm(NotificationManager nm, BtState.Dev d, String who) {
        if (nm == null) return;
        Notification.Builder b = new Notification.Builder(this, CH_ALARM)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("Verbindung getrennt")
                .setContentText(who + " – seit " + EventLog.fmtTime(System.currentTimeMillis()).substring(7))
                .setStyle(new Notification.BigTextStyle().bigText(who + " hat die Verbindung verloren, obwohl Bluetooth an ist. "
                        + "Simple Device Connect verbindet automatisch neu."))
                .setContentIntent(openApp(1))
                .setAutoCancel(true);
        try { nm.notify(alarmId(d.addr), b.build()); } catch (Exception ignored) {}
    }

    private PendingIntent openApp(int tab) {
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra("tab", tab);
        i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, tab, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification runNotif(String text) {
        return new Notification.Builder(this, CH_RUN)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("Simple Device Connect aktiv")
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(openApp(0))
                .build();
    }

    private void updateRunNotif(List<BtState.Dev> s) {
        StringBuilder sb = new StringBuilder();
        int con = 0;
        for (BtState.Dev d : s) {
            if (d.connected()) con++;
            if (sb.length() > 0) sb.append("  ");
            String tag = "L".equals(d.side) ? "L" : "R".equals(d.side) ? "R" : shortName(d.name);
            sb.append(tag).append(d.connected() ? " ✓" : " ✗");
        }
        String text;
        if (s.isEmpty()) text = "Noch kein Hörgerät zugeordnet";
        else if (!BtState.get(this).btOn()) text = "Bluetooth ist aus";
        else text = con + "/" + s.size() + " verbunden   " + sb;
        NotificationManager nm = getSystemService(NotificationManager.class);
        try { if (nm != null) nm.notify(NOTIF_ID, runNotif(text)); } catch (Exception ignored) {}
    }

    private static String shortName(String n) {
        if (n == null) return "?";
        return n.length() > 8 ? n.substring(0, 8) : n;
    }

    static void createChannels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel run = new NotificationChannel(CH_RUN, "Wächter läuft", NotificationManager.IMPORTANCE_LOW);
        run.setDescription("Dauerhafte Anzeige, solange die Überwachung läuft");
        run.setShowBadge(false);
        NotificationChannel al = new NotificationChannel(CH_ALARM, "Verbindungsabbruch", NotificationManager.IMPORTANCE_HIGH);
        al.setDescription("Meldung, wenn ein Hörgerät die Verbindung verliert");
        al.enableVibration(true);
        nm.createNotificationChannel(run);
        nm.createNotificationChannel(al);
    }
}
