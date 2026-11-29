package de.meinetermine.app;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanner;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Kopplung zweier Handys im gleichen WLAN.
 * - Teilen (Jasmin): kleiner Server im Handy + Anmeldung im WLAN (NSD/mDNS).
 * - Koppeln (Partner): QR-Code scannen, Handy im WLAN finden, Termine abholen.
 * Ohne Internet, ohne fremde Server. Zugriff nur mit dem geheimen Schlüssel aus dem QR-Code.
 */
@CapacitorPlugin(name = "Sync")
public class SyncPlugin extends Plugin {

    private static final String SERVICE_TYPE = "_jasminkal._tcp.";

    private static volatile String sharedJson = "[]";
    private static volatile String hostToken = null;
    private static ServerSocket server;
    private static Thread serverThread;
    private static NsdManager.RegistrationListener regListener;
    private static String serviceName;

    // ---------------- QR-Code scannen (Google-Scanner, keine Kamera-Berechtigung nötig) ----------------
    @PluginMethod
    public void scanQr(PluginCall call) {
        GmsBarcodeScannerOptions options = new GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build();
        GmsBarcodeScanner scanner = GmsBarcodeScanning.getClient(getActivity(), options);
        scanner.startScan()
            .addOnSuccessListener(barcode -> {
                JSObject ret = new JSObject();
                ret.put("text", barcode.getRawValue());
                call.resolve(ret);
            })
            .addOnCanceledListener(() -> call.reject("abgebrochen", "CANCELED"))
            .addOnFailureListener(e -> call.reject("Scanner konnte nicht starten: " + e.getMessage()));
    }

    // ---------------- Teilen: Server starten ----------------
    @PluginMethod
    public void startHost(PluginCall call) {
        String token = call.getString("token");
        String id = call.getString("id", "x");
        String json = call.getString("json", "[]");
        if (token == null) { call.reject("Kein Schlüssel"); return; }
        hostToken = token;
        sharedJson = json;
        try {
            if (server == null || server.isClosed()) {
                server = new ServerSocket(0);
                serverThread = new Thread(SyncPlugin::serve, "jk-sync-server");
                serverThread.setDaemon(true);
                serverThread.start();
            }
            registerService(getContext(), "JasminKalender-" + id, server.getLocalPort());
            JSObject ret = new JSObject();
            ret.put("port", server.getLocalPort());
            ret.put("ip", wifiIp(getContext()));
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Teilen konnte nicht gestartet werden: " + e.getMessage());
        }
    }

    @PluginMethod
    public void setData(PluginCall call) {
        sharedJson = call.getString("json", "[]");
        call.resolve();
    }

    @PluginMethod
    public void stopHost(PluginCall call) {
        stopAll(getContext());
        call.resolve();
    }

    private static void stopAll(Context ctx) {
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        server = null;
        if (regListener != null) {
            try { ((NsdManager) ctx.getSystemService(Context.NSD_SERVICE)).unregisterService(regListener); } catch (Exception ignored) {}
            regListener = null;
        }
    }

    private static void registerService(Context ctx, String name, int port) {
        NsdManager nsd = (NsdManager) ctx.getSystemService(Context.NSD_SERVICE);
        if (regListener != null) {
            try { nsd.unregisterService(regListener); } catch (Exception ignored) {}
        }
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(name);
        info.setServiceType(SERVICE_TYPE);
        info.setPort(port);
        serviceName = name;
        regListener = new NsdManager.RegistrationListener() {
            public void onServiceRegistered(NsdServiceInfo s) { serviceName = s.getServiceName(); }
            public void onRegistrationFailed(NsdServiceInfo s, int e) {}
            public void onServiceUnregistered(NsdServiceInfo s) {}
            public void onUnregistrationFailed(NsdServiceInfo s, int e) {}
        };
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener);
    }

    private static void serve() {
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
                int code;
                String body;
                if (requestLine == null || !requestLine.startsWith("GET /termine")) { code = 404; body = "{}"; }
                else if (hostToken == null || !hostToken.equals(token)) { code = 403; body = "{}"; }
                else { code = 200; body = sharedJson; }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                OutputStream out = c.getOutputStream();
                out.write(("HTTP/1.1 " + code + " OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: "
                    + bytes.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                out.write(bytes);
                out.flush();
            } catch (Exception ignored) {
                // nächste Verbindung
            }
            s = server;
        }
    }

    // ---------------- Koppeln: Termine vom Partner-Handy holen ----------------
    @PluginMethod
    public void fetch(PluginCall call) {
        final String token = call.getString("token");
        final String id = call.getString("id", "");
        final String lastIp = call.getString("ip");
        final Integer lastPort = call.getInt("port");
        new Thread(() -> {
            // 1) Schnell: zuletzt bekannte Adresse
            if (lastIp != null && lastPort != null) {
                String json = get(lastIp, lastPort, token);
                if (json != null) { resolveFetch(call, json, lastIp, lastPort); return; }
            }
            // 2) Im WLAN suchen
            NsdServiceInfo found = discover(getContext(), "JasminKalender-" + id, 8000);
            if (found == null || found.getHost() == null) {
                call.reject("Nicht gefunden – sind beide Handys im gleichen WLAN und ist die App beim Partner geöffnet?", "NOT_FOUND");
                return;
            }
            String ip = found.getHost().getHostAddress();
            String json = get(ip, found.getPort(), token);
            if (json == null) { call.reject("Verbindung abgelehnt – bitte neu koppeln.", "DENIED"); return; }
            resolveFetch(call, json, ip, found.getPort());
        }).start();
    }

    private static void resolveFetch(PluginCall call, String json, String ip, int port) {
        JSObject ret = new JSObject();
        ret.put("json", json);
        ret.put("ip", ip);
        ret.put("port", port);
        call.resolve(ret);
    }

    private static String get(String ip, int port, String token) {
        HttpURLConnection con = null;
        try {
            String host = ip.contains(":") ? "[" + ip + "]" : ip;
            con = (HttpURLConnection) new URL("http://" + host + ":" + port + "/termine").openConnection();
            con.setConnectTimeout(2500);
            con.setReadTimeout(4000);
            con.setRequestProperty("X-Token", token);
            if (con.getResponseCode() != 200) return null;
            InputStream is = con.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private static NsdServiceInfo discover(Context ctx, String wantedName, long timeoutMs) {
        final NsdManager nsd = (NsdManager) ctx.getSystemService(Context.NSD_SERVICE);
        final Object lock = new Object();
        final NsdServiceInfo[] result = new NsdServiceInfo[1];
        final AtomicBoolean resolving = new AtomicBoolean(false);
        WifiManager wifi = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        WifiManager.MulticastLock mlock = wifi.createMulticastLock("jk-sync");
        mlock.setReferenceCounted(false);
        mlock.acquire();
        NsdManager.DiscoveryListener dl = new NsdManager.DiscoveryListener() {
            public void onStartDiscoveryFailed(String t, int e) { synchronized (lock) { lock.notifyAll(); } }
            public void onStopDiscoveryFailed(String t, int e) {}
            public void onDiscoveryStarted(String t) {}
            public void onDiscoveryStopped(String t) {}
            public void onServiceLost(NsdServiceInfo s) {}
            public void onServiceFound(NsdServiceInfo s) {
                if (!s.getServiceName().startsWith(wantedName)) return;
                if (!resolving.compareAndSet(false, true)) return;
                nsd.resolveService(s, new NsdManager.ResolveListener() {
                    public void onResolveFailed(NsdServiceInfo si, int e) { resolving.set(false); }
                    public void onServiceResolved(NsdServiceInfo si) {
                        synchronized (lock) { result[0] = si; lock.notifyAll(); }
                    }
                });
            }
        };
        try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, dl);
            synchronized (lock) {
                long end = System.currentTimeMillis() + timeoutMs;
                while (result[0] == null && System.currentTimeMillis() < end) {
                    lock.wait(Math.max(1, end - System.currentTimeMillis()));
                }
            }
        } catch (Exception ignored) {
        } finally {
            try { nsd.stopServiceDiscovery(dl); } catch (Exception ignored) {}
            mlock.release();
        }
        return result[0];
    }

    private static String wifiIp(Context ctx) {
        try {
            WifiManager wifi = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            int ip = wifi.getConnectionInfo().getIpAddress();
            if (ip == 0) return null;
            return InetAddress.getByAddress(new byte[]{(byte) ip, (byte) (ip >> 8), (byte) (ip >> 16), (byte) (ip >> 24)}).getHostAddress();
        } catch (Exception e) {
            return null;
        }
    }
}
