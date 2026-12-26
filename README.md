# 2H4Y // STICKDOC

Werkzeugkasten für den USB-Stick – 2HARD4YOU // MITTELTHÜRINGEN 777.
PowerShell für Windows 10/11, Kategorien statt Einzeltools.

| Menü | Inhalt |
|---|---|
| 1 Allgemeine Fehlerbehebung | Systembericht, SFC, DISM, Laufwerk prüfen, Netzwerk-Reset, Windows Update reparieren, Temp, Problem-Treiber, Ereignisprotokoll |
| 2 Start & Boot | BCD sichern, Bootreihenfolge / Fehler 1962, WinRE, Wiederherstellungspunkt, erweiterte Startoptionen, abgesicherter Modus |
| 3 Windows 10 | Vorbereitung, ISO von Microsoft (Media Creation Tool, Signatur geprüft), **bootfähiger Win10-Installationsstick mit Autoskript** (UEFI + BIOS, FAT32 mit geteiltem Abbild), **Rückkehr von Windows 11 ohne Neuinstallation** (innerhalb der Frist), Frist verlängern, wieder entfernen |
| 4 2H4Y System (Linux) | eigene Linux-Umgebung (Branch `system`) in Windows als WSL installieren/starten/entfernen, auf den Stick spielen, Neustart ins Boot-System, **Stick-Start erzwingen**/aufheben |
| 5 Security – Microsoft | Defender-Status, Signaturen, Scans, Stick-Scan, **Defender Offline-Scan vor dem Windows-Start**, Microsoft Safety Scanner (Signatur geprüft), Bedrohungsverlauf, Autostart-Einträge, Firewall |
| 6 Autostart | geplante Aufgabe (SYSTEM) – läuft von allein bei jedem Windows-Start und/oder beim Einstecken eines Sticks; startet nie Code direkt vom Stick |
| 7 Update | holt die neueste `stickdoc-*`-Version von GitHub, prüft SHA-256, Einstellungen bleiben |

Benutzung: Release-ZIP auf die Wurzel des Sticks entpacken → `START.cmd`.
Unbeaufsichtigt: `StickDoc.ps1 -Run Check`, `-InstallAutostart`, `-RemoveAutostart`.

Jeder Push auf diesen Branch testet auf `windows-latest` und veröffentlicht ein Release `stickdoc-1.2.N`.
