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

## Funk-Wächter (WLAN · Mobilfunk · LTE)
Passive Überwachung – erkennt und meldet, greift nicht ins Funknetz ein:
- **WLAN prüfen**: Evil-Twin (gleiche SSID, mehrere BSSIDs), Herabstufung eines bisher verschlüsselten Netzes auf offen, starke versteckte Netze
- **Funkzellen**: Serving-Zelle + Nachbarn; IMSI-Catcher-Heuristik (erzwungenes 2G, neue/überstarke Zelle, fehlende Nachbarn) – angelehnt an AIMSICD/SnoopSnitch
- **Spuren / Privatsphäre**: prüft MAC-Randomisierung und was das Gerät funkt, mit Einstellungs-Tipps zur Reduzierung des Funk-Fingerabdrucks
- **Live-Überwachung**: Vordergrund-Dienst, scannt alle 20 s weiter – auch während eines xray-Scans; WARN/ALERT landen als Benachrichtigung und im Protokoll (`files/guard/guard-log.txt`)

> Hinweis zur Technik: Ohne Root kann Android keine Deauth-/Injection-Pakete sehen und keinen Funkmast nachbauen. Der Wächter beobachtet die sichtbaren Netze/Zellen und warnt heuristisch – das sind Hinweise, kein Beweis. Angriffs-, Jamming- oder Catcher-Funktionen sind bewusst nicht enthalten.

## Funk-Monitor (Live, WLAN + Mobilfunk)

Eigener Menüpunkt **Funk-Monitor**. Läuft als Vordergrund-Dienst dauerhaft weiter, auch wenn die App im Hintergrund ist, und warnt per Benachrichtigung.

**WLAN-Erkennung (ohne Root, heuristisch):**
- Evil-Twin / Fake-AP: gleiche SSID offen UND verschlüsselt, oder bekannte SSID wechselt die Verschlüsselung
- gleiche SSID von auffällig vielen Access Points (Mesh/Firma sind normal → nur Hinweis)
- Beacon-/Karma-Flut (plötzlich viele Netze)
- offene, sehr starke „Gratis“-Köder, WPS aktiv

**Mobilfunk-Erkennung (IMSI-Catcher-Indizien, heuristisch):**
- erzwungener Downgrade 4G/5G → 2G/3G
- einzelne sehr starke Zelle ohne Nachbarzellen
- Zellwechsel, obwohl der Standort stabil wirkt
- neue, bisher unbekannte Zelle mit sehr starkem Signal

**Spuren / Stealth:** Lokal-Modus (keine Netz-/Update-Abfragen der App), Hinweise zu zufälliger WLAN-MAC, Protokoll und Lern-Basis löschbar. Berichte als HTML nach `Download/XrayDroid`.

**Grenzen (ehrlich):** Ohne Root sind Deauth- und Verschlüsselungs-Downgrade im Mobilfunk nicht direkt messbar, MAC-Randomisierung kann WLAN-Regeln aushebeln, Fehlalarme sind möglich. Der Monitor ist Früh-Warnung, kein Beweis. Grundlage sind die offenen Projekte AIMSICD/SnoopSnitch und Forschung zur Evil-Twin-Erkennung. Gegen Mobilfunk-Ortung hilft nur Flugmodus/Gerät aus.

Nötige Rechte: Standort (Android gibt WLAN-Scan und Zelldaten nur damit frei), Telefonstatus, Benachrichtigungen, Vordergrund-Dienst.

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
