# Simple Device Connect

**Hergestellt von 2h4ycompany** · © 2027 2h4ycompany. Alle Rechte vorbehalten (siehe `LICENSE`).


Android-App (ab Android 10), die die Bluetooth-Verbindung von Hörgeräten überwacht – gedacht für KIND-Hörgeräte
(KINDconnect, KINDiLink2/3, KINDwings), funktioniert aber mit jedem Hörgerät.

## Funktionen
- **Status live:** pro Hörgerät Bluetooth-Grundverbindung, ASHA-Streaming und LE Audio, Seite L/R
- **Wächter im Hintergrund:** erkennt Abbrüche, meldet sie per Benachrichtigung, protokolliert die Ausfallzeit
- **Protokoll & Bericht:** Auswertung (24 h / 7 Tage), Einschätzung „Handy oder Hörgerät“, Bericht zum Teilen für den Hörakustiker
- **Fix-Checkliste:** 9 Stufen mit Direktsprüngen in die passenden Einstellungen (Bluetooth, Hörgeräte-Menü, Bluetooth-Cache, Akku, HyperOS-Autostart)
- **Eingreifen (ab 1.1):** Bluetooth neu starten – von Hand oder als Auto-Reparatur bei Abbruch (Wartezeit 10–60 s, nur bei einseitigem Ausfall, max. 3×/Stunde), Verbindung anstoßen (kurze LE-Verbindung), Kopplung entfernen und neu koppeln
- **System-Modus (ab 1.2, über [Shizuku](https://github.com/RikkaApps/Shizuku)):** Systemrechte ohne Root über „Kabelloses Debugging“. Damit: ASHA-/LE-Audio-Profil direkt verbinden und trennen, Auto-Verbinden erzwingen (Connection-Policy), Bluetooth ohne Rückfrage neu starten, Bluetooth-Systemdiagnose (`dumpsys bluetooth_manager`). Die Auto-Reparatur verbindet dann zuerst direkt neu und startet erst danach Bluetooth neu.
- **Automatik (ab 1.3):** Einmal einrichten – danach schaltet die App nach jedem Neustart das Kabellose Debugging ein, Shizuku (Version mit „Start on boot“) startet selbst, und die App schaltet das Debugging nach dem Start wieder aus (`WRITE_SECURE_SETTINGS`, einmalig über den System-Modus erteilt).
- **Auto-Wiederverbinden in Reichweite (ab 1.4):** Für jedes getrennte Hörgerät liegt ein wartender Verbindungsauftrag beim Bluetooth-Chip; kommt das Hörgerät zurück in Reichweite, verbindet Android sofort. Das Handy bleibt unsichtbar. Bluetooth-Neustarts gibt es nur noch, wenn das Hörgerät in Reichweite ist, sich aber nicht verbindet.
- **Tune-up (ab 1.4):** läuft beim ersten Start automatisch – schaltet die Automatik an, prüft Akku-Sparen, Autostart, Sichtbarkeit, Zahl der Kopplungen und WLAN (2,4 GHz stört Bluetooth → 5 GHz empfohlen), drosselt mit System-Modus die WLAN-Suche. Die Sendeleistung von Bluetooth/WLAN kann keine App erhöhen.
- **Update-Funktion:** prüft GitHub-Releases `hoer-waechter-N`, lädt und installiert die neue APK; Einstellungen und Protokoll bleiben erhalten

## Grenzen
Ohne Systemrechte (`BLUETOOTH_PRIVILEGED`) kann keine App die ASHA-/LE-Audio-Profile direkt verbinden oder trennen – dafür gibt es den optionalen System-Modus über Shizuku.
Der Hör-Wächter greift deshalb über Bluetooth-Neustart, Anstoßen und Kopplung ein. Bluetooth schalten darf eine normale App
nur mit `targetSdk 32` – deshalb ist die App bewusst so gebaut. Hörgeräte-Funktionen (Lautstärke, Programme) steuert sie nicht.

## Build
GitHub Actions (`.github/workflows/hoer-waechter.yml`) baut bei jedem Push auf diesen Branch und veröffentlicht ein Release.
Kein offizielles Produkt von KIND, Oticon, Starkey, audifon oder Phonak.
