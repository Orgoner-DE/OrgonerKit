# 2H4Y SECNET — Windows

Sicherheits-Tool fürs eigene Netz (Electron). 2HARD4YOU · Mittelthüringen 777.
Vereint Netzwerkmonitor + WLAN-Scan + xray-Web-Scan. Rein defensiv, nur eigenes Netz / Ziele mit Erlaubnis.

## Module
- **Übersicht / Geräte / Daten / Optionen:** Netzwerkmonitor (Ping-Sweep, ARP, Ports, Gateway/DNS, Durchsatz).
- **WLAN:** Netze in Reichweite via netsh, mit Verschlüsselungs-Ampel und Signal (WPS ist über Windows nicht auslesbar).
- **Web-Scan:** xray (mitgeliefertes windows_amd64-Binary) gegen eine URL, HTML-Bericht; Testerlaubnis-Haken Pflicht.
- **Update-Funktion** + Auto-Build (NSIS-Installer).

## Build
Push auf `secnet-win` → GitHub Actions lädt das xray-windows-Binary, baut den Installer und
veröffentlicht ihn als Release `secnetwin-<N>`.
