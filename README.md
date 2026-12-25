# PIXIE LAB 777 — APK

WPS/Pixie-Dust Lern-Simulation als Android-App (WebView um das Spiel). 2HARD4YOU · Mittelthüringen 777.

**Was es ist:** ein Lern-Lab an *erfundenen* Routern — zeigt, warum WPS mit schwachen
Zufallszahlen angreifbar ist („Pixie-Dust"), und lässt dich das Netz absichern
(WPS aus, WPA3, eigenes Passwort, Firmware aktuell).

**Was es nicht ist:** kein echtes WLAN, kein echter Angriff, kein lauffähiger Exploit — reine Simulation.

## Build / Download
Jeder Push auf `pixielab-apk` baut eine signierte APK und veröffentlicht sie als Release
`pixielabapk-<N>`. Update-Funktion eingebaut (prüft die Releases dieses Repos, lädt & installiert).
Fester Signaturschlüssel → Updates installieren über die alte Version. Android 7+ (minSdk 24).

## Quellcode
- `app/src/main/assets/index.html` — das Spiel (ein HTML-File, offline)
- `app/src/main/java/de/h4y/pixielab/MainActivity.java` — WebView-Hülle + JS-Brücke
- `app/src/main/java/de/h4y/pixielab/Updater.java` — Update über GitHub-Releases
