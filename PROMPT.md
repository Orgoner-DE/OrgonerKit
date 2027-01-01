# Arbeits-Prompt: Simple Device Connect 2.0

## Auftrag (an mich selbst)
Baue den Hör-Wächter um zu **Simple Device Connect** – ein Bluetooth-Verbindungs-Monitor und -Fixer
für *jedes* Gerät (Hörgeräte, Kopfhörer/Lautsprecher, Maus/Tastatur, Auto, Fernseher, Uhr, Sonstiges).
Der Nutzer wählt das Gerät, die App stellt sich darauf ein. Einfach, stabil, akkuschonend, latenzfrei.
Paketname und Update-Kanal bleiben gleich (`de.h4y.hoerwaechter`, Tags `hoer-waechter-N`),
damit das Update über die installierte Version läuft und Einstellungen/Verlauf erhalten bleiben.

## Muss-Kriterien (prüfbar)
1. **Akku ab Werk integriert:** keine Akku-Option in der Oberfläche. Das Intro fordert die
   Akku-Ausnahme einmal automatisch an (Android verlangt dafür eine Bestätigung – nicht umgehbar),
   auf Xiaomi/Poco zusätzlich einmal der Autostart-Hinweis. Die App selbst verbraucht im Ruhezustand
   praktisch nichts: **kein Dauer-Scannen, keine 30-s-Abfrage**.
2. **Autoverbindung (ein Schalter):** Bei Abbruch 30 Sekunden aktiv neu verbinden
   (Versuche bei 0/10/20 s), danach *nicht* endlos weitersuchen: kurzes passives Warten
   (Standard 30 min, nur LE-Geräte, Chip-seitig) und neuer 30-s-Versuch, wenn der Bildschirm
   eingeschaltet wird. Optional (Profi) Bluetooth-Neustart als letzter Versuch, max. 3×/h, nie im Telefonat.
3. **Übersichtlich:** Startseite = Status + Geräte + genau ein Schalter „Autoverbindung“.
   Nichts anderes. Zwei Reiter: *Start* und *Einstellungen*.
4. **Einstellungen Einfach** (wenige): Autoverbindung, Benachrichtigung bei Abbruch,
   Geräte hinzufügen/Typ wählen, Updates. **Profi** (≈3× so viel): Wiederverbindungs-Fenster,
   Versuchsabstand, passive Wartezeit, Bluetooth-Neustart als letzter Versuch, Prüf-Intervall,
   Verlauf + Bericht, Fehlerbehebung, Tune-up, Systemrechte (Shizuku), Diagnose, Update-Kanal.
5. **Start-Intro:** kurze Einblendung, die beim Laden *aus dem Dunkeln hell wird*
   (Schwarz → Glas-Verlauf, Logo blendet ein), max. ~1,5 s, danach direkt Start.
6. **Design:** Liquid Glass aus 1.8 (hell/dunkel automatisch).
7. Update-Funktion bleibt, APK kommt automatisch auf GitHub, Emulator-Test ohne Absturz.

## Gerätetypen → Strategie
| Typ | Erkennung | Aktiv neu verbinden | Systemrechte-Profile |
|---|---|---|---|
| Hörgeräte | ASHA/LE-Profil, Name | LE-Verbindung anstoßen | ASHA 21, LE Audio 22 |
| Kopfhörer/Lautsprecher/Auto | Klasse Audio/Video | — (Gerät verbindet selbst) | A2DP 2, Headset 1 |
| Maus/Tastatur | Klasse Peripherie | LE anstoßen | HID 4 |
| Fernseher/Uhr/Sonstiges | Rest | LE anstoßen | — |

## Fünf Prüfrunden
1. **Vollständigkeit:** Alle 6 Punkte der Nachricht abgedeckt? Akku ✓, Autoverbindung 30 s ✓,
   Akku-Problem Ursache (Dauer-Scan + 30-s-Poll) ✓, Intro dunkel→hell ✓, Umbenennung + Gerätetypen ✓,
   Einfach/Profi ✓.
2. **Machbarkeit:** Akku-Ausnahme lässt sich nicht still setzen → einmaliger System-Dialog im Intro,
   keine Option danach. A2DP/HID-Verbindungen kann eine normale App nicht aufbauen → nur mit Systemrechten,
   sonst ehrlicher Hinweis. LE-Anstoßen geht ohne Rechte.
3. **Akku:** Kein Poll unter 15 min, passives Warten zeitlich begrenzt, Bildschirm-an als günstiger
   Auslöser, Oberfläche zeichnet nur bei Änderung neu.
4. **Stabilität:** Keine Endlosschleifen (Fenster + Limits), nie im Telefonat, alte Einstellungen
   (btKeepOn/WLAN-Boost) bleiben aus, Fehler nur protokollieren statt abstürzen.
5. **Einfachheit:** Startseite hat genau eine Einstellung. Alles andere nur unter Profi.
   Texte kurz, keine Fachbegriffe auf der Startseite.

## Bauplan (Schritt für Schritt)
1. Prefs: Gerätetyp pro Gerät, Fenster/Abstand/Wartezeit/Intervall, Intro-Flag.
2. WatchService: Poll 15 min, 30-s-Wiederverbindungsfenster, begrenztes passives Warten, Bildschirm-an-Auslöser.
3. Sys: Profile je Gerätetyp.
4. MainActivity: Intro, Start, Einstellungen (Einfach/Profi), Name.
5. Manifest/Build/Release: Name „Simple Device Connect“, Version 2.0.
6. Emulator-Test, Screenshots prüfen, ausliefern.
