# 2H4Y // XRAY DROID

Android-Oberfläche (arm64) für den Web-Schwachstellenscanner **xray** von Chaitin Tech –
https://github.com/chaitin/xray · 2HARD4YOU · Mittelthüringen 777

## Funktionen
- **Web-Scan mit Crawler** (`webscan --basic-crawler`)
- **Web-Scan einzelne URL** (`webscan --url`)
- **Passiv-Proxy** auf `127.0.0.1:7777` (`webscan --listen`), CA-Zertifikat für HTTPS exportierbar
- **Service-Scan** `host:port` (`servicescan`, Modul über das zweite Feld, z. B. `tomcat`; xray-Standard: `weblogic`)
- Optional eigene Plugin-Auswahl (`--plugins xss,sqldet,…`)
- HTML-Berichte in der App ansehen, nach `Download/XrayDroid` exportieren, löschen
- **Läuft ohne Root**: offizielles glibc-Binary + mitgelieferter glibc-Loader (Debian bullseye, glibc 2.31); einzige Änderung am Binary: Config-Suche `/proc/self/exe` → `/proc/self/cwd`, damit `xray.yaml` im beschreibbaren App-Ordner liegen darf
- **DNS-Brücke**: lokaler Proxy, über den Android die Hostnamen auflöst (das Linux-Binary findet auf Android keine `/etc/resolv.conf`)
- **Update-Funktion**: Button + automatische Prüfung (alle 12 h) gegen die Releases `xray-droid-*` dieses Repos, Download & Installation direkt aus der App; fester Signaturschlüssel → Einstellungen und Berichte bleiben erhalten
- Bildschirm bleibt während des Scans an (Wakelock)

## Funk-Wächter / Funk-Monitor (WLAN · Mobilfunk · LTE)

Zweiter Menüpunkt in der App: **⌁ Funk-Wächter (WLAN/LTE)**. Rein **passiv** – beobachtet, erkennt Muster, warnt; greift nicht ins Funknetz ein. Läuft als **Vordergrund-Dienst** dauerhaft im Hintergrund weiter, auch während ein xray-Scan läuft („Scan läuft live mit"). Auffälligkeiten kommen sofort als Benachrichtigung mit Vibration und stehen oben in der Warn-Liste.

**WLAN-Erkennung (ohne Root, heuristisch):**
- Evil-Twin / Fake-AP: gleiche SSID offen UND verschlüsselt, oder eine bekannte SSID wechselt die Verschlüsselung
- gleiche SSID von auffällig vielen Access Points (Mesh/Firma sind normal → nur Hinweis)
- Beacon-/Karma-Flut (plötzlich viele Netze)
- offene, sehr starke „Gratis"-Köder, WPS aktiv

**Mobilfunk-Erkennung (IMSI-Catcher-Indizien, heuristisch):**
- erzwungener Downgrade 4G/5G → 2G/3G (klassisches Catcher-Zeichen)
- einzelne sehr starke Zelle ohne Nachbarzellen
- Zellwechsel, obwohl der Standort stabil wirkt
- neue, bisher unbekannte Zelle mit sehr starkem Signal

**RF-Aufteilung / Lagebild:** je Durchlauf im Protokoll die Verteilung der WLANs nach Verschlüsselung (WPA3/WPA2/offen …) und Band (2,4 GHz / 5 GHz / 6 GHz) sowie die aktive Mobilfunk-Generation, Signalstärke und Nachbarzahl.

**Netze – „warum angreifbar" (Button „Netze"):** pro sichtbarem WLAN eine Ampel (grün/gelb/rot) mit Risiko-Punkten und Klartext-Begründung plus Gegenmaßnahme – offen/WEP mitlesbar, WPA(1) veraltet, WPS per Pixie-Dust angreifbar, Standard-SSID verrät Modell/Werkspasswort. Dazu Hersteller (aus BSSID-OUI bzw. SSID), Kanal/Band, Pegel und grobe Entfernung. Rein passive Bewertung dessen, was der Scan zeigt – kein Angriff, kein Verbinden, kein Passwort-Test.

**Geräte-Wächter (Button „Geräte" + Live-Alarm):** scannt das eigene WLAN (Ping-Sweep des eigenen Subnetzes + ARP-Cache), lernt die normalen Geräte und meldet ein neues/unbekanntes Gerät als Alarm – zeigt IP, MAC (soweit Android sie freigibt) und Hersteller. Nur das eigene, verbundene Netz; kein Login, kein Eingriff.

**Lagekarte (Button „Karte"):** offline, selbst gezeichnet mit dem Android-Canvas (kein Karten-Server, keine externe Engine → keine Lizenz-/Performance-Last). Zeigt die eigenen Messpunkte und die signalgewichtet geschätzten Sender-Positionen (Wardriving), filterbar nach WLAN / 2G / 3G / 4G / 5G. Ehrlich: Android gibt keine echten Mast-Koordinaten heraus – die Positionen sind Schätzungen aus der Signalstärke und werden mit mehr Messpunkten aus verschiedenen Richtungen genauer.

**Spuren / Stealth:** Lokal-Modus (die App macht keine Netz-/Update-Abfragen mehr), Direktsprung zu WLAN-MAC-Randomisierung und **Funkstille (Flugmodus)**, Protokoll und Lern-Basis jederzeit löschbar. Bericht als HTML nach `Download/XrayDroid`.

**Lern-Basis:** der Monitor merkt sich stabile, gesicherte Netze und bekannte Zellen und schlägt bei Abweichungen an; „Reset" vergisst sie wieder.

Nötige Rechte: Standort (Android gibt WLAN-Scan- und Zelldaten nur damit frei), Telefonstatus, Benachrichtigungen, Vordergrund-Dienst, Nearby-WiFi (Android 13+).

**Grenzen (ehrlich):** Ohne Root sieht eine Android-App keine Deauth-/Injection-Pakete und kann den Verschlüsselungs-Downgrade im Mobilfunk nicht direkt messen; MAC-Randomisierung kann die WLAN-Regeln aushebeln, Fehlalarme sind möglich. Android deckelt WLAN-Scans (Vordergrund ca. 4 pro 2 Minuten), bei sehr kurzem Intervall liefert das System zwischendurch zwischengespeicherte Ergebnisse. Der Monitor ist **Früh-Warnung, kein Beweis**. Angriffs-, Jamming- oder Catcher-Funktionen sind bewusst **nicht** enthalten. Gegen Mobilfunk-Ortung (IMSI/IMEI) hilft nur Flugmodus oder Gerät aus.

### Quellen & Lizenzen der recherchierten Vorbilder
Der Erkennungs-Code ist **eigenständig** mit den normalen Android-APIs (`WifiManager`, `TelephonyManager`) geschrieben. Als fachliche Vorlage für die Heuristik dienten:
- **AIMSICD** – Android IMSI-Catcher Detector, CellularPrivacy (GPL-3.0): https://github.com/CellularPrivacy/Android-IMSI-Catcher-Detector
- **Cell-Signal-Monitor** – modernes, root-freies/passives AIMSICD-Rebuild für Android 10–15 (GPL-3.0): https://github.com/568036925-glitch/Cell-Signal-Monitor
- **SnoopSnitch** (SRLabs, GPL-3.0) – Mobilfunk-Angriffserkennung (teils root/Qualcomm)
- Android-Doku zu WLAN-Scan-Drosselung und `NEARBY_WIFI_DEVICES`

> Hinweis: Diese Vorbilder stehen unter **GPL-3.0**. Ihr Code wurde **nicht** übernommen, damit XRAY DROID frei nutzbar bleibt. Würde man GPL-Code einbauen, müsste die ganze App unter GPL-3.0 gestellt werden.

## Installation
1. `XrayDroid.apk` aus dem neuesten Release `xray-droid-*` laden (oder ZIP entpacken).
2. Installation aus unbekannten Quellen erlauben, installieren.
3. Ziel eintragen, Testerlaubnis bestätigen, **Start**.

Voraussetzung: Android 10+ mit 64-Bit-ARM (arm64-v8a).

## Rechtliches
Nur gegen Systeme einsetzen, für die eine ausdrückliche Erlaubnis vorliegt (§ 202a ff. StGB).
Es gilt der Haftungsausschluss von xray, siehe `NOTICE-xray.md`.

## Build
GitHub Actions (`.github/workflows/xray-droid.yml`) lädt bei jedem Push das neueste
`xray linux_arm64`-Release, baut die signierte APK und veröffentlicht APK + ZIP als Release.
