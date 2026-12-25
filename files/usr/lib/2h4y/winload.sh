#!/bin/bash
# 2H4Y // SYSTEM - Windows 10: laden, Stick vorbereiten (Autoskript), Setup starten
# Boot-Modus: Download in 2-GB-Teilen auf den Stick (FAT32), Device-Mapper + UDF.
# WSL-Modus:  Download auf C:, Entpacken mit 7-Zip, Ziel = USB-Stick (Laufwerksbuchstabe).

UA="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"

wl_conf() {
  EDITION=Pro; LANGNAME=German; LOCALE=de-DE; URL=""; PRODUCT=2618
  CH=2147483648; SPLITAT=4000000000
  local c=$1/2H4Y/WINLOAD/winload.conf
  [ -f "$c" ] && { tr -d '\r' < "$c" > /tmp/wl.conf; . /tmp/wl.conf 2>/dev/null; }
  [ -f "$1/2H4Y/WINLOAD/url.txt" ] && URL=$(tr -d '\r\n ' < "$1/2H4Y/WINLOAD/url.txt")
  for a in $(cat /proc/cmdline 2>/dev/null) $H4Y_TESTARGS; do
    case "$a" in h4y.chunk=*) CH=${a#h4y.chunk=} ;; h4y.split=*) SPLITAT=${a#h4y.split=} ;; esac
  done
  CH=$(( CH / 1048576 * 1048576 ))
}

ms_link() {
  local SID js w rt sku r a
  SID=$(cat /proc/sys/kernel/random/uuid)
  curl -s --max-time 20 -A "$UA" "https://vlscppe.microsoft.com/tags?org_id=y6jn8c31&session_id=$SID" >/dev/null
  js=$(curl -s --max-time 20 -A "$UA" "https://ov-df.microsoft.com/mdt.js?instanceId=560dc9f3-1aa5-4a2f-b63c-9e18f8d0e175&PageId=si&session_id=$SID")
  w=$(echo "$js" | grep -o '[?&]w=[A-F0-9]*' | head -1 | cut -d= -f2)
  rt=$(echo "$js" | grep -o 'rticks="+\?[0-9]*' | head -1 | grep -o '[0-9]*$')
  [ -n "$w" ] && [ -n "$rt" ] && curl -s --max-time 20 -A "$UA" "https://ov-df.microsoft.com/?session_id=$SID&CustomerId=560dc9f3-1aa5-4a2f-b63c-9e18f8d0e175&PageId=si&w=$w&mdt=$(date +%s)000&rticks=$rt" >/dev/null
  for a in 1 2 3; do
    sku=$(curl -s --max-time 30 -A "$UA" "https://www.microsoft.com/software-download-connector/api/getskuinformationbyproductedition?profile=606624d44113&productEditionId=$PRODUCT&SKU=undefined&friendlyFileName=undefined&Locale=$LOCALE&sessionID=$SID" \
          | jq -r --arg l "$LANGNAME" '.Skus[]? | select(.Language==$l) | .Id' 2>/dev/null | head -1)
    [ -n "$sku" ] && break; sleep 2
  done
  [ -z "$sku" ] && return 1
  r=$(curl -s --max-time 30 -A "$UA" -H "Referer: https://www.microsoft.com/de-de/software-download/windows10ISO" \
      "https://www.microsoft.com/software-download-connector/api/GetProductDownloadLinksBySku?profile=606624d44113&productEditionId=undefined&SKU=$sku&friendlyFileName=undefined&Locale=$LOCALE&sessionID=$SID")
  echo "$r" | jq -r '.ProductDownloadOptions[]?.Uri' 2>/dev/null | grep -i 'x64' | head -1
}

wl_get_url() {
  if [ -n "$URL" ]; then ok "Download-Link aus 2H4Y/WINLOAD/url.txt"; return 0; fi
  say "frage bei Microsoft nach dem Windows-10-Download ($LANGNAME, 64 Bit) ..."
  URL=$(ms_link)
  case "$URL" in http*) ok "Download-Link von Microsoft erhalten (24 h gueltig)"; return 0 ;; esac
  URL=""
  bad "Microsoft gibt keinen Link heraus (Schutz gegen Automaten, z. B. Code 715-123130)"
  warn "Loesung: am Handy in StickFlash > WINDOWS 10 > 'Download-Link fuer den WinLoader' eintragen,"
  warn "oder im Menue 'Download-Link eingeben' (Link von microsoft.com/de-de/software-download/windows10ISO)."
  return 1
}

wl_len() { curl -sIL --max-time 30 -A "$UA" "$1" | tr -d '\r' | awk 'tolower($1)=="content-length:"{l=$2} END{print l}'; }

# Autoskript + Nachinstallation schreiben ($1 = Stick-Wurzel, $2 = Abbild-Index)
wl_unattend() {
  local root=$1 idx=$2 key=VK7JG-NPHTM-C97JM-9MPGT-3V66T
  [ "$EDITION" = Home ] && key=YTMG3-N6DKC-DKB77-7M9GH-8HVX7
  sed -e "s/@KEY@/$key/" -e "s/@INDEX@/$idx/" -e "s/@EDITION@/Windows 10 $EDITION/" /usr/lib/2h4y/autounattend.xml > "$root/autounattend.xml"
  mkdir -p "$root/2H4Y/WIN10"
  cp /usr/lib/2h4y/NachInstallation.cmd "$root/2H4Y/WIN10/NachInstallation.cmd"
  printf '{\r\n  "Edition": "Windows 10 %s",\r\n  "By": "2H4Y System %s"\r\n}\r\n' "$EDITION" "$H4Y_VER" > "$root/2H4Y/WIN10/stick.json"
  ok "Autoskript geschrieben (Windows 10 $EDITION, Abbild $idx)"
}

# Dateien aus einem eingehaengten/entpackten ISO-Baum auf den Stick ($1 Quelle, $2 Stick, $3=1 wenn 2H4Y-Bootmenue drauf)
wl_copy_tree() {
  local src=$1 dst=$2 own=$3 f
  ( cd "$src" && find . -type d ) | while read -r d; do mkdir -p "$dst/$d"; done
  ( cd "$src" && find . -type f ) | while read -r f; do
    case "$f" in
      ./sources/install.wim|./sources/install.esd|./autorun.inf) continue ;;
      ./efi/boot/bootx64.efi|./EFI/BOOT/BOOTX64.EFI)
        if [ "$own" = 1 ]; then mkdir -p "$dst/EFI/2H4Y"; cp "$src/$f" "$dst/EFI/2H4Y/winsetup.efi"; continue; fi ;;
    esac
    cp "$src/$f" "$dst/$f" || { bad "Kopieren: $f"; return 1; }
  done
}

# Abbild teilen/umwandeln ($1 = install.wim/esd, $2 = Stick)
wl_image() {
  local img=$1 root=$2 info s mem tmpd
  info=$(wimlib-imagex info "$img" 2>/dev/null) || { bad "Windows-Abbild nicht lesbar"; return 1; }
  echo "$info" | grep -q "Windows 11" && warn "Achtung: das ist eine Windows-11-ISO"
  IDX=$(echo "$info" | awk -v e="Windows 10 $EDITION" '/^Index:/{i=$2} /^Name:/{sub(/^Name: */,""); if($0==e){print i; exit}}')
  [ -z "$IDX" ] && { IDX=1; warn "Edition 'Windows 10 $EDITION' nicht gefunden - nehme Abbild 1"; }
  ok "Abbild $IDX: $(echo "$info" | awk -v x="$IDX" '/^Index:/{i=$2} /^Name:/ && i==x {sub(/^Name: */,""); print; exit}')"
  say "bereite das Windows-Abbild fuer FAT32 vor (Teile < 4 GB) ..."
  rm -f "$root/sources/install.wim" "$root"/sources/install*.swm
  s=$(stat -c %s "$img")
  case "$img" in
    *.wim|*.WIM)
      if [ "$s" -gt "$SPLITAT" ]; then
        wimlib-imagex split "$img" "$root/sources/install.swm" $(( SPLITAT < 4000000000 ? SPLITAT/1048576 : 3800 )) || { bad "Teilen fehlgeschlagen"; return 1; }
      else cp "$img" "$root/sources/install.wim" || return 1; fi
      UIDX=$IDX ;;
    *)
      tmpd=${WLTMP:-/tmp/w}; mkdir -p "$tmpd"
      if [ "$H4Y_MODE" = boot ]; then
        mem=$(awk '/MemAvailable/{print $2}' /proc/meminfo)
        [ "$mem" -lt $((s / 1024 + 1500000)) ] && { bad "install.esd braucht zum Umwandeln mehr Arbeitsspeicher ($((mem/1024)) MB frei) - am PC mit StickDoc bauen"; return 1; }
        mount -t tmpfs -o size=$((mem*9/10))k h4ytmp "$tmpd"
      fi
      wimlib-imagex export "$img" "$IDX" "$tmpd/one.wim" --compress=LZX || { bad "Umwandeln der ESD fehlgeschlagen"; return 1; }
      if [ "$(stat -c %s "$tmpd/one.wim")" -gt "$SPLITAT" ]; then wimlib-imagex split "$tmpd/one.wim" "$root/sources/install.swm" 3800 || return 1
      else cp "$tmpd/one.wim" "$root/sources/install.wim"; fi
      rm -f "$tmpd/one.wim"; [ "$H4Y_MODE" = boot ] && umount "$tmpd"
      UIDX=1 ;;
  esac
  ok "Windows-Abbild bereit"
}

# ------------------------------------------------------------------ Boot-Modus
wl_boot() {
  local fresh=$1 W LEN NEED FREE HAVE PARTS i st en want f have a L TABLE OFF SEC
  stick_ok || { bad "Stick nicht eingehaengt"; return 1; }
  W=$STICK/2H4Y/WINLOAD; mkdir -p "$W"
  wl_conf $STICK
  if [ "$fresh" = 1 ]; then
    warn "Neu laden: alte Windows-Dateien auf dem Stick werden ersetzt"
    rm -rf $STICK/sources $STICK/support $STICK/boot $STICK/EFI/2H4Y $STICK/EFI/Microsoft $STICK/bootmgr $STICK/bootmgr.efi $STICK/setup.exe $STICK/autounattend.xml "$W/ready" "$W"/iso.*
  fi
  if [ -f "$W/ready" ] && [ -f $STICK/EFI/2H4Y/winsetup.efi ]; then
    ok "Windows-10-Installation ist schon auf dem Stick."
    return 0
  fi
  say "Edition: Windows 10 $EDITION (aenderbar in 2H4Y/WINLOAD/winload.conf oder per Handy)"

  if ! { [ -f "$W/iso.len" ] && [ -f "$W/iso.done" ]; }; then
    say "pruefe Internet ..."
    net_ready || { bad "keine Internetverbindung (LAN, USB-Tethering oder WLAN)"; return 1; }
    ok "Internet da"
    wl_get_url || return 1
    LEN=$(wl_len "$URL")
    case "$LEN" in ''|*[!0-9]*) bad "Download-Link funktioniert nicht (abgelaufen? Links gelten 24 h)"; return 1 ;; esac
    [ "$LEN" -lt 50000000 ] && { bad "Download zu klein ($LEN Bytes) - falscher Link?"; return 1; }
    if [ -f "$W/iso.len" ] && [ "$(cat "$W/iso.len")" != "$LEN" ]; then warn "anderer Download als vorher - fange neu an"; rm -f "$W"/iso.*; fi
    echo "$LEN" > "$W/iso.len"
    NEED=$(( LEN / 512 + 500000 ))
    FREE=$(df -k $STICK | awk 'NR==2{print $4}')
    HAVE=0; for f in "$W"/iso.[0-9]*; do [ -f "$f" ] && HAVE=$((HAVE + $(stat -c %s "$f") / 1024)); done
    [ $((FREE + HAVE)) -lt $NEED ] && { bad "zu wenig Platz auf dem Stick: $(((FREE+HAVE)/1024/1024)) GB, ca. $((NEED/1024/1024)) GB noetig"; return 1; }
    PARTS=$(( (LEN + CH - 1) / CH ))
    say "lade Windows 10: $((LEN/1024/1024)) MB in $PARTS Teilen (bei Abbruch geht es spaeter weiter)"
    i=0
    while [ $i -lt $PARTS ]; do
      st=$((i * CH)); en=$((st + CH - 1)); [ $en -ge "$LEN" ] && en=$((LEN - 1)); want=$((en - st + 1))
      f=$W/iso.$(printf %03d $i); a=0
      while :; do
        have=0; [ -f "$f" ] && have=$(stat -c %s "$f")
        [ "$have" -eq "$want" ] && break
        [ "$have" -gt "$want" ] && { rm -f "$f"; have=0; }
        a=$((a+1)); [ $a -gt 8 ] && { bad "Download bricht immer wieder ab (Teil $((i+1)))"; return 1; }
        printf "$C  Teil %d/%d$N\n" $((i+1)) $PARTS
        curl -L -A "$UA" --fail --connect-timeout 20 --speed-limit 1024 --speed-time 60 -r $((st + have))-$en --progress-bar "$URL" >> "$f" || { warn "Unterbrechung - setze fort"; sleep 5; }
      done
      sync; i=$((i+1))
    done
    date > "$W/iso.done"
    ok "Download fertig"
  else
    ok "Windows-Download liegt schon auf dem Stick"
  fi

  # Teile -> ein Laufwerk (Device-Mapper) -> UDF
  TABLE=""; OFF=0
  dmsetup remove h4yiso 2>/dev/null
  for f in "$W"/iso.[0-9]*; do
    L=$(losetup -f --show -r "$f") || { bad "kein Loop-Geraet"; return 1; }
    SEC=$(( $(stat -c %s "$f") / 512 ))
    TABLE="$TABLE$OFF $SEC linear $L 0
"
    OFF=$((OFF + SEC))
  done
  printf "%s" "$TABLE" | dmsetup create h4yiso --readonly || { bad "ISO-Teile lassen sich nicht zusammensetzen"; return 1; }
  udevadm settle 2>/dev/null
  mkdir -p /mnt/iso; umount /mnt/iso 2>/dev/null
  mount -t udf -o ro /dev/mapper/h4yiso /mnt/iso || { rm -f "$W/iso.done"; bad "ISO laesst sich nicht oeffnen (kaputter Download? wird beim naechsten Mal geprueft)"; wl_cleanup; return 1; }
  [ -f /mnt/iso/sources/boot.wim ] || { bad "keine Windows-Installations-ISO"; wl_cleanup; return 1; }
  local img=/mnt/iso/sources/install.wim; [ -f $img ] || img=/mnt/iso/sources/install.esd
  say "kopiere Setup-Dateien auf den Stick ..."
  wl_copy_tree /mnt/iso $STICK 1 || { wl_cleanup; return 1; }
  ok "Setup-Dateien kopiert"
  wl_image "$img" $STICK || { wl_cleanup; return 1; }
  wl_cleanup
  wl_unattend $STICK "$UIDX"
  [ "${KEEPISO:-0}" = 1 ] || rm -f "$W"/iso.[0-9]* "$W/iso.done" "$W/iso.len"
  date > "$W/ready"; sync
  ok "FERTIG - beim naechsten Start vom Stick startet automatisch das Windows-Setup."
  return 0
}

wl_cleanup() {
  umount /mnt/iso 2>/dev/null
  dmsetup remove h4yiso 2>/dev/null
  losetup -a 2>/dev/null | grep -F "/2H4Y/WINLOAD/iso." | cut -d: -f1 | while read -r l; do losetup -d "$l"; done
}

# ------------------------------------------------------------------ WSL-Modus (in Windows)
wsl_pick_stick() {
  local list=() l lab
  for l in d e f g h i j k l m n o p q r s t u v w x y z; do
    [ -d "/mnt/$l" ] || { mkdir -p "/mnt/$l"; mount -t drvfs "${l^^}:" "/mnt/$l" 2>/dev/null || { rmdir "/mnt/$l" 2>/dev/null; continue; }; }
    mountpoint -q "/mnt/$l" || continue
    lab=""; [ -f "/mnt/$l/2H4Y/WIN/StickDoc.ps1" ] && lab="StickDoc"; [ -f "/mnt/$l/2H4Y/BOOT/system.id" ] && lab="2H4Y System"
    list+=("$l" "Laufwerk ${l^^}: $lab")
  done
  [ ${#list[@]} -eq 0 ] && { msg "Kein Laufwerk gefunden. Stick einstecken und 2H4Y System neu starten."; return 1; }
  menu "Ziel-Stick" "Auf welchen USB-Stick (FAT32, ab 8 GB)?\nACHTUNG: nicht die Windows-Platte C: waehlen." "${list[@]}"
}

wl_wsl() {
  local d root base iso len ex own
  d=$(wsl_pick_stick) || return 1
  root=/mnt/$d
  wl_conf "$root"
  base=/mnt/c/Users/Public/2H4Y/WIN10; mkdir -p "$base"
  iso=$base/win10.iso
  say "pruefe Internet ..."; net_ready || { bad "kein Internet"; return 1; }
  if [ ! -f "$base/iso.done" ]; then
    wl_get_url || return 1
    len=$(wl_len "$URL")
    case "$len" in ''|*[!0-9]*) bad "Download-Link funktioniert nicht"; return 1 ;; esac
    say "lade Windows 10 nach C:\\Users\\Public\\2H4Y\\WIN10 ($((len/1024/1024)) MB) ..."
    curl -L -A "$UA" --fail -C - --retry 5 -o "$iso" --progress-bar "$URL" || { bad "Download fehlgeschlagen - nochmal starten, er macht weiter"; return 1; }
    date > "$base/iso.done"; ok "Download fertig"
  fi
  ex=$base/x; rm -rf "$ex"; mkdir -p "$ex"
  say "entpacke ISO (7-Zip) ..."
  7z x -y -o"$ex" "$iso" >/dev/null || { bad "Entpacken fehlgeschlagen"; return 1; }
  own=0; [ -f "$root/2H4Y/BOOT/system.id" ] && own=1
  say "kopiere Setup-Dateien auf ${d^^}: ..."
  wl_copy_tree "$ex" "$root" $own || return 1
  local img=$ex/sources/install.wim; [ -f "$img" ] || img=$ex/sources/install.esd
  WLTMP=$base/tmp wl_image "$img" "$root" || return 1
  wl_unattend "$root" "$UIDX"
  [ $own = 1 ] && date > "$root/2H4Y/WINLOAD/ready"
  rm -rf "$ex"
  ok "FERTIG - Stick ${d^^}: ist ein Windows-10-Installationsstick. Die ISO bleibt in C:\\Users\\Public\\2H4Y\\WIN10 (loeschen spart 6 GB)."
}

# ------------------------------------------------------------------ Menue
winload_menu() {
  local c
  while :; do
    c=$(menu "Windows 10" "Windows 10 laden und den Stick zum Installationsstick machen.\nDer Stick bleibt dabei 2H4Y-System-Stick." \
        1 "Windows 10 laden + Stick vorbereiten" \
        2 "Neu laden (alte Windows-Dateien ersetzen)" \
        3 "Download-Link eingeben (falls Microsoft blockt)" \
        4 "Edition waehlen (Pro / Home)" \
        5 "Neustart ins Windows-Setup" \
        0 "zurueck") || return
    case $c in
      1) clear; if [ "$H4Y_MODE" = wsl ]; then wl_wsl; else wl_boot 0; fi; pause ;;
      2) clear; if [ "$H4Y_MODE" = wsl ]; then rm -f /mnt/c/Users/Public/2H4Y/WIN10/iso.done /mnt/c/Users/Public/2H4Y/WIN10/win10.iso; wl_wsl; else wl_boot 1; fi; pause ;;
      3) local base=$STICK; [ "$H4Y_MODE" = wsl ] && base=/mnt/$(wsl_pick_stick || echo x)
         local u; u=$(input "Link 'Windows 10 64-bit' von microsoft.com/de-de/software-download/windows10ISO einfuegen (gilt 24 h). Leer = loeschen." "" "Download-Link") || continue
         mkdir -p "$base/2H4Y/WINLOAD"
         if [ -z "$u" ]; then rm -f "$base/2H4Y/WINLOAD/url.txt"; else printf '%s\r\n' "$u" > "$base/2H4Y/WINLOAD/url.txt"; fi ;;
      4) local base=$STICK; [ "$H4Y_MODE" = wsl ] && base=/mnt/$(wsl_pick_stick || echo x)
         local e; e=$(menu "Edition" "Die Edition, die der PC schon hatte - dann aktiviert sich Windows von allein." Pro "Windows 10 Pro" Home "Windows 10 Home") || continue
         local cf=$base/2H4Y/WINLOAD/winload.conf; mkdir -p "$(dirname "$cf")"
         [ -f "$cf" ] || printf 'EDITION=Pro\r\nLANGNAME=German\r\nLOCALE=de-DE\r\nPRODUCT=2618\r\n' > "$cf"
         sed -i "s/^EDITION=.*/EDITION=$e\r/" "$cf"; msg "Edition: Windows 10 $e" ;;
      5) if [ "$H4Y_MODE" = wsl ]; then msg "In Windows: PC neu starten, F12/F11/Esc/F8 druecken und den Stick (UEFI) waehlen. Das 2H4Y-Startmenue startet das Setup automatisch, sobald Windows auf dem Stick bereit ist."
         elif [ -f $STICK/2H4Y/WINLOAD/ready ]; then ask "Jetzt neu starten? Das Startmenue des Sticks startet dann automatisch das Windows-Setup." && { sync; systemctl reboot; }
         else msg "Noch kein Windows auf dem Stick - erst 'Windows 10 laden'."; fi ;;
      0) return ;;
    esac
  done
}
