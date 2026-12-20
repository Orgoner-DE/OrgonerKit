# 2H4Y Explorer

Dateimanager für Android im 2HARD4YOU-Stil: verwaltet alle Laufwerke (interner Speicher, SD-Karte, USB-OTG, System nur lesen).

**Version 1.0.0** · Paket `de.orgoner.explorer` · Android 7.0+ (API 24), Ziel-API 34

## Funktionen
- Laufwerks-Übersicht mit freiem/belegtem Speicher, Schnellzugriff, Favoriten
- Drei Ansichten: Liste, Raster (mit Vorschaubildern), Details (sortierbare Spalten)
- Kopieren, Verschieben, Löschen (mit Rückfrage), Umbenennen, Neuer Ordner/Datei
- Mehrfachauswahl (lange drücken), Zwischenablage über Ordner und Laufwerke hinweg
- ZIP erstellen und entpacken (mit Schutz vor „Zip Slip“)
- Suche (mehrere Begriffe, läuft im Hintergrund, abbrechbar)
- Text-Editor für kleine Textdateien, Öffnen mit/Teilen über andere Apps
- Eigenschaften inkl. Ordnergröße
- Anpassungen: Akzentfarbe, Hell/Dunkel/System, Ansicht, Raster- und Schriftgröße, Sortierung, versteckte Dateien, Vorschaubilder, Startordner
- Update-Funktion: prüft https://orgoner-de.github.io/explorer/version.json

## Aufbau
- `assets/index.html` – Oberfläche (WebView)
- `src/de/orgoner/explorer/FsCore.java` – plattformneutraler Datei-Kern (nur java.io)
- `src/de/orgoner/explorer/MainActivity.java` – Brücke `window.FX`, Laufwerke, Rechte, Vorschaubilder, Hintergrund-Aufgaben
- `src/de/orgoner/explorer/FxProvider.java` – lesender Datei-Provider zum Öffnen/Teilen
- `tools/Icon.java` – erzeugt das App-Icon

## Bauen
`KSPASS=… ./build.sh` (Android-SDK + JDK 17, Schlüssel `release.p12` – nicht im Repo).

## Tests
- `javac -d build-test src/de/orgoner/explorer/FsCore.java test/FsCoreTest.java && java -cp build-test FsCoreTest`
- `python3 test/ui_test.py` (Playwright, simuliertes Dateisystem aus `test/mock.js`)
