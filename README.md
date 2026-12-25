# 2H4Y // STICKFLASH

Handy-App (Android 10+) für den USB-Stick – 2HARD4YOU // MITTELTHÜRINGEN 777.

- **STICK**: USB-Stick per OTG verbinden (Speicherframework, kein Root), Dateisystem, freier Platz, Status
- **STICKDOC**: Windows-Werkzeugkasten von GitHub (`stickdoc-*`) aufspielen/aktualisieren, SHA-256 geprüft, config.json bleibt
- **WINDOWS 10**: Microsoft-ISO lesen (eigener UDF-Leser), bootfähigen Installationsstick (UEFI) mit `autounattend.xml` schreiben;
  `install.wim` > 4 GB wird wie `DISM /Split-Image` in `install*.swm` geteilt (1:1-Kopie der komprimierten Daten)
- **2H4Y SYSTEM**: eigene Linux-Umgebung mit Menü auf den Stick (Release `system-*`), Status im Reiter STICK
- **WINLOADER**: Boot-Stick, der Windows 10 beim Booten selbst lädt (Release `winloader-*`), Edition + Ersatz-Download-Link vom Handy
- **BERICHTE**: StickDoc-/AutoGuard-Berichte vom Stick ansehen und teilen
- **HILFE & UPDATE**: Anleitung teilen, App-Update von GitHub (`stickflash-*`) per Knopfdruck

Jeder Push auf `stickflash` testet UDF-Leser und WIM-Teilung gegen wimlib **und Microsoft DISM** und veröffentlicht `StickFlash.apk`.
