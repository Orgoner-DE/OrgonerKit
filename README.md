# 2H4Y // SchichtWerk

G-Code-Slicer für Bambu Lab Drucker (Windows und Android), offline, auf Deutsch.

- Rechenkern: OrcaSlicers `libslic3r` als WebAssembly, gebaut von [Muon3D](https://github.com/Muon-3D/muon3d-slicer-engine) (v0.6.1; eine Zeile im Engine-Wirt korrigiert, damit er ohne `SharedArrayBuffer` startet, siehe `tools/build-data.py`)
- Profile und deutsche Texte: [OrcaSlicer](https://github.com/OrcaSlicer/OrcaSlicer)
- Lizenz: GNU AGPL-3.0-only (siehe `LICENSE`)

## Download

[Version 1.0.0](https://github.com/Orgoner-DE/OrgonerKit/releases/tag/schichtwerk-v1.0.0): `SchichtWerk-Setup-1.0.0.exe` (Windows 10/11, 64 Bit) und `SchichtWerk-1.0.0.apk` (ab Android 8).

## Bauen

```bash
npm ci
bash tools/fetch-engine.sh engine-dl
python3 tools/build-data.py engine-dl/x vendor/orca/OrcaSlicer_de.po vendor/orca/settings-catalogue.json www
node tools/build-web.mjs
node test/unit.mjs
ELECTRON=electron-v45.8.2-win32-x64.zip bash windows/build.sh
KEY=release.p12 KSPASS=... bash android/build.sh
```

Kein Produkt von Bambu Lab, OrcaSlicer oder Muon3D.
