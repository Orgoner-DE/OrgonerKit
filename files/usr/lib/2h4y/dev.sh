#!/bin/bash
# 2H4Y // SYSTEM - Entwicklung: VS Code (Linux) und Visual Studio fuer Windows ein-/ausschalten.
# Boot vom Stick: VS Code als Web-Oberflaeche (Browser am Handy/PC) oder Tunnel ueber vscode.dev.
#                 Das Programm liegt auf dem Stick (2H4Y/DEV/linux) und bleibt auch ohne Persistenz.
# In Windows (WSL): Visual Studio 2026 / VS Code direkt in Windows installieren (2H4Y-Dev.ps1).

DEV_PS1=/usr/lib/2h4y/2H4Y-Dev.ps1
dev_cli() { if [ "$H4Y_MODE" = boot ]; then echo "$STICK/2H4Y/DEV/linux/code"; else echo "$HOME/.local/2h4y/code"; fi; }
dev_oem() { echo "$STICK/sources/\$OEM\$/\$\$/Setup/Scripts"; }
dev_line='        <SynchronousCommand wcm:action="add">\r\n          <Order>9</Order>\r\n          <Description>2H4Y Dev: Visual Studio einrichten, falls eingeschaltet</Description>\r\n          <CommandLine>cmd /c if exist %WINDIR%\\Setup\\Scripts\\2H4Y-Dev.txt start "2H4Y Dev" powershell.exe -NoProfile -ExecutionPolicy Bypass -File %WINDIR%\\Setup\\Scripts\\2H4Y-Dev.ps1 -Auto</CommandLine>\r\n        </SynchronousCommand>\r\n'

dev_status() {
  local c; c=$(dev_cli)
  if [ -x "$c" ]; then ok "VS Code (Linux): $("$c" --version 2>/dev/null | head -1)"; else say "VS Code (Linux): nicht geladen"; fi
  if [ "$H4Y_MODE" = boot ]; then
    if [ -f "$(dev_oem)/2H4Y-Dev.txt" ]; then ok "Neue Windows-Installationen vom Stick: EIN ($(tr -d '\r' < "$(dev_oem)/2H4Y-Dev.txt" | paste -sd+))"
    else say "Neue Windows-Installationen vom Stick: AUS"; fi
  fi
}

dev_get_cli() {
  local c d t; c=$(dev_cli); d=$(dirname "$c")
  [ -x "$c" ] && { ok "VS Code schon da: $("$c" --version 2>/dev/null | head -1)"; return 0; }
  net_ready || return 1
  mkdir -p "$d"; t=$(mktemp -d)
  say "lade VS Code (Kommandozeile) von Microsoft ..."
  curl -fL --retry 3 -o "$t/cli.tgz" 'https://code.visualstudio.com/sha/download?build=stable&os=cli-alpine-x64' || { bad "Download fehlgeschlagen"; rm -rf "$t"; return 1; }
  tar -xzf "$t/cli.tgz" -C "$t" && [ -f "$t/code" ] || { bad "Archiv kaputt"; rm -rf "$t"; return 1; }
  cp "$t/code" "$c" && chmod 755 "$c" 2>/dev/null; rm -rf "$t"; sync
  "$c" --version >/dev/null 2>&1 && ok "VS Code bereit: $("$c" --version | head -1)" || { bad "VS Code startet nicht"; return 1; }
}

dev_web() {
  dev_get_cli || return 1
  local c ip tok; c=$(dev_cli)
  ip=$(ip -4 -o addr show scope global 2>/dev/null | awk '{print $4}' | cut -d/ -f1 | head -1)
  tok=$(head -c 12 /dev/urandom | od -An -tx1 | tr -d ' \n')
  clear; banner 2>/dev/null
  printf "$G  VS Code im Browser (Handy oder PC im selben Netz):$N\n\n"
  printf "$C     http://${ip:-<IP-Adresse>}:8000/?tkn=$tok$N\n\n"
  printf "  Der Schluessel in der Adresse schuetzt vor fremdem Zugriff. Beenden: Strg+C\n"
  printf "  Beim ersten Start laedt VS Code seinen Server (ca. 60 MB).\n\n"
  log "VS Code serve-web gestartet ($ip)"
  "$c" serve-web --host 0.0.0.0 --port 8000 --connection-token "$tok" --accept-server-license-terms
}

dev_tunnel() {
  dev_get_cli || return 1
  clear; banner 2>/dev/null
  printf "$G  VS Code Tunnel: danach ueberall auf https://vscode.dev erreichbar.$N\n"
  printf "  Gleich erscheint ein Code - auf dem Handy bei GitHub anmelden und den Code eingeben.\n  Beenden: Strg+C\n\n"
  "$(dev_cli)" tunnel --accept-server-license-terms --name "2h4y-$(hostname | cut -c1-12)"
}

dev_win_stick() {   # $1 = "VS CODE" | "CODE" | "" (aus)
  need_boot || return 1
  local ua=$STICK/autounattend.xml o; o=$(dev_oem)
  [ -f "$ua" ] || { msg "Auf dem Stick ist noch kein Windows-10-Setup. Erst 'Windows 10' im Hauptmenue (oder am PC AutoInstall / StickDoc W3)."; return 1; }
  mkdir -p "$o" && cp "$DEV_PS1" "$o/2H4Y-Dev.ps1"
  if ! grep -q '2H4Y-Dev.ps1' "$ua"; then
    cp "$ua" "$ua.bak"
    if grep -q '</FirstLogonCommands>' "$ua"; then
      DEVL="$(printf '%b' "$dev_line")" awk '/<\/FirstLogonCommands>/ && !d { printf "%s", ENVIRON["DEVL"]; d=1 } { print }' "$ua.bak" > "$ua"
    else
      DEVL="$(printf '%b' "$dev_line")" awk '/<\/OOBE>/ && !d { print; printf "      <FirstLogonCommands>\r\n%s      </FirstLogonCommands>\r\n", ENVIRON["DEVL"]; d=1; next } { print }' "$ua.bak" > "$ua"
    fi
    grep -q '2H4Y-Dev.ps1' "$ua" || { mv "$ua.bak" "$ua"; bad "Autoskript liess sich nicht ergaenzen"; return 1; }
    rm -f "$ua.bak"
  fi
  if [ -n "$1" ]; then printf '%s\r\n' $1 > "$o/2H4Y-Dev.txt"; ok "Neue Windows-Installationen vom Stick: EIN ($(echo $1 | tr ' ' '+'))"
  else rm -f "$o/2H4Y-Dev.txt"; ok "Neue Windows-Installationen vom Stick: AUS"; fi
  sync
}

dev_win_now() {   # WSL: direkt in Windows installieren
  [ "$H4Y_MODE" = wsl ] || { msg "Das geht nur, wenn 2H4Y in Windows laeuft. Beim Boot vom Stick: 'fuer neue Installationen einschalten'."; return 1; }
  local w; w=$(wslpath -w "$DEV_PS1" 2>/dev/null) || return 1
  powershell.exe -NoProfile -Command "Copy-Item -LiteralPath '$w' -Destination \$env:TEMP -Force; Start-Process powershell.exe -Verb RunAs -ArgumentList '-NoProfile','-ExecutionPolicy','Bypass','-File',(Join-Path \$env:TEMP '2H4Y-Dev.ps1'),'-What','$1'" \
    && ok "Windows fragt gleich nach Administratorrechten - dann laeuft die Installation in einem eigenen Fenster" || bad "PowerShell nicht erreichbar"
}

dev_menu() {
  local c
  while :; do
    if [ "$H4Y_MODE" = wsl ]; then
      c=$(menu "Entwicklung" "Visual Studio und VS Code in Windows einrichten (direkt von Microsoft)." \
        1 "Visual Studio 2026 + VS Code in Windows installieren" \
        2 "nur VS Code in Windows installieren" \
        3 "VS Code im Browser aus diesem Linux (Port 8000)" \
        4 "Status" 0 "zurueck") || return
      case $c in 1) clear; dev_win_now VS,CODE; pause ;; 2) clear; dev_win_now CODE; pause ;; 3) dev_web; pause ;; 4) clear; dev_status; pause ;; 0) return ;; esac
    else
      c=$(menu "Entwicklung" "VS Code laeuft hier im Browser (Handy/PC im selben Netz) oder ueber vscode.dev.\nVisual Studio selbst gibt es nur fuer Windows - hier fuer neue Windows-Installationen vom Stick einschaltbar." \
        1 "VS Code im Browser starten (Port 8000)" \
        2 "VS Code Tunnel (vscode.dev, GitHub-Anmeldung)" \
        3 "Windows vom Stick: Visual Studio 2026 + VS Code automatisch EIN" \
        4 "Windows vom Stick: nur VS Code EIN" \
        5 "Windows vom Stick: AUS" \
        6 "Status" 0 "zurueck") || return
      case $c in
        1) dev_web; pause ;; 2) dev_tunnel; pause ;;
        3) clear; dev_win_stick "VS CODE"; pause ;; 4) clear; dev_win_stick "CODE"; pause ;; 5) clear; dev_win_stick ""; pause ;;
        6) clear; dev_status; pause ;; 0) return ;;
      esac
    fi
  done
}
