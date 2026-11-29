# Jasmin Kalender – Android-App

Einfache, kostenlose Kalender-App fürs Android-Handy – in Pink und Weiß, mit kurzer Anleitung beim ersten Start:

- Monatsübersicht: Tage mit Terminen haben einen Punkt, Tag antippen zeigt dessen Termine

- Termin eintragen (Was, Datum, Uhrzeit, Ort)
- **Erinnerung als Benachrichtigung** 15 Min., 1 Std. (Standard) oder 1 Tag vorher – auch wenn die App zu ist und nach einem Neustart
- **Termine per Foto**: Terminzettel oder Kalenderseite fotografieren → Termine werden erkannt →
  zum Prüfen angezeigt („Im Foto gelesen: …“, unsichere gelb markiert) → alle auf einmal eintragen
- **Ganztägige Termine** (z. B. Kita geschlossen) mit Hinweis am Vortag 18 Uhr oder am Morgen 7 Uhr – oder ohne Erinnerung
- Termine jederzeit **ändern** (antippen) oder **löschen** (🗑️), Zurück-Knopf überall
- **Erinnerungston = Wecker-Ton** des Handys (änderbar in den Android-Einstellungen)
- **Handschrift:** „Text einfügen“ – mit Google Lens Text kopieren und einfügen
- **Kopplung mit dem Partner:** ⚙️ → QR-Code zeigen, Partner scannt ihn in seiner App →
  er sieht die Termine (lila), Abgleich automatisch im gleichen WLAN (beim Teilenden läuft dafür ein kleiner Hintergrunddienst)
- **Feiertage** automatisch je Bundesland (⚙️ → Feiertage)
- **Automatische Sicherung** auf dem Handy (auch Datei in Download/JasminKalender) – nach Neuinstallation wiederherstellen
- Alles läuft nur auf dem Handy: keine Kosten, kein Konto, keine fremden Server

## App installieren
1. Auf dem Handy die Seite **Releases** dieses Repositories öffnen:
   https://github.com/Kingbobo19/Zugang-Cloude-/releases/latest
2. **JasminKalender.apk** antippen → herunterladen → öffnen → „Installieren“.
3. Beim ersten Mal fragt Android, ob Apps aus dieser Quelle installiert werden dürfen → erlauben.
4. App öffnen → Benachrichtigungen erlauben.

Neue Version: genauso installieren – sie ersetzt die alte, Termine bleiben erhalten.

## Aufbau
- `www/` – die App selbst (HTML/JS), Texterkennung in `www/ocr/` (Tesseract.js, läuft offline)
- `android/` – Android-Hülle (Capacitor) mit Benachrichtigungen
- `.github/workflows/android-apk.yml` – baut bei jedem Push automatisch die APK und stellt sie unter Releases bereit

Hinweis: Der Signatur-Schlüssel (`android/app/meine-termine.keystore`) liegt bewusst im Repository,
damit jeder Build Updates über die alte Version installieren kann. Für eine private App ist das in Ordnung,
für den Play Store sollte er stattdessen als GitHub-Secret hinterlegt werden.
