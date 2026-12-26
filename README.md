# 2H4Y NETMON — Netzwerkmonitor (Android)

2HARD4YOU · Mittelthüringen 777. Überwacht das **eigene** WLAN — rein passiv, kein Login, kein Angriff.

## Funktionen
- **Übersicht:** Verbindung, SSID, Router-MAC, Band/Frequenz, Linkrate, Signal (live), eigene IP,
  Gateway, Subnetzmaske, DNS, Internet-Test (Latenz), öffentliche IP.
- **Geräte:** Scan des eigenen Subnetzes (Ping-Sweep + ARP). Pro Gerät: IP, MAC (soweit Android sie
  freigibt), Hersteller, Name (Reverse-DNS, optional), Latenz, Rolle. Tippen → **Eigenschaften** mit Portscan.
  Lernt die normalen Geräte und markiert neue (**NEU** + Benachrichtigung).
- **Datenverbrauch:** RX/TX gesamt seit Boot, Live-Rate ↓/↑.
- **Optionen / Eigenschaften:** Namen auflösen an/aus, Alarm bei neuem Gerät, Bildschirm anlassen,
  Timeout pro Gerät (200–1500 ms). Alles wird gespeichert.
- **Update-Funktion** (prüft die Releases dieses Repos, lädt & installiert) + Auto-Build.

## Grenzen (ehrlich)
Ohne Root sind manche Infos begrenzt: Android 10+ gibt fremde MAC-Adressen über `/proc/net/arp` oft
nicht mehr frei (dann bleibt die MAC leer), und die Latenz wird über TCP-Connect statt echtem ICMP-Ping
gemessen. Portscan läuft nur im eigenen, verbundenen Netz.

## Build / Download
Jeder Push auf `netmon` baut eine signierte APK und veröffentlicht sie als Release `netmon-<N>`. Android 7+ (minSdk 24).
