package de.meinetermine.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.util.Base64;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Texterkennung direkt auf dem Handy mit Google ML Kit (kostenlos, offline).
 * Gibt den Text zeilenweise zurück: Wörter, die auf gleicher Höhe stehen
 * (z. B. Tageszahl links und Eintrag rechts), landen in derselben Zeile.
 */
@CapacitorPlugin(name = "TextReader")
public class TextReaderPlugin extends Plugin {

    private static class Piece {
        final String text;
        final Rect box;
        Piece(String text, Rect box) { this.text = text; this.box = box; }
        int cy() { return box.centerY(); }
    }

    @PluginMethod
    public void read(PluginCall call) {
        String data = call.getString("image");
        if (data == null || data.isEmpty()) {
            call.reject("Kein Bild erhalten.");
            return;
        }
        Bitmap bmp;
        try {
            byte[] bytes = Base64.decode(data, Base64.DEFAULT);
            bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (Exception e) {
            bmp = null;
        }
        if (bmp == null) {
            call.reject("Das Bild konnte nicht geöffnet werden.");
            return;
        }

        final TextRecognizer recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        recognizer.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener(result -> {
                JSObject ret = new JSObject();
                ret.put("text", toRows(result));
                ret.put("raw", result.getText());
                call.resolve(ret);
                recognizer.close();
            })
            .addOnFailureListener(e -> {
                call.reject("Texterkennung fehlgeschlagen: " + e.getMessage());
                recognizer.close();
            });
    }

    private static String toRows(Text result) {
        List<Piece> pieces = new ArrayList<>();
        for (Text.TextBlock block : result.getTextBlocks()) {
            for (Text.Line line : block.getLines()) {
                Rect b = line.getBoundingBox();
                if (b != null && !line.getText().trim().isEmpty()) pieces.add(new Piece(line.getText().trim(), b));
            }
        }
        Collections.sort(pieces, (a, b) -> Integer.compare(a.cy(), b.cy()));

        List<List<Piece>> rows = new ArrayList<>();
        for (Piece p : pieces) {
            List<Piece> last = rows.isEmpty() ? null : rows.get(rows.size() - 1);
            if (last != null) {
                int sum = 0, hSum = 0;
                for (Piece q : last) { sum += q.cy(); hSum += q.box.height(); }
                int rowCy = sum / last.size();
                int rowH = Math.max(1, hSum / last.size());
                if (Math.abs(p.cy() - rowCy) <= Math.max(rowH, p.box.height()) * 0.55) {
                    last.add(p);
                    continue;
                }
            }
            List<Piece> row = new ArrayList<>();
            row.add(p);
            rows.add(row);
        }

        StringBuilder sb = new StringBuilder();
        for (List<Piece> row : rows) {
            Collections.sort(row, (a, b) -> Integer.compare(a.box.left, b.box.left));
            StringBuilder line = new StringBuilder();
            for (Piece p : row) {
                if (line.length() > 0) line.append("   ");
                line.append(p.text);
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }
}
