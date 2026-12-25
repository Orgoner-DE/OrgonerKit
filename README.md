# 2H4Y // HOMECENTER

Windows-Programm (10/11, 64 Bit) für Hama- und andere WLAN-IP-Kameras plus Hama-Smart-Home-Steckdosen und -Lampen. Läuft komplett im Heimnetz.

**Download (fester Link):** https://raw.githubusercontent.com/Orgoner-DE/OrgonerKit/homecenter/2H4Y-HomeCenter-Setup.exe

- Live-Ansicht: RTSP (H.264/H.265, TCP und UDP) und MJPEG, Hardware-Decoder, kein Zwischenspeicher
- „Automatisch“ wechselt bei schwachem WLAN auf den kleinen Stream und später zurück
- WLAN-Suche, ONVIF, Schwenken/Zoom, Foto, Aufnahme ohne Umrechnen, Ton, Funk-Check
- Tuya-Protokoll 3.3 und 3.4 lokal, mit lokalem Schlüssel
- Passwörter liegen verschlüsselt (Windows DPAPI) in `%APPDATA%\2H4Y HomeCenter`
- Update-Knopf: liest `version.json` aus diesem Branch und prüft die SHA-256-Summe

Bauen unter Linux: `mono-mcs nsis binutils-mingw-w64-x86-64`, dann `./release.sh 1.0.1 "Was ist neu"` und den Branch hochladen.

Kein offizielles Produkt der Hama GmbH.
