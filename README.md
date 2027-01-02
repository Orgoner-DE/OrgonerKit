# 2H4Y FormWerk

Parametrisches 3D-CAD für Windows, Android und Browser. Hergestellt von 2h4ycompany.

- **Direkt im Browser:** https://orgoner-de.github.io/formwerk/
- **Windows-Setup und Android-APK:** unter [Releases](https://github.com/Orgoner-DE/OrgonerKit/releases), Tags `formwerk-v…`

## Update

Der Update-Knopf oben rechts fragt die Dateien neben der Web-Version ab:

| Datei | für |
|---|---|
| `version.json` | Browser und Android (`apk`, `apk_sha256`) |
| `desktop.json` | Windows (`url`, `sha256`) |

Windows und Android laden die neue Version aus dem Release, vergleichen die Prüfsumme und installieren sie. Projekte und Einstellungen bleiben erhalten.

Der Quelltext der Oberfläche und des CAD-Kerns liegt im Repository `orgoner-de.github.io` im Ordner `formwerk`. Fremde Bausteine und ihre Lizenzen stehen im Programm unter Bedienung.
