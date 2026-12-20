package de.h4y.hoerwaechter;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Startet den Wächter nach Neustart oder App-Update wieder, wenn er eingeschaltet war. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
        if (!Prefs.monitorOn(c)) return;
        if (!BtState.get(c).hasConnectPerm()) return;
        WatchService.start(c);
    }
}
