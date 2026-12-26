# SIGNAL//NOISE

**2HARD4YOU // Mittelthüringen 777**

Asymmetrisches Cyber-Stealth-Strategiespiel. Zwei Rollen, ein Gebäude –
alles **simuliert**, keine echten Angriffe, keine echten Werkzeuge. Ein
Lernspiel über IT-Sicherheit (Red Team vs. Blue Team / SOC), im Geist von „5zehn".

## Spielprinzip

- **▲ Angreifer (Infiltrator / KITSUNE-7):** Eindringen, an der Kantine den
  Ausweis **KANTINE-07** klonen, damit Tür **B2-04** öffnen, an der Konsole die
  BadUSB-Payload starten, die **Flag** aus Serverraum B2 holen und über einen
  Ausgang wieder raus. Jede Aktion erzeugt **Rauschen**, das verzögert im SOC
  auftaucht. Kameras & Wachen meiden. Bei **Alarmstufe 3** ist Schluss.
- **◆ Verteidiger (SOC-Leitstand):** Verzögerter **Echo-Feed**, Weg
  rekonstruieren, **Fokus** ausgeben: Wache schicken, Rolling-Code rotieren
  (Klon ungültig), Köder-Leser, Tür härten (PIN+Karte), Segment isolieren,
  Kamera-Fokus, Echo zurückspulen. Alarmstufe 3 erreichen, bevor die Flag raus ist.

**Modi:** Solo (gegen KI), Duell (2 Spieler, 1 Gerät), Training ·
**Stufen:** Novize / Standard / Hardcore.

## Formate

| Plattform | Datei | Installation |
|---|---|---|
| Android | `SignalNoise-<ver>.apk` | APK sideloaden (unbekannte Quellen erlauben) |
| Windows | `SignalNoise-Setup-<ver>.exe` | Setup starten (Installation pro Benutzer, kein Admin nötig) |
| Web | `web/index.html` | im Browser öffnen, offline-fähig |

Download: **[Releases](../../releases)** (Tag-Präfix `signal-noise-`).

## Update-Funktion

Im Spiel unter **„Nach Updates suchen"** – prüft die GitHub-Releases, zeigt die
neueste Version und bietet den Download. Einstellungen und Bestzeiten bleiben
beim Update erhalten (localStorage).

## Selbst bauen

```bash
# Android-APK (Werkzeuge via apt: aapt apksigner zipalign dalvik-exchange, android-sdk-platform-23)
cd android && VER=1.0.0 KS=../keys/signal-noise.keystore KSPASS=... ./build_apk.sh

# Windows-Setup (Electron, kein Wine nötig)
cd windows && npm install
cp ../web/index.html app/index.html
npx electron-builder --win dir --x64 || true   # entpackte App
node patch_exe.js                               # Icon + Versionsinfo (resedit, reines JS)
makensis installer.nsi                          # Setup.exe
```

Der Build läuft auch automatisch per **GitHub Actions** (`.github/workflows/build.yml`)
bei jedem Push auf diesen Branch und veröffentlicht ein Release.

---
*Rein defensives Lernspiel. Es zeigt Angriffswege, damit man sie erkennen und absichern kann.*
