# 2H4Y // DeskBlick

Sehen, was auf dem HP Mini los ist: auf seinem HDMI-Bildschirm, am zweiten PC oder am Handy.

**Download:** unter [Releases](https://github.com/Orgoner-DE/OrgonerKit/releases) mit dem Tag `deskblick-v…`: `DeskBlick-Setup-….exe` (Windows 10/11, 64 Bit) und `DeskBlick-….apk` (ab Android 8).

## Was es kann
- **Übersicht** im Vollbild auf dem HDMI-Bildschirm: ein Satz zur Lage, Prozessor, Speicher, Temperatur, Festplatte, Netz, laufende Programme, Windows-Fehler in Alltagssprache
- **Anschluss-Check:** erkennt, ob der Bildschirm am USB-C-Verteiler ein Bild bekommt, und sagt, woran es sonst liegt
- **Im WLAN zeigen:** Live-Bild und Übersicht am Handy, zweiten PC oder in jedem Browser. Nur ansehen, keine Fernsteuerung, Anmeldung per PIN, nur im eigenen Netz
- **HDMI-Eingang:** zeigt das Bild eines HDMI-Capture-Adapters (USB) unter Windows und Android
- **Update** aus der App heraus, Einstellungen bleiben

## Grenzen
- Der HDMI-Anschluss eines normalen USB-C-Verteilers ist ein Ausgang. Ein Bild vom HP über Kabel ins Handy oder in einen zweiten PC geht nur mit Capture-Adapter.
- Ohne Admin-Rechte zeigt Windows nicht auf jedem Rechner eine Temperatur an.
- Kopiergeschützte Videos und die Admin-Abfrage von Windows bleiben im übertragenen Bild schwarz.

## Bauen
Siehe `.github/workflows/deskblick.yml`. Android-Schlüssel (Alias `deskblick`) liegt nicht im Repo.

Enthält [libuvc](https://github.com/libuvc/libuvc) (BSD), [libusb](https://github.com/libusb/libusb) (LGPL 2.1, eigene .so), [Electron](https://www.electronjs.org) (MIT), Schrift Archivo (OFL), [qrcode-generator](https://github.com/kazuhikoarase/qrcode-generator) (MIT).
