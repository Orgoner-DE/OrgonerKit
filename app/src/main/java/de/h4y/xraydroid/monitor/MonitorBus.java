package de.h4y.xraydroid.monitor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Zentrale, prozessweite Ablage für den Funk-Monitor.
 * Service schreibt Log-Zeilen und Warnungen hierher, die Oberfläche liest sie.
 * Bewusst einfach gehalten: ein Singleton, synchronisierte Listen, ein optionaler Listener.
 */
public final class MonitorBus {

    public static final int SEV_INFO = 0;
    public static final int SEV_WARN = 1;
    public static final int SEV_ALERT = 2;

    public static final class Alert {
        public final long time;
        public final int severity;
        public final String code;   // kurzer Kennzeichner, z. B. "EVIL_TWIN"
        public final String text;   // menschenlesbar, Deutsch

        public Alert(long time, int severity, String code, String text) {
            this.time = time;
            this.severity = severity;
            this.code = code;
            this.text = text;
        }
    }

    public interface Listener {
        void onLog(String line);
        void onAlert(Alert a);
        void onState(boolean running);
    }

    private static final MonitorBus I = new MonitorBus();
    public static MonitorBus get() { return I; }

    private final List<String> log = new ArrayList<>();
    private final List<Alert> alerts = new ArrayList<>();
    private List<Assess> assessments = new ArrayList<>();
    private volatile boolean running = false;
    private volatile Listener listener;

    private MonitorBus() {}

    /** Letzte Netz-Bewertungen (eine je sichtbarem WLAN), vom Detector gesetzt. */
    public synchronized void setAssessments(List<Assess> a) { assessments = a != null ? a : new ArrayList<>(); }

    public synchronized List<Assess> snapshotAssessments() { return new ArrayList<>(assessments); }

    public synchronized void setListener(Listener l) { this.listener = l; }

    public synchronized boolean isRunning() { return running; }

    public synchronized List<String> snapshotLog() { return new ArrayList<>(log); }

    public synchronized List<Alert> snapshotAlerts() {
        List<Alert> c = new ArrayList<>(alerts);
        Collections.reverse(c); // neueste zuerst
        return c;
    }

    public void setRunning(boolean r) {
        Listener l;
        synchronized (this) { running = r; l = listener; }
        if (l != null) l.onState(r);
    }

    public void log(String line) {
        Listener l;
        synchronized (this) {
            log.add(line);
            if (log.size() > 4000) log.subList(0, log.size() - 3200).clear();
            l = listener;
        }
        if (l != null) l.onLog(line);
    }

    public void alert(int severity, String code, String text) {
        Alert a = new Alert(System.currentTimeMillis(), severity, code, text);
        Listener l;
        synchronized (this) {
            alerts.add(a);
            if (alerts.size() > 1500) alerts.subList(0, alerts.size() - 1200).clear();
            l = listener;
        }
        if (l != null) l.onAlert(a);
    }

    public synchronized void clear() {
        log.clear();
        alerts.clear();
    }
}
