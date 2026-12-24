package de.h4y.stufenlos;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
        boolean go = Intent.ACTION_BOOT_COMPLETED.equals(a) ? VolumeService.autostart(c) : VolumeService.wanted(c);
        if (go) {
            try { VolumeService.start(c); } catch (Exception ignored) {}
        }
    }
}
