# Paulines Welt – Android-APK + Windows-Setup

Baut aus dem Web-Spiel unter https://orgoner-de.github.io/paulines-welt/ eine Android-App.

- **Neuestes Windows-Setup (fester Link):** https://github.com/Orgoner-DE/OrgonerKit/releases/download/paulines-welt-latest/PaulinesWelt-Setup.exe
- **Neueste APK (fester Link):** https://github.com/Orgoner-DE/OrgonerKit/releases/download/paulines-welt-latest/PaulinesWelt.apk
- Paket `de.h4y.paulineswelt`, Android 7.0+, fester Signierschlüssel (`app/paulines-welt.keystore`) → Updates installieren über die alte Version, Spielstand und eigene Lieder bleiben.
- Die Spieldateien inkl. KI-Modell (MediaPipe Pose, Apache-2.0) werden beim Bau aus dem Pages-Repo geholt und unter `https://appassets.androidplatform.net/` ausgeliefert (sicherer Ursprung: Kamera, Speicher, KI).
- Kamera-Freigabe wird beim ersten Start der KI-Kamera abgefragt. Eigene Lieder über die Android-Dateiauswahl.
- Bau: bei jedem Push auf diesen Zweig, per Hand (workflow_dispatch) und stündlich automatisch, sobald `paulines-welt/version.json` eine neue Version hat.

- Windows-App: `desktop/` (Electron 33, NSIS-Installer, Kamera-Freigabe automatisch, springt bei angeschlossenem TV/zweitem Bildschirm automatisch dorthin, F11 = Vollbild).
- Smart-TV (Android): zweiter Bildschirm über HDMI/USB-C oder Miracast → Spiel läuft automatisch auf dem TV, Tablet wird Fernbedienung (4 Bahn-Tasten, Pause).
