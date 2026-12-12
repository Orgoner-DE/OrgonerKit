package de.h4y.xraydroid;

/** Ein Befund des Funk-Wächters. */
public class Finding {
    public enum Level { INFO, WARN, ALERT }

    public final Level level;
    public final String title;
    public final String detail;
    public final long time;

    public Finding(Level level, String title, String detail) {
        this.level = level;
        this.title = title;
        this.detail = detail;
        this.time = System.currentTimeMillis();
    }

    public String tag() {
        switch (level) {
            case ALERT: return "[!!]";
            case WARN:  return "[! ]";
            default:    return "[ok]";
        }
    }
}
