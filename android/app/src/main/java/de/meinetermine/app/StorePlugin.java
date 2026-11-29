package de.meinetermine.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.activity.result.ActivityResult;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Speichert alle Daten der App sicher auf dem Handy:
 * 1) in den App-Einstellungen (übersteht jedes Update, wird von Android mitgesichert)
 * 2) als Sicherungsdatei in Download/JasminKalender (übersteht auch Deinstallieren)
 */
@CapacitorPlugin(name = "Store")
public class StorePlugin extends Plugin {

    private static final String PREFS = "jasmin_store";
    private static final String FILE_NAME = "Jasmin-Kalender-Sicherung.json";
    private static final String FOLDER = "JasminKalender";

    @PluginMethod
    public void get(PluginCall call) {
        String state = getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("state", null);
        JSObject ret = new JSObject();
        ret.put("state", state);
        call.resolve(ret);
    }

    @PluginMethod
    public void set(PluginCall call) {
        final String state = call.getString("state");
        if (state == null) { call.reject("Keine Daten"); return; }
        getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("state", state).apply();
        final boolean file = Boolean.TRUE.equals(call.getBoolean("file", true));
        new Thread(() -> {
            JSObject ret = new JSObject();
            ret.put("file", file && writeBackupFile(getContext(), state));
            call.resolve(ret);
        }).start();
    }

    /** Schreibt/überschreibt die Sicherungsdatei in Download/JasminKalender (ab Android 10 ohne Berechtigung). */
    private static boolean writeBackupFile(Context ctx, String state) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false;
        try {
            ContentResolver cr = ctx.getContentResolver();
            Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            String rel = Environment.DIRECTORY_DOWNLOADS + "/" + FOLDER + "/";
            Uri target = null;
            try (Cursor c = cr.query(collection, new String[]{MediaStore.Downloads._ID},
                MediaStore.Downloads.DISPLAY_NAME + "=? AND " + MediaStore.Downloads.RELATIVE_PATH + "=?",
                new String[]{FILE_NAME, rel}, null)) {
                if (c != null && c.moveToFirst()) {
                    target = Uri.withAppendedPath(collection, String.valueOf(c.getLong(0)));
                }
            }
            if (target == null) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, FILE_NAME);
                v.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                v.put(MediaStore.Downloads.RELATIVE_PATH, rel);
                target = cr.insert(collection, v);
            }
            if (target == null) return false;
            try (OutputStream os = cr.openOutputStream(target, "wt")) {
                if (os == null) return false;
                os.write(state.getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Sicherungsdatei auswählen (z. B. nach Neuinstallation) und Inhalt zurückgeben. */
    @PluginMethod
    public void pickBackup(PluginCall call) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream"});
        startActivityForResult(call, i, "onPicked");
    }

    @ActivityCallback
    private void onPicked(PluginCall call, ActivityResult result) {
        if (call == null) return;
        if (result.getResultCode() != android.app.Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) {
            call.reject("abgebrochen", "CANCELED");
            return;
        }
        Uri uri = result.getData().getData();
        try (InputStream is = getContext().getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while (is != null && (n = is.read(buf)) > 0) bo.write(buf, 0, n);
            JSObject ret = new JSObject();
            ret.put("text", bo.toString("UTF-8"));
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Datei konnte nicht gelesen werden: " + e.getMessage());
        }
    }
}
