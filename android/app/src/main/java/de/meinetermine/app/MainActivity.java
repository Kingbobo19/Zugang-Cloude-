package de.meinetermine.app;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    /** Kanal für Erinnerungen: klingelt mit dem Wecker-Ton des Handys. */
    public static final String CHANNEL_ID = "erinnerung_wecker";

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(TextReaderPlugin.class);
        registerPlugin(SyncPlugin.class);
        registerPlugin(StorePlugin.class);
        super.onCreate(savedInstanceState);
        createReminderChannel();
        createHintChannel();
        if (SyncService.isOn(this)) {
            try { SyncService.start(this); } catch (Exception ignored) {}
        }
    }

    /** Kanal für ganztägige Termine: normaler Hinweis-Ton mit Popup. */
    private void createHintChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel("hinweise") != null) return;
        NotificationChannel ch = new NotificationChannel("hinweise", "Hinweise (ganzer Tag)", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Hinweis am Vortag oder am Morgen für ganztägige Termine, z. B. Kita geschlossen");
        ch.enableVibration(true);
        ch.enableLights(true);
        ch.setLightColor(0xFFE84A8A);
        nm.createNotificationChannel(ch);
    }

    private void createReminderChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) return;
        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (sound == null) sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        if (sound == null) sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Termin-Erinnerungen", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Erinnerung vor deinen Terminen (Ton wie der Wecker)");
        ch.setSound(sound, new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build());
        ch.enableVibration(true);
        ch.setVibrationPattern(new long[]{0, 600, 300, 600, 300, 600});
        ch.enableLights(true);
        ch.setLightColor(0xFFE84A8A);
        nm.createNotificationChannel(ch);
    }
}
