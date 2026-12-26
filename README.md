# 2H4Y NETMON — Windows

Netzwerkmonitor fürs eigene Netz als Windows-Programm (Electron, echter Netzwerkzugriff über Node).
2HARD4YOU · Mittelthüringen 777. Rein passiv, kein Login, kein Angriff.

## Funktionen
- **Übersicht:** Schnittstelle, eigene IP/MAC/Subnetz, Gateway, DNS, Internet-Test (Latenz), öffentliche IP.
- **Geräte:** Ping-Sweep des Subnetzes + ARP, pro Gerät IP/MAC/Hersteller/Name/Latenz/Rolle, Klick → Eigenschaften mit Portscan. Neue Geräte werden markiert.
- **Daten:** RX/TX und Live-Rate des aktiven Adapters.
- **Optionen:** Namen auflösen, Hinweis bei neuem Gerät, Timeout, parallele Pings (Tempo). Gespeichert.
- **Update-Funktion** + Auto-Build.

## Build
Jeder Push auf `netmon-win` baut den NSIS-Installer und veröffentlicht ihn als Release `netmonwin-<N>`.
