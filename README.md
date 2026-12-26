# 2H4Y SECNET — Linux (AppImage)

Netzwerk-Sicherheits-Tool (Electron). 2HARD4YOU · Mittelthüringen 777. Rein defensiv, eigenes Netz / Ziele mit Erlaubnis.

## Module
- **Übersicht:** Schnittstelle, IP/MAC/Subnetz, Gateway (ip route), DNS (/etc/resolv.conf), Internet-Latenz, öffentliche IP.
- **Geräte:** Ping-Sweep + ARP (/proc/net/arp, ip neigh), Hersteller, Name, Latenz; neue Geräte markiert.
- **Scanner:** Port-Scanner pro Host — Top 20 / Top 100 / 1–1024 / eigener Bereich, Diensterkennung + Banner, einstellbares Tempo.
- **WLAN:** Netze via nmcli mit Verschlüsselungs-Ampel und Signal.
- **Web-Scan:** xray (linux_amd64 mitgeliefert) gegen eine URL, HTML-Bericht; Testerlaubnis-Haken Pflicht.
- **Daten:** RX/TX + Live-Rate aus /proc/net/dev. **Update-Funktion** + Auto-Build.

## Start
**Debian/Ubuntu/Mint:** `.deb` per Doppelklick (Software-Center) oder `sudo apt install ./2H4Y-SECNET-*.deb`. **Andere Distros:** AppImage + `install.sh` in einen Ordner, dann `chmod +x install.sh && ./install.sh` (Menüeintrag + Icon). Für WLAN-Scan wird NetworkManager (nmcli) genutzt.

## Build
Push auf `secnet-linux` → GitHub Actions lädt das xray-linux-Binary, baut die AppImage, Release `secnetlinux-<N>`.
