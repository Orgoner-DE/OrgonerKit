# 2H4Y RC TANDEM

**2HARD4YOU // Mittelthüringen 777** — 1:10 RWD RC-Drift- & Tandem-Simulation.

Branch `rc-tandem` im Repo `OrgonerKit`. Web (Three.js) · Android (APK) · Windows (Setup .exe).

> **Spielen & Download:** https://orgoner-de.github.io/rc-tandem/
> **Update-Quelle:** https://orgoner-de.github.io/rc-tandem/version.json

## Features
- Echte RWD-Drift-Physik: Pacejka-Reifen (kombinierter Schlupf), Gewichtsverlagerung, Gyro-Gegenlenkung, Motor/ESC-Modell, Oberflächen (P-Tile/Teppich/Asphalt/Beton)
- **Lenkrad-Support** (Logitech G29/G923, Thrustmaster, Fanatec) + Gamepad über Gamepad-API, mit Kalibrier-Assistent, Deadzone & Lenkbereich
- Tandem Lead/Chase gegen KI, Wertung nach Winkel/Tempo/Nähe/Clipping
- 6 Strecken, 10 Karosserien, Werkstatt (Motor/Reifen/Gyro/Fahrwerk/Lenk-Kit/Übersetzung), Lack, Presets
- Reifenrauch, Driftspuren, Neon-Cyberpunk-Look, Touch-Steuerung
- **Update-Funktion**: Versionsanzeige + „Nach Update suchen" gegen `version.json`; Einstellungen/Speicherstand bleiben erhalten

## Struktur
```
src/        index.html, app.js, three.min.js (Spiel-Quelle)
build/      inline.js  -> baut Offline-Single-File
win/        launcher.c (nativer Launcher), setup.nsi (NSIS), icon
android/    AndroidManifest, MainActivity (WebView), res, build.sh (no-Gradle)
```

## Build

**Offline-Single-File (Web):**
```
node build/inline.js out/2H4Y-RC-TANDEM.html
```

**Android-APK (no-Gradle, Debian-Tools):**
```
node build/inline.js android/assets/game.html
cd android && bash build.sh          # aapt + javac + dx + zipalign + apksigner
```
Signatur mit festem Keystore `2h4y-rctandem.keystore` (NICHT im Repo — separat sicher aufbewahren),
alias `rctandem`. Gleicher Schlüssel = Updates installieren sich über die alte Version, Spielstand bleibt.

**Windows-Setup (.exe) auf Linux:**
```
node build/inline.js win/game.html
cd win
x86_64-w64-mingw32-windres launcher.rc -O coff -o launcher_res.o
x86_64-w64-mingw32-gcc -O2 -mwindows launcher.c launcher_res.o -o TandemLauncher.exe -lws2_32 -lshlwapi
makensis setup.nsi
```
Der Launcher startet einen lokalen Mini-HTTP-Server (http-Origin → persistenter Speicherstand) und
öffnet Edge/Chrome im App-Fenster mit eigenem Profil (Lenkrad/Gamepad, latenzarm).

## Version
8.2.1 · 2026-12-27 · Install-Fix: Android targetSDK 34, portable Windows-.exe (Spiel eingebettet, ohne Setup)
8.2.0 · 2026-12-27 · Eigene Karosserie-Silhouetten + Lack-Glanz (Clearcoat)
8.1.0 · 2026-12-27 · Grafik-Upgrade (HQ Low-Poly, Reflexionen, Tiefe)
8.0.0 · 2026-12-26 · kompletter Neubau
