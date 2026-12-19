# 2H4Y // WINLOADER

Boot-Anwendung für den USB-Stick – 2HARD4YOU // MITTELTHÜRINGEN 777.
Der Stick startet (UEFI, Secure Boot), holt Windows 10 direkt bei Microsoft, macht sich selbst zum
Windows-Installationsstick mit Autoskript und startet beim nächsten Mal von allein ins Setup.

- Bootkette: Ubuntu shim (Microsoft-signiert) → GRUB → Linux-Kernel (Canonical-signiert) → eigenes `init`
- Netz: LAN (Intel, Realtek, Broadcom, Atheros …) oder Handy per USB-Tethering (Android/iPhone)
- Download-Link: Microsoft-API wie Fido; Ersatz: `2H4Y/WINLOAD/url.txt`
- FAT32: Download in 2-GB-Teilen, per Device-Mapper zusammengesetzt; `install.wim` > 4 GB → `install*.swm` (wimlib)
- Schreibt **nur** auf den Stick. Partitionsauswahl im Setup bleibt von Hand.
- Einstellungen: `2H4Y/WINLOAD/winload.conf` · Protokoll: `2H4Y/REPORTS/WinLoader.log`

Getestet in QEMU (q35, OVMF mit Secure Boot + Microsoft-Schlüsseln, USB-Stick, e1000e):
Download in Teilen über HTTP-Range, UDF-Mount, Teilung, Autoskript, Neustart → GRUB startet das Setup-EFI.
