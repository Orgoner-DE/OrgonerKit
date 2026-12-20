package de.h4y.hoerwaechter;

// Läuft über Shizuku mit Shell-Rechten (uid 2000) bzw. Root (uid 0).
interface ISysService {
    void destroy() = 16777114; // von Shizuku reserviert

    String info() = 1;
    String exec(String cmd, int timeoutSec) = 2;
    // profile: 21 = ASHA (HEARING_AID), 22 = LE Audio; action: connect | disconnect | allow | forbid | state
    String profileAction(String addr, int profile, String action) = 3;
}
