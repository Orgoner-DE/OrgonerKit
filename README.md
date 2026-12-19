# PIXIE LAB 777 — WPS/Pixie-Dust Lern-Simulation

2HARD4YOU · Mittelthüringen 777. Windows-Programm (.exe), baut über GitHub Actions.

**Was es ist:** ein Lern-Lab, das an *erfundenen* Routern zeigt, warum WPS mit schwachen
Zufallszahlen angreifbar ist („Pixie-Dust"), und dich dann das Netz absichern lässt
(WPS aus, WPA3, eigenes Passwort, Firmware aktuell).

**Was es nicht ist:** kein echter Angriff, kein echtes WLAN, kein lauffähiger Exploit.
Reine Simulation mit Platzhalter-Daten — zum Verstehen und Vorführen, ohne Einbruch.

## Build / Download
Jeder Push auf den Branch `pixielab` baut eine signierte NSIS-Installer-`.exe` und
veröffentlicht sie als Release `pixielab-<N>`. Update-Funktion ist eingebaut
(prüft die Releases dieses Repos).

## Schutz in echt
WPS im Router abschalten · auf WPA3 stellen · Standard-/Admin-Passwort ändern · Firmware aktuell halten.
