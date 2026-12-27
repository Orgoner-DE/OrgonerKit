# 2H4Y // AUTO-INSTALL 2

Windows-Programm (Setup.exe) – 2HARD4YOU // MITTELTHÜRINGEN 777.
Macht von Windows aus einen USB-Stick zum bootfähigen **Windows-10-Installationsstick mit Autoskript**. Drei Felder: Stick, Pro/Home, ISO.

Ablauf (`engine/AutoInstall.ps1`, eigenständig, lädt keinen Code nach):

1. Stick prüfen (USB, nicht die Windows-Platte, ≥ 8 GB, nicht schreibgeschützt) – noch nichts verändert
2. ISO besorgen (vorhandene Win10-ISO in Downloads oder Download direkt von Microsoft, BITS mit Fortsetzen)
3. ISO prüfen (Windows-10-Abbild, Edition vorhanden, kein Windows 11, genug Platz)
4. **erst jetzt** formatieren: diskpart, MBR, aktiv, FAT32 (bis 32 GB), 3 Versuche
5. Setup-Dateien kopieren (robocopy)
6. nur die gewählte Edition exportieren, über 4 GB in `.swm` teilen; `autounattend.xml`; `bootsect` für alte BIOS-PCs; StickDoc als Zugabe (darf fehlen)
7. Prüfung: jede Datei gegen die ISO, Abbild lesbar, Teile < 4 GB, Startdateien vorhanden

CI (`windows-latest`): Kompilieren, Schutztests (Windows-Platte verweigert, Stick bei Fehler unberührt), **echte Windows-10-ISO von Microsoft** auf virtuellen 16-GB-Stick, zweiter Lauf mit vorhandener ISO, **Start in QEMU (UEFI + BIOS) mit Bildschirmfotos im Release**, Installer still installieren/starten/deinstallieren.

Vollautomatik und 2H4Y System: weiter in StickDoc (Kategorien W und L).
