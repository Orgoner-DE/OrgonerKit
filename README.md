# Pipeline für die Apps im OrgonerKit

Ablauf bei jedem Commit auf einem App-Branch:
Prüfen und testen → Version hochzählen → APK (und Windows-Setup) bauen → Artefakt speichern → Release mit Download-Link.

| Baustein | Aufgabe |
|---|---|
| `version` | nächste Version aus den vorhandenen Release-Tags, dazu der passende versionCode |
| `schluessel` | legt den Signaturschlüssel aus den Secrets bereit. Fehlt er, wird getestet, aber nicht veröffentlicht |
| `webtest` | öffnet die Oberfläche in Chrome, bricht bei JavaScript-Fehlern ab |
| `apptest` | installiert und startet die APK auf Android 15 im Emulator |
| `veroeffentlichen` | kontrolliert Version und Signatur der APK, legt das Release an, aktualisiert `<app>-latest` |

Einbinden: `uses: Orgoner-DE/OrgonerKit/veroeffentlichen@pipeline`

Fester Link jeder App: `releases/tag/<app>-latest`, darin die neuesten Dateien ohne Versionsnummer im Namen und `version.json`.
Update-Abfrage aus einer App: `https://api.github.com/repos/Orgoner-DE/OrgonerKit/releases/tags/<app>-latest`, die Version steht im Feld `name`.

Nachricht aufs Handy: Secret `NTFY_TOPIC` mit einem selbst gewählten, schwer zu erratenden Thema der App ntfy anlegen.

Diese Bausteine gelten sofort für alle Apps, die sie benutzen. Vor Änderungen an einer App testen.
