# 2H4Y // AUTO-INSTALL

Windows-Programm (Setup.exe) – 2HARD4YOU // MITTELTHÜRINGEN 777.
Macht von Windows aus einen USB-Stick zum bootfähigen **Windows-10-Installationsstick mit Autoskript**:

1. Stick wählen → **FAT32 formatieren** (bis 32 GB, Windows-Grenze)
2. **StickDoc** (Werkzeugkasten) aufspielen
3. **Windows 10 ISO** direkt von Microsoft laden – oder eigene ISO
4. Installationsdateien + `autounattend.xml` (Sprache, Lizenzvertrag, Edition Pro/Home, Datenschutz, Konto automatisch)
5. optional **2H4Y System** (eigenes Linux mit Menü) – das Startmenü startet dann automatisch das Windows-Setup
6. optional **Vollautomatik für diesen PC**: dessen Windows-Platte wird an ihrer Kennung erkannt; im Setup wird sie nach 20 s Warnung ohne Klick neu eingerichtet (diskpart → DISM → bcdboot), nur einmal. Andere PCs: normales Setup.

- `app/AutoInstall.cs` – Fenster (C# 5, .NET Framework 4, ohne Zusatzpakete), Update-Funktion über GitHub (`autoinstall-*`)
- `engine/AutoInstall.ps1` – die eigentliche Arbeit; nutzt StickDoc (`W7`, `W3`, `L6`) vom frisch bespielten Stick
- `installer/setup.nsi` – NSIS-Installer (Startmenü, Desktop, Deinstallation, stilles Update `/S /RUN`)

CI (`windows-latest`): Kompilieren, Stick auf virtueller Platte bauen, **Vollautomatik echt gegen eine virtuelle Ziel-Festplatte ausführen**, fremde Platte bleibt unberührt, Installer still installieren/starten/deinstallieren, Release.
