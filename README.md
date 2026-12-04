# 2H4Y MIDI // volca sample2 (Android-APK)
Native Android-App (Kotlin-WebView + android.media.midi). Die Oberfläche ist `app/src/main/assets/index.html`.

## APK bauen (GitHub Actions)
1. Neues GitHub-Repo, Inhalt dieses Ordners direkt in die Wurzel (Branch `main`): `app/`, `.github/`, `build.gradle` ...
2. Reiter Actions -> "Build APK" -> Run workflow (startet auch bei jedem Push).
3. Nach ca. 3-6 Min.: Releases -> `H4YMidi.apk` laden, installieren (unbekannte Quellen erlauben).
4. volca per USB-OTG anschließen, App starten.

Die APK ist mit einem festen Schlüssel signiert: neue Versionen lassen sich über die alte installieren, Einstellungen bleiben.
