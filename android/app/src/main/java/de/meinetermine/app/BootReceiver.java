package de.meinetermine.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Startet das Teilen nach einem Neustart oder App-Update wieder. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (SyncService.isOn(context)) {
            try { SyncService.start(context); } catch (Exception ignored) {}
        }
    }
}
