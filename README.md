# 2H4Y // BLAUZAHN

Oberfläche zum Suchen, Erkennen und Orten von Bluetooth-Geräten. Für Android, Windows und mit einem ESP32 als zweitem Empfänger.

- Download und Flash-Seite: <https://orgoner-de.github.io/blauzahn/>
- Android ab 8.0, Windows 10/11 (64 Bit), ESP32, ESP32-S3, ESP32-C3, ESP32-C6

## Was es kann

- Sucht Bluetooth LE und klassisches Bluetooth gleichzeitig
- Radar mit geschätztem Abstand (die Richtung ist zufällig, Bluetooth verrät sie nicht)
- Erkennt Geräteart und Hersteller, markiert Tracker (Find My, SmartTag, Tile, Chipolo, Google)
- „Orten“: Anzeige und Ton werden schneller, je näher du kommst
- Eigene Gerätenamen, Suche, Filter, Export als CSV und JSON
- Update-Funktion mit Prüfsumme, Einstellungen bleiben erhalten

Blauzahn hört zu. Es stört keine Geräte und koppelt nur auf Knopfdruck.

## Aufbau

| Ordner | Inhalt |
|---|---|
| `ui/` | Die Oberfläche, überall dieselbe. `bt.js` dekodiert die Funkpakete |
| `android/` | App-Hülle und Scan in Java |
| `windows/` | Programm in C# (.NET Framework 4.8, WebView2) und NSIS-Setup |
| `esp/` | Firmware für ESP-IDF 5.4 |
| `web/` | Projekt- und Flash-Seite |
| `test/` | Tests für Dekoder, Gerätetabelle, Oberfläche, Emulator |

## ESP32-Protokoll

115200 Baud oder HTTP auf `192.168.4.1`, eine JSON-Zeile je Meldung. Nutzdaten stehen als Hex, damit nichts maskiert werden muss.

```
{"t":"d","k":"le","a":"c00102030405","r":-61,"at":1,"cn":1,"p":"020106…"}   Gerät mit Rohdaten
{"t":"d","k":"br","a":"…","r":-48,"c":2360340,"nx":"4254…"}                  klassisch, mit Klasse und Name
{"t":"r","k":"le","a":"c00102030405","r":-50}                               nur neue Signalstärke
```

Befehle: `{"cmd":"hello"}`, `{"cmd":"scan","on":1,"le":1,"br":1}`, `{"cmd":"clear"}`. Nur über USB: `{"cmd":"wifi","on":0}`, `{"cmd":"ap","ssid":"…","pass":"…"}`.

## Neue Version

`VERSION` und die Nummer in `ui/app.js` erhöhen, `CHANGES.json` schreiben und mit `[release]` im Commit-Text pushen. GitHub Actions baut, testet, legt das Release an und schreibt das Ergebnis in den Branch `blauzahn-dist`. Danach dessen `version.json` und `firmware/` nach `orgoner-de.github.io/blauzahn/` kopieren.

## Herkunft

Hersteller- und Dienstnummern aus [bluetooth-numbers](https://github.com/koenvervloesem/bluetooth-numbers) (MIT), Schrift Saira Semi Condensed (OFL), [usb-serial-for-android](https://github.com/mik3y/usb-serial-for-android) (MIT), [ESP Web Tools](https://github.com/esphome/esp-web-tools) (Apache-2.0).
