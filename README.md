# PhantomNet — Stealth Browser 2027

**2HARD4YOU // Mittelthüringen 777**

Schneller Privatsphäre-Browser mit **integriertem Download-Manager + Medien-Grabber**.

## Download
- **Android (APK):** Releases → `PhantomNet-<version>.apk`
- **Windows (Setup .exe):** Releases → `PhantomNet-Setup-<version>.exe`
- Release-Übersicht: https://github.com/Orgoner-DE/OrgonerKit/releases?q=phantomnet

## Funktionen
- **Browser:** Tabs, Adress-/Suchleiste, Vor/Zurück, Inkognito, Desktop-/Mobil-Umschaltung
- **Tempo:** Tracker-/Werbe-Block auf Request-Ebene (weniger Laden = schnellerer Seitenaufbau, weniger Akku/CPU), schlanke Oberfläche ohne Framework → schneller Kaltstart
- **Download-Manager:**
  - Normale Datei-Downloads (PDF, ZIP, APK, Bilder …)
  - **Medien-Grabber** (Video/Audio aus Seiten, yt-dlp-Stil)
  - Windows: **Pause/Weiter/Abbrechen**, Fortschritt, paralleler Betrieb; gebündeltes `yt-dlp` + `ffmpeg`
  - Android: System-Download-Manager (Benachrichtigung, Resume) + Stream-Erkennung
- **Update-Funktion:** `version.json` als Update-Quelle, Menü → „Nach Update suchen"

## Technik
- `web/index.html` – Startseite/Neuer-Tab (Android **und** Windows)
- `android/` – nativer Java-WebView-Browser (ohne AndroidX/Gradle, Build via `build_apk.sh`)
- `windows/` – Electron-Browser (Chromium, `<webview>`), NSIS-Setup
- `.github/workflows/build.yml` – baut APK + Windows-Setup und veröffentlicht das Release automatisch

## Hinweis zu Medien-Downloads
Nur für Inhalte nutzen, zu denen du berechtigt bist. yt-dlp/ffmpeg sind Drittanbieter-Open-Source und werden im Windows-Build mitgeliefert.
