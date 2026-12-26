# 2H4Y // SYSTEM

Eigene Linux-Umgebung (Ubuntu 24.04, squashfs + Persistenz) mit Menü-Oberfläche – 2HARD4YOU // MITTELTHÜRINGEN 777.
Startet vom USB-Stick (UEFI mit Secure Boot, nach „BIOS-Start“ auch Legacy-BIOS) **und** läuft in Windows (WSL).

- Boot: shim → GRUB → Kernel → eigenes Initramfs → `system.sfs` (nur lesen) + `persist.img` (ext4, Änderungen) als Overlay → systemd → Menü auf tty1
- Persistenz wird beim ersten Start automatisch angelegt (1–2 GB); Ausschalten über Initramfs-Rückweg, damit der FAT32-Stick sauber bleibt
- Menü: Windows 10 laden · Boot-Doktor (Fehler 1962) · Virenscan (ClamAV, nur lesend) · Daten retten · Datenträger/SMART · Netzwerk/WLAN · Midnight Commander · Berichte · Speicher · **Stick-Start erzwingen** (fester UEFI-Eintrag „2H4Y Stick“ an erster Stelle, ohne Stick startet Windows) · BIOS-Start · Update · Shell
- Windows-Seite: StickDoc-Kategorie „2H4Y System“ (WSL installieren, auf Stick spielen, Neustart ins Boot-System)

Bauen: `sudo ./build.sh VERSION` → `out/`. Tests: `tests/` (QEMU, 38 Selbsttests in 3 Starts + Start ohne Stick: UEFI+Secure Boot, Neustart/Persistenz, SeaBIOS).
