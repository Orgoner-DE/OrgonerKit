# 2H4Y // HÖR-WÄCHTER

Android-App (ab Android 10), die die Bluetooth-Verbindung von Hörgeräten überwacht – gedacht für KIND-Hörgeräte
(KINDconnect, KINDiLink2/3, KINDwings), funktioniert aber mit jedem Hörgerät.

## Funktionen
- **Status live:** pro Hörgerät Bluetooth-Grundverbindung, ASHA-Streaming und LE Audio, Seite L/R
- **Wächter im Hintergrund:** erkennt Abbrüche, meldet sie per Benachrichtigung, protokolliert die Ausfallzeit
- **Protokoll & Bericht:** Auswertung (24 h / 7 Tage), Einschätzung „Handy oder Hörgerät“, Bericht zum Teilen für den Hörakustiker
- **Fix-Checkliste:** 9 Stufen mit Direktsprüngen in die passenden Einstellungen (Bluetooth, Hörgeräte-Menü, Bluetooth-Cache, Akku, HyperOS-Autostart)
- **Eingreifen (ab 1.1):** Bluetooth neu starten – von Hand oder als Auto-Reparatur bei Abbruch (Wartezeit 10–60 s, nur bei einseitigem Ausfall, max. 3×/Stunde), Verbindung anstoßen (kurze LE-Verbindung), Kopplung entfernen und neu koppeln
- **Update-Funktion:** prüft GitHub-Releases `hoer-waechter-N`, lädt und installiert die neue APK; Einstellungen und Protokoll bleiben erhalten

## Grenzen
Ohne Systemrechte (`BLUETOOTH_PRIVILEGED`) kann keine App die ASHA-/LE-Audio-Profile direkt verbinden oder trennen.
Der Hör-Wächter greift deshalb über Bluetooth-Neustart, Anstoßen und Kopplung ein. Bluetooth schalten darf eine normale App
nur mit `targetSdk 32` – deshalb ist die App bewusst so gebaut. Hörgeräte-Funktionen (Lautstärke, Programme) steuert sie nicht.

## Build
GitHub Actions (`.github/workflows/hoer-waechter.yml`) baut bei jedem Push auf diesen Branch und veröffentlicht ein Release.
Kein offizielles Produkt von KIND, Oticon, Starkey, audifon oder Phonak.
