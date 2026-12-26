#!/bin/bash
# 2H4Y // SYSTEM - Virenscan, Daten retten, Datentraeger, Netzwerk, Speicher, BIOS-Start, Update

# ------------------------------------------------------------------ Virenscan (ClamAV)
scan_db() { if [ "$H4Y_MODE" = boot ]; then echo $STICK/2H4Y/CLAMAV; else echo /var/lib/2h4y-clamav; fi; }

scan_update() {
  local db; db=$(scan_db); mkdir -p "$db"
  say "aktualisiere Virensignaturen (ClamAV, ca. 250 MB beim ersten Mal) ..."
  net_ready || { warn "kein Internet - nehme vorhandene Signaturen"; return 0; }
  sed -e "s#^DatabaseDirectory.*#DatabaseDirectory $db#" /etc/clamav/freshclam.conf > /tmp/freshclam.conf
  grep -q '^DatabaseDirectory' /tmp/freshclam.conf || echo "DatabaseDirectory $db" >> /tmp/freshclam.conf
  sed -i 's/^Foreground .*//; s/^LogFileMaxSize.*//; s/^UpdateLogFile.*//' /tmp/freshclam.conf
  freshclam --config-file=/tmp/freshclam.conf --foreground --stdout --no-warnings 2>&1 | grep -vE '^\s*$' | tail -6
}

scan_sigs_ok() { local f; for f in "$1"/*.cvd "$1"/*.cld "$1"/*.cud "$1"/*.hdb "$1"/*.hsb "$1"/*.ndb "$1"/*.ldb; do [ -f "$f" ] && return 0; done; return 1; }

scan_run() {
  local mode=${1:-quick} target=$2 db out paths=() n
  db=$(scan_db); mkdir -p "$db"
  [ -n "$H4Y_CLAMDB" ] && db=$H4Y_CLAMDB
  if [ -z "$target" ]; then
    if [ "$H4Y_MODE" = boot ]; then
      local p; p=$(pick_windows_partition) || return 1
      mount_win_ro "$p"; case $? in 2) bad "$p nicht lesbar (BitLocker?)"; return 1 ;; esac
      target=/mnt/win
    else target=/mnt/c; fi
  fi
  [ -n "$H4Y_CLAMDB" ] || scan_update
  scan_sigs_ok "$db" || { bad "keine Virensignaturen - Internet noetig"; [ "$H4Y_MODE" = boot ] && umount /mnt/win 2>/dev/null; return 1; }
  if [ "$mode" = quick ] && [ -d "$target/Windows" ]; then
    paths=("$target/Windows/System32/drivers" "$target/Windows/Temp" "$target/ProgramData/Microsoft/Windows/Start Menu/Programs/Startup")
    for n in "$target"/Users/*; do [ -d "$n" ] && paths+=("$n/AppData/Roaming" "$n/AppData/Local/Temp" "$n/Downloads" "$n/Desktop"); done
  else paths=("$target"); fi
  out="$REPORTS/Virenscan-$(date +%Y%m%d-%H%M%S).log"
  say "scanne ($mode): ${#paths[@]} Bereiche - das kann dauern"
  clamscan -r -i -d "$db" --max-filesize=200M --max-scansize=400M --log="$out" "${paths[@]}" 2>/dev/null | grep -E 'FOUND|Infected files|Scanned files'
  local hits; hits=$(grep -c ' FOUND$' "$out" 2>/dev/null)
  if [ "${hits:-0}" -gt 0 ]; then
    bad "$hits Funde! Bericht: ${out#$STICK/}"
    if [ "$H4Y_MODE" = boot ]; then
      local q=$STICK/2H4Y/QUARANTAENE/$(date +%Y%m%d-%H%M%S); mkdir -p "$q"
      grep ' FOUND$' "$out" | sed 's/: .* FOUND$//' | while read -r f; do cp --parents "$f" "$q" 2>/dev/null; done
      warn "Kopien der Funde (Beweis) in ${q#$STICK/} - die Windows-Platte wurde NICHT veraendert."
      warn "Loeschen: in Windows mit Defender (StickDoc > Security > Offline-Scan) - sicherer als von hier."
    fi
  else ok "keine Funde. Bericht: ${out#$STICK/}"; fi
  [ "$H4Y_MODE" = boot ] && umount /mnt/win 2>/dev/null
  return 0
}

scan_menu() {
  local c
  c=$(menu "Virenscan (ClamAV)" "Die Windows-Platte wird nur gelesen. Funde werden gemeldet und als Kopie auf den Stick gelegt." \
      1 "Schnellscan (Autostart, AppData, Downloads, Treiber)" 2 "Komplettscan (dauert lange)" 3 "Nur Signaturen aktualisieren" 0 "zurueck") || return
  clear
  case $c in 1) scan_run quick ;; 2) scan_run full ;; 3) scan_update ;; *) return ;; esac
  pause
}

# ------------------------------------------------------------------ Daten retten
rescue_run() {
  need_boot || return 1
  local p users=() u dst size free sel
  p=$(pick_windows_partition) || return 1
  mount_win_ro "$p"; case $? in 2) bad "$p nicht lesbar (BitLocker?)"; return 1 ;; esac
  for u in /mnt/win/Users/*; do
    case "$(basename "$u")" in Public|Default|"Default User"|"All Users"|desktop.ini) continue ;; esac
    [ -d "$u" ] && users+=("$(basename "$u")" "" OFF)
  done
  [ ${#users[@]} -eq 0 ] && { msg "Keine Benutzerordner gefunden."; umount /mnt/win; return 1; }
  if [ -n "$H4Y_YES" ]; then sel=$(printf '"%s" ' $(for ((i=0;i<${#users[@]};i+=3)); do echo "${users[i]}"; done))
  else sel=$(whiptail --backtitle "$BT" --title "Daten retten" --ok-button "Kopieren" --cancel-button "Abbrechen" --checklist "Wessen Daten auf den Stick kopieren?\n(Desktop, Dokumente, Bilder, Musik, Videos, Downloads)" 18 70 8 "${users[@]}" 3>&1 1>&2 2>&3) || { umount /mnt/win; return 1; }; fi
  dst=$STICK/2H4Y/RETTUNG/$(date +%Y%m%d-%H%M)
  eval "set -- $sel"
  local dirs="Desktop Documents Pictures Music Videos Downloads"
  size=0
  for u in "$@"; do for d in $dirs; do [ -d "/mnt/win/Users/$u/$d" ] && size=$((size + $(du -sk "/mnt/win/Users/$u/$d" 2>/dev/null | cut -f1))); done; done
  free=$(df -k $STICK | awk 'NR==2{print $4}')
  say "zu sichern: $((size/1024)) MB, frei auf dem Stick: $((free/1024)) MB"
  [ $size -gt $free ] && { bad "passt nicht auf den Stick - weniger Benutzer waehlen oder groesseren Stick"; umount /mnt/win; return 1; }
  ask "$((size/1024)) MB nach ${dst#$STICK/} kopieren?" || { umount /mnt/win; return 1; }
  for u in "$@"; do
    for d in $dirs; do
      [ -d "/mnt/win/Users/$u/$d" ] || continue
      mkdir -p "$dst/$u/$d"
      say "$u/$d"
      rsync -rt --modify-window=2 --info=progress2 --max-size=4294967295 "/mnt/win/Users/$u/$d/" "$dst/$u/$d/" 2>>"$REPORTS/Rettung-Fehler.log"
    done
  done
  find /mnt/win/Users -size +4294967294c -path "*/Users/*" 2>/dev/null | head -20 > "$dst/NICHT-KOPIERT-groesser-4GB.txt"
  sync; umount /mnt/win
  ok "fertig: ${dst#$STICK/} (Dateien ueber 4 GB passen nicht auf FAT32 - Liste im Ordner)"
}

# ------------------------------------------------------------------ Datentraeger
disks_report() {
  local f=/tmp/disks.txt d
  { echo "== Laufwerke"; lsblk -o NAME,SIZE,TYPE,FSTYPE,LABEL,MODEL,TRAN 2>/dev/null; echo
    for d in $(lsblk -dno NAME,TYPE | awk '$2=="disk"{print $1}' | grep -vE '^(loop|zram|ram|sr)'); do
      echo "== /dev/$d  $(cat /sys/block/$d/device/model 2>/dev/null)"
      smartctl -H -A /dev/$d 2>/dev/null | grep -E 'SMART overall|SMART Health|Reallocated_Sector|Current_Pending|Offline_Uncorrect|Power_On_Hours|Temperature|Percentage Used|Media and Data Integrity|Available Spare:' || echo "  (keine SMART-Daten)"
      echo
    done; } > $f 2>&1
  cp $f "$REPORTS/Datentraeger-$(date +%Y%m%d-%H%M%S).txt" 2>/dev/null
  showfile $f "Datentraeger & Gesundheit"
}

# ------------------------------------------------------------------ Netzwerk
net_menu() {
  if [ "$H4Y_MODE" = wsl ]; then msg "Im Windows-Modus nutzt 2H4Y das Internet von Windows.\n\n$(ip -4 -o addr show 2>/dev/null | awk '{print $2, $4}')"; return; fi
  local c
  c=$(menu "Netzwerk" "LAN und Handy-USB-Tethering verbinden sich von allein." 1 "WLAN verbinden" 2 "Status anzeigen" 3 "Alle Verbindungen bearbeiten" 0 "zurueck") || return
  case $c in
    1) nmtui-connect ;;
    2) { nmcli -p general status; echo; nmcli -p device status; echo; ip -4 -o addr show | awk '{print $2, $4}'; echo; curl -s --max-time 8 -o /dev/null -w "Internet: HTTP %{http_code}\n" https://github.com || echo "Internet: nein"; } > /tmp/net.txt 2>&1; showfile /tmp/net.txt "Netzwerk" ;;
    3) nmtui-edit ;;
  esac
}

# ------------------------------------------------------------------ Speicher (Persistenz)
persist_menu() {
  need_boot || return
  local f=$STICK/2H4Y/SYSTEM/persist.img c sz free
  if [ -f "$f" ]; then
    c=$(menu "Speicher fuer Aenderungen" "Aktiv: $(human $(stat -c %s "$f")) - installierte Programme und Einstellungen bleiben nach dem Neustart.\nBenutzt: $(df -h /mnt/persist 2>/dev/null | awk 'NR==2{print $3" von "$2}')" \
        1 "Zuruecksetzen (alles Installierte weg, beim naechsten Start)" 2 "Speicher entfernen" 0 "zurueck") || return
    case $c in
      1) ask "Beim naechsten Start auf Werkszustand zuruecksetzen?" && { touch $STICK/2H4Y/SYSTEM/persist.reset; msg "Wird beim naechsten Start zurueckgesetzt."; } ;;
      2) ask "Speicherdatei beim naechsten Start loeschen? (Es wird dann kein neuer angelegt.)" && { touch $STICK/2H4Y/SYSTEM/persist.delete $STICK/2H4Y/SYSTEM/persist.off; msg "Wird beim naechsten Start entfernt."; } ;;
    esac
    return
  fi
  free=$(df -k $STICK | awk 'NR==2{print $4}')
  c=$(menu "Speicher fuer Aenderungen" "Noch keiner. Damit wird 2H4Y zu einem richtigen installierten Linux: mit 'apt install' nachinstallierte Programme, WLAN-Passwoerter und Einstellungen bleiben.\nFrei auf dem Stick: $((free/1024)) MB" \
      1024 "1 GB" 2048 "2 GB" 4000 "4 GB (Maximum auf FAT32)" 0 "abbrechen") || return
  [ "$c" = 0 ] && return
  [ $((c*1024 + 600000)) -gt "$free" ] && { msg "Nicht genug Platz auf dem Stick."; return; }
  clear; say "lege $c MB Speicher an ..."
  sz=$((c*1024*1024)); [ $sz -gt 4294967295 ] && sz=4294000000
  fallocate -l $sz "$f" 2>/dev/null || dd if=/dev/zero of="$f" bs=1M count=$c status=progress
  mkfs.ext4 -q -F -L 2h4y-persist "$f" && { rm -f $STICK/2H4Y/SYSTEM/persist.off; ok "Speicher angelegt - wirkt ab dem naechsten Start"; } || bad "mkfs fehlgeschlagen"
  sync; pause
}

# ------------------------------------------------------------------ BIOS-Start fuer alte PCs
biosboot_run() {
  need_boot || return 1
  local d part start fs
  d=$(stick_disk); part=$(findmnt -no SOURCE $STICK)
  [ -z "$d" ] && { bad "Stick-Laufwerk nicht ermittelbar"; return 1; }
  if [ "/dev/$d" = "$part" ]; then bad "Der Stick hat keine Partitionstabelle (Superfloppy). Mit der App 2H4Y USB Format mit MBR formatieren."; return 1; fi
  if sfdisk -l /dev/$d 2>/dev/null | grep -qi 'type: gpt'; then bad "Stick hat GPT - BIOS-Start braucht MBR. Mit der App 2H4Y USB Format (MBR) formatieren."; return 1; fi
  start=$(cat /sys/class/block/${part#/dev/}/start 2>/dev/null)
  [ "${start:-0}" -lt 2048 ] && { bad "Zu wenig Platz vor der ersten Partition (Start $start) fuer den BIOS-Lader."; return 1; }
  fs=$(lsblk -no FSTYPE "$part")
  ask "Stick /dev/$d ($(lsblk -dno SIZE /dev/$d), $fs) zusaetzlich fuer alte BIOS-PCs startfaehig machen?\n\nDabei wird nur der Startbereich des STICKS beschrieben. Die interne Festplatte wird nicht angefasst." "BIOS-Start" || return 1
  grub-install --target=i386-pc --boot-directory=$STICK/2H4Y/BIOS --recheck /dev/$d 2>&1 | tail -2 || { bad "grub-install fehlgeschlagen"; return 1; }
  cp /usr/lib/2h4y/grub-bios.cfg $STICK/2H4Y/BIOS/grub/grub.cfg
  sfdisk --activate /dev/$d 1 >/dev/null 2>&1
  sync
  ok "Fertig: Der Stick startet jetzt auch auf PCs ohne UEFI (alte Rechner / Legacy-Modus)."
}

# ------------------------------------------------------------------ Stick-Start erzwingen
# Legt einen festen UEFI-Starteintrag "2H4Y Stick" an und setzt ihn an die erste Stelle.
# Steckt der Stick, startet der PC von ihm - fehlt er, ueberspringt die Firmware den Eintrag (Windows startet).
FS_LABEL="2H4Y Stick"
force_entries() { efibootmgr 2>/dev/null | grep -F "$FS_LABEL" | sed -nE 's/^Boot([0-9A-Fa-f]{4}).*/\1/p'; }
force_order()   { efibootmgr 2>/dev/null | awk -F': ' '/^BootOrder/{print $2}'; }

force_status() {
  [ -d /sys/firmware/efi ] || { echo "BIOS-Modus: Reihenfolge nur im BIOS-Setup einstellbar"; return 1; }
  local e o; e=$(force_entries | head -1); o=$(force_order)
  if [ -n "$e" ] && [ "${o%%,*}" = "$e" ]; then echo "AN - Boot$e steht an erster Stelle ($o)"; return 0; fi
  [ -n "$e" ] && { echo "Eintrag Boot$e vorhanden, aber nicht an erster Stelle ($o)"; return 2; }
  echo "AUS - Reihenfolge: $o"; return 1
}

force_on() {
  need_boot || return 1
  if [ ! -d /sys/firmware/efi ]; then
    bad "Dieser PC laeuft im alten BIOS-Modus. Dort bestimmt nur das BIOS-Setup die Reihenfolge:"
    say "beim Einschalten F2 / Entf / F10 druecken > Boot > USB (oder 'Removable') an die erste Stelle > speichern."
    return 1
  fi
  local d part pn old new rest
  d=$(stick_disk); part=$(findmnt -no SOURCE $STICK)
  [ -z "$d" ] || [ "/dev/$d" = "$part" ] && { bad "Stick-Partition nicht ermittelbar (Stick ohne Partitionstabelle? mit 2H4Y USB Format neu formatieren)"; return 1; }
  pn=$(cat /sys/class/block/${part#/dev/}/partition 2>/dev/null)
  [ -f $STICK/EFI/BOOT/BOOTX64.EFI ] || { bad "Startdatei EFI/BOOT/BOOTX64.EFI fehlt auf dem Stick"; return 1; }
  ask "Diesen PC dauerhaft zuerst vom Stick starten?\n\n- Stick steckt: der PC startet das 2H4Y-Startmenue.\n- Stick fehlt: der PC startet ganz normal Windows.\n\nEs wird nur ein Starteintrag in der Firmware dieses PCs gesetzt, keine Festplatte veraendert. Rueckgaengig: hier 'aus'." "Stick-Start erzwingen" || return 1
  old=$(force_order)
  mkdir -p $REPORTS; echo "$(date '+%F %T') $(hostname) vorher: $old" >> $REPORTS/Bootreihenfolge.log
  # Stick mit leerer MBR-Kennung bekommt eine eigene (damit die Firmware ihn eindeutig wiederfindet)
  if sfdisk --disk-id /dev/$d 2>/dev/null | grep -qx '0x00000000'; then
    sfdisk -q --disk-id /dev/$d "0x$(od -An -N4 -tx4 /dev/urandom | tr -d ' ')" >/dev/null 2>&1 && say "Stick-Kennung gesetzt: $(sfdisk --disk-id /dev/$d 2>/dev/null)"
  fi
  for e in $(force_entries); do efibootmgr -q -b "$e" -B; done
  efibootmgr -q --create --disk /dev/$d --part "${pn:-1}" --label "$FS_LABEL" --loader '\EFI\BOOT\BOOTX64.EFI' || { bad "Firmware nimmt keinen neuen Starteintrag an"; return 1; }
  new=$(force_entries | head -1)
  rest=$(force_order | tr ',' '\n' | grep -vix "$new" | paste -sd, -)
  efibootmgr -q -o "$new${rest:+,$rest}" || { bad "Reihenfolge nicht aenderbar"; return 1; }
  efibootmgr 2>/dev/null | grep -q '^BootNext' && efibootmgr -q -N
  if force_status >/dev/null; then
    ok "Stick-Start erzwungen: Boot$new ('$FS_LABEL') steht an erster Stelle."
    say "Startet der PC trotzdem Windows: im BIOS-Setup 'Fast Boot' aus- und 'USB Boot' einschalten."
    echo "$(date '+%F %T') $(hostname) nachher: $(force_order)" >> $REPORTS/Bootreihenfolge.log
    return 0
  fi
  bad "Die Firmware hat die Reihenfolge nicht uebernommen ($(force_order)). Dann im BIOS-Setup USB an die erste Stelle setzen."
  return 1
}

force_off() {
  need_boot || return 1
  [ -d /sys/firmware/efi ] || { say "BIOS-Modus: im BIOS-Setup die Festplatte wieder an die erste Stelle setzen."; return 1; }
  local n=0
  for e in $(force_entries); do efibootmgr -q -b "$e" -B && n=$((n+1)); done
  [ $n -gt 0 ] && ok "Stick-Start aufgehoben ($n Eintrag entfernt) - der PC startet wieder normal." || say "Es war kein 2H4Y-Starteintrag gesetzt."
  echo "$(date '+%F %T') $(hostname) aufgehoben: $(force_order)" >> $REPORTS/Bootreihenfolge.log
}

force_menu() {
  local c
  while :; do
    c=$(menu "Stick-Start erzwingen" "Status: $(force_status)" \
      1 "AN    - diesen PC immer zuerst vom Stick starten" \
      2 "AUS   - wieder normal starten" \
      3 "Einmalig: naechster Start vom Stick (ohne Dauer-Einstellung)") || return
    case $c in
      1) clear; force_on; pause ;;
      2) clear; force_off; pause ;;
      3) local e; e=$(force_entries | head -1)
         if [ -n "$e" ]; then efibootmgr -q -n "$e" && msg "Beim naechsten Start einmalig vom Stick (Boot$e)."; else msg "Erst 'AN' waehlen - dann gibt es einen Eintrag fuer den Stick."; fi ;;
    esac
  done
}

# ------------------------------------------------------------------ Update
update_run() {
  say "suche neueste Version auf GitHub ..."
  net_ready || { bad "kein Internet"; return 1; }
  local rel tag ver url sha t
  rel=$(curl -s --max-time 20 "https://api.github.com/repos/Orgoner-DE/OrgonerKit/releases?per_page=50") || { bad "GitHub nicht erreichbar"; return 1; }
  tag=$(echo "$rel" | jq -r '[.[] | select(.draft|not) | select(.tag_name|startswith("system-"))] | sort_by(.tag_name | sub("system-";"") | split(".") | map(tonumber)) | last | .tag_name')
  [ -z "$tag" ] || [ "$tag" = null ] && { bad "keine Version gefunden"; return 1; }
  ver=${tag#system-}
  if [ "$ver" = "$H4Y_VER" ]; then ok "aktuell (v$H4Y_VER)"; return 0; fi
  ask "Neue Version v$ver (installiert: v$H4Y_VER). Jetzt aktualisieren?" "Update" || return 0
  if [ "$H4Y_MODE" = wsl ]; then
    msg "In Windows wird 2H4Y ueber StickDoc aktualisiert:\nStickDoc > 2H4Y System > 'In Windows installieren / aktualisieren'.\n(Danach dieses Fenster schliessen.)"; return 0
  fi
  url=$(echo "$rel" | jq -r --arg t "$tag" '.[] | select(.tag_name==$t) | .assets[] | select(.name|endswith("-boot.zip")) | .browser_download_url')
  sha=$(echo "$rel" | jq -r --arg t "$tag" '.[] | select(.tag_name==$t) | .assets[] | select(.name|endswith("-boot.zip.sha256")) | .browser_download_url')
  t=$STICK/2H4Y/SYSTEM/update.zip
  curl -L --fail --progress-bar -o "$t" "$url" || { bad "Download fehlgeschlagen"; rm -f "$t"; return 1; }
  [ "$(curl -sL "$sha" | cut -d' ' -f1)" = "$(sha256sum "$t" | cut -d' ' -f1)" ] || { bad "Pruefsumme falsch - verworfen"; rm -f "$t"; return 1; }
  ok "Download geprueft"
  mkdir -p /tmp/upd && rm -rf /tmp/upd/* && (cd /tmp/upd && 7z x -y "$t" >/dev/null) || { bad "Entpacken"; return 1; }
  # laufendes System-Abbild nicht ueberschreiben: .new, wird beim Start getauscht
  mv /tmp/upd/2H4Y/SYSTEM/system.sfs /tmp/upd/2H4Y/SYSTEM/system.sfs.new 2>/dev/null
  [ -f $STICK/2H4Y/WINLOAD/winload.conf ] && rm -f /tmp/upd/2H4Y/WINLOAD/winload.conf
  cp -r /tmp/upd/. $STICK/ && rm -rf /tmp/upd "$t" && sync
  ok "Update auf v$ver eingespielt - wirkt nach dem Neustart"
  ask "Jetzt neu starten?" && systemctl reboot
}

# ------------------------------------------------------------------ Berichte
reports_menu() {
  local list=() f
  while read -r f; do list+=("$(basename "$f")" "$(date -r "$f" '+%d.%m.%y %H:%M')"); done < <(ls -t "$REPORTS"/* 2>/dev/null | head -40)
  [ ${#list[@]} -eq 0 ] && { msg "Noch keine Berichte."; return; }
  f=$(menu "Berichte" "Gespeichert in ${REPORTS#$STICK/} - am Handy in StickFlash > BERICHTE lesbar." "${list[@]}") || return
  case "$f" in *.html) sed -e 's/<[^>]*>/ /g' "$REPORTS/$f" > /tmp/r.txt; showfile /tmp/r.txt "$f" ;; *) showfile "$REPORTS/$f" "$f" ;; esac
}
