package de.meinetermine.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Hintergrunddienst: teilt den Kalender im Heim-WLAN, auch wenn die App geschlossen ist.
 * Fester Port, Anmeldung per NSD (mDNS), Zugriff nur mit dem Schlüssel aus dem QR-Code.
 * Die Daten kommen aus den SharedPreferences, damit der Dienst auch nach einem Neustart weiß, was er teilt.
 */
public class SyncService extends Service {

    public static final int PORT = 47321;
    private static final String PREFS = "jasmin_sync";
    private static final String CHANNEL = "teilen";
    private static final int NOTIF_ID = 4711;

    private ServerSocket server;
    private Thread thread;
    private NsdManager.RegistrationListener regListener;

    // ---------- Konfiguration ----------
    static void saveConfig(Context ctx, boolean on, String id, String token, String json) {
        SharedPreferences.Editor e = ctx.getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        e.putBoolean("on", on);
        if (id != null) e.putString("id", id);
        if (token != null) e.putString("token", token);
        if (json != null) e.putString("json", json);
        e.apply();
    }

    static void saveJson(Context ctx, String json) {
        ctx.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("json", json).apply();
    }

    static boolean isOn(Context ctx) {
        return ctx.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("on", false);
    }

    static void start(Context ctx) {
        Intent i = new Intent(ctx, SyncService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i);
        else ctx.startService(i);
    }

    static void stop(Context ctx) {
        ctx.stopService(new Intent(ctx, SyncService.class));
    }

    // ---------- Dienst ----------
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startInForeground();
        if (!isOn(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startServer();
        register();
        return START_STICKY;
    }

    private void startInForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Kalender teilen", NotificationManager.IMPORTANCE_MIN);
            ch.setDescription("Zeigt an, dass dein Kalender im WLAN mit deinem Partner geteilt wird");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setColor(0xFFE84A8A)
            .setContentTitle("Kalender wird im WLAN geteilt 💞")
            .setContentText("Dein Partner sieht deine Termine, wenn ihr im gleichen WLAN seid.")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setContentIntent(pi)
            .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private synchronized void startServer() {
        if (server != null && !server.isClosed()) return;
        try {
            ServerSocket s = new ServerSocket();
            s.setReuseAddress(true);
            try {
                s.bind(new InetSocketAddress(PORT));
            } catch (Exception busy) {
                s.close();
                s = new ServerSocket(0);
            }
            server = s;
            thread = new Thread(this::serve, "jk-sync-server");
            thread.setDaemon(true);
            thread.start();
        } catch (Exception ignored) {
        }
    }

    private void register() {
        if (server == null) return;
        NsdManager nsd = (NsdManager) getSystemService(Context.NSD_SERVICE);
        if (regListener != null) {
            try { nsd.unregisterService(regListener); } catch (Exception ignored) {}
        }
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName("JasminKalender-" + p.getString("id", "x"));
        info.setServiceType(SyncPlugin.SERVICE_TYPE);
        info.setPort(server.getLocalPort());
        regListener = new NsdManager.RegistrationListener() {
            public void onServiceRegistered(NsdServiceInfo s) {}
            public void onRegistrationFailed(NsdServiceInfo s, int e) {}
            public void onServiceUnregistered(NsdServiceInfo s) {}
            public void onUnregistrationFailed(NsdServiceInfo s, int e) {}
        };
        try { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener); } catch (Exception ignored) {}
    }

    private void serve() {
        ServerSocket s = server;
        while (s != null && !s.isClosed()) {
            try (Socket c = s.accept()) {
                c.setSoTimeout(5000);
                BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                String requestLine = in.readLine();
                String token = null;
                String line;
                while ((line = in.readLine()) != null && !line.isEmpty()) {
                    int i = line.indexOf(':');
                    if (i > 0 && line.substring(0, i).trim().equalsIgnoreCase("X-Token")) token = line.substring(i + 1).trim();
                }
                SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
                String hostToken = p.getString("token", null);
                int code;
                String body;
                if (requestLine == null || !requestLine.startsWith("GET /termine")) { code = 404; body = "{}"; }
                else if (hostToken == null || !hostToken.equals(token)) { code = 403; body = "{}"; }
                else { code = 200; body = p.getString("json", "[]"); }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                OutputStream out = c.getOutputStream();
                out.write(("HTTP/1.1 " + code + " OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: "
                    + bytes.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                out.write(bytes);
                out.flush();
            } catch (Exception ignored) {
            }
            s = server;
        }
    }

    @Override
    public void onDestroy() {
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        server = null;
        if (regListener != null) {
            try { ((NsdManager) getSystemService(Context.NSD_SERVICE)).unregisterService(regListener); } catch (Exception ignored) {}
            regListener = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
