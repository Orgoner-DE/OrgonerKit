#!/bin/bash
# 2H4Y // SYSTEM - Boot-Doktor: Fehler 1962 ("No operating system found") und Startprobleme
# Prueft UEFI-Starteintraege bzw. MBR/aktive Partition. Aendert nur nach Rueckfrage,
# sichert vorher den Zustand auf den Stick.

BOOTMGR='\EFI\Microsoft\Boot\bootmgfw.efi'
ESP_GUID=c12a7328-f81f-11d2-ba4b-00a0c93ec93b

bd_backup() {
  local f="$REPORTS/BootDoktor-$(date +%Y%m%d-%H%M%S).txt"
  { echo "== efibootmgr -v"; efibootmgr -v 2>&1; echo; echo "== lsblk"; lsblk -o NAME,SIZE,FSTYPE,PARTTYPE,PARTLABEL,LABEL,MOUNTPOINT 2>&1
    for d in $(internal_disks); do echo; echo "== sfdisk -d /dev/$d"; sfdisk -d /dev/$d 2>&1; done; } > "$f"
  ok "Sicherung des Startzustands: ${f#$STICK/}"
}

# ESPs auf internen Platten: "/dev/x part-nr disk"
bd_esps() {
  local d
  for d in $(internal_disks); do
    lsblk -lnpo NAME,PARTTYPE,PARTN "/dev/$d" 2>/dev/null | awk -v g=$ESP_GUID -v d=/dev/$d 'tolower($2)==g{print $1, $3, d}'
  done
}

bd_uefi() {
  local fix=$1 esp part disk found=0 entry order first n lst
  say "Startmodus: UEFI"
  while read -r esp part disk; do
    [ -z "$esp" ] && continue
    found=1
    mkdir -p /mnt/esp; umount /mnt/esp 2>/dev/null
    if ! mount -o ro "$esp" /mnt/esp 2>/dev/null; then warn "EFI-Partition $esp nicht lesbar"; continue; fi
    if [ -f /mnt/esp/EFI/Microsoft/Boot/bootmgfw.efi ]; then
      ok "Windows-Startdateien gefunden: $esp (Platte $disk, Partition $part)"
      [ -f /mnt/esp/EFI/Microsoft/Boot/BCD ] || warn "BCD-Startkonfiguration fehlt - Reparatur mit 'bcdboot' noetig (siehe Bericht)"
      WIN_ESP=$esp; WIN_PART=$part; WIN_DISK=$disk
    else
      warn "EFI-Partition $esp ohne Windows-Startdateien"
    fi
    umount /mnt/esp
  done < <(bd_esps)

  if [ $found = 0 ]; then
    bad "Keine EFI-Partition auf den internen Laufwerken."
    warn "Moegliche Ursachen: Windows wurde im alten BIOS-Modus installiert -> im BIOS-Setup 'CSM/Legacy' einschalten;"
    warn "oder die Festplatte wird nicht erkannt (Kabel, SATA-Modus RAID/AHCI im BIOS pruefen)."
    return 1
  fi
  if [ -z "$WIN_ESP" ]; then
    bad "Windows-Startdateien fehlen auf der EFI-Partition."
    bd_bcdboot_hint; return 1
  fi

  entry=$(efibootmgr -v 2>/dev/null | grep -i 'bootmgfw.efi' | head -1 | sed -E 's/^Boot([0-9A-Fa-f]{4}).*/\1/')
  order=$(efibootmgr 2>/dev/null | awk -F': ' '/^BootOrder/{print $2}')
  if [ -z "$entry" ]; then
    bad "Kein UEFI-Starteintrag fuer Windows - das ist die typische Ursache fuer Fehler 1962."
    if [ "$fix" = 1 ] && ask "Starteintrag 'Windows Boot Manager' neu anlegen und an die erste Stelle setzen?\n\nPlatte: $WIN_DISK\nPartition: $WIN_PART\nDatei: $BOOTMGR" "Boot-Doktor"; then
      bd_backup
      if efibootmgr -q --create --disk "$WIN_DISK" --part "$WIN_PART" --label "Windows Boot Manager" --loader "$BOOTMGR"; then
        ok "Starteintrag angelegt"
      else bad "Anlegen fehlgeschlagen (manche Firmware sperrt das - dann im BIOS-Setup 'Boot Option hinzufuegen')"; return 1; fi
      entry=$(efibootmgr -v | grep -i 'bootmgfw.efi' | head -1 | sed -E 's/^Boot([0-9A-Fa-f]{4}).*/\1/')
      order=$(efibootmgr | awk -F': ' '/^BootOrder/{print $2}')
    else return 1; fi
  else
    ok "UEFI-Starteintrag Boot$entry zeigt auf Windows"
  fi

  first=${order%%,*}
  if [ "${first^^}" = "${entry^^}" ]; then
    ok "Windows Boot Manager steht in der Startreihenfolge an erster Stelle"
  else
    warn "Startreihenfolge: $order - Windows (Boot$entry) steht nicht vorne"
    if [ "$fix" = 1 ] && ask "Windows Boot Manager (Boot$entry) an die erste Stelle der Startreihenfolge setzen?" "Boot-Doktor"; then
      bd_backup
      lst=$entry; for n in ${order//,/ }; do [ "${n^^}" != "${entry^^}" ] && lst="$lst,$n"; done
      efibootmgr -q -o "$lst" && ok "Neue Reihenfolge: $lst" || bad "Reihenfolge nicht aenderbar"
    fi
  fi
  # BootNext entfernen (haengt manchmal fest)
  efibootmgr 2>/dev/null | grep -q '^BootNext' && { [ "$fix" = 1 ] && efibootmgr -q -N && ok "haengendes BootNext entfernt"; }
  return 0
}

bd_bios() {
  local fix=$1 d act sig
  say "Startmodus: BIOS / Legacy"
  for d in $(internal_disks); do
    sig=$(dd if=/dev/$d bs=1 skip=510 count=2 2>/dev/null | od -An -tx1 | tr -d ' ')
    if [ "$sig" != "55aa" ]; then warn "/dev/$d: kein MBR-Startsektor"; continue; fi
    if sfdisk -l /dev/$d 2>/dev/null | grep -qi 'gpt'; then warn "/dev/$d ist GPT - Windows darauf startet nur per UEFI: im BIOS-Setup UEFI einschalten"; continue; fi
    act=$(sfdisk -l /dev/$d 2>/dev/null | awk '$2=="*"{print $1}' | head -1)
    if [ -n "$act" ]; then ok "/dev/$d: aktive Partition $act"; continue; fi
    bad "/dev/$d: keine aktive Partition - BIOS findet kein Betriebssystem (Fehler 1962)"
    local p; p=$(lsblk -lnpo NAME,FSTYPE "/dev/$d" | awk '$2=="ntfs"{print $1; exit}')
    if [ -n "$p" ] && [ "$fix" = 1 ] && ask "Partition $p als aktiv (startbar) markieren?" "Boot-Doktor"; then
      bd_backup
      sfdisk --activate /dev/$d "${p##*[!0-9]}" >/dev/null 2>&1 && ok "$p ist jetzt aktiv" || bad "Markieren fehlgeschlagen"
    fi
  done
}

bd_bcdboot_hint() {
  warn "Reparatur der Windows-Startdateien geht nur mit Windows-Werkzeugen:"
  warn " 1. Windows-10-Stick bauen (Menue Windows 10) und davon starten"
  warn " 2. 'Computerreparaturoptionen' > Problembehandlung > Eingabeaufforderung"
  warn " 3. eingeben:  bcdboot C:\\Windows   (C: ggf. anderer Buchstabe, mit 'dir C:\\' pruefen)"
}

bootdoc_run() {
  local fix=${1:-0}
  need_boot || return 1
  WIN_ESP=""; WIN_PART=""; WIN_DISK=""
  say "Boot-Doktor - interne Laufwerke: $(internal_disks | tr '\n' ' ')"
  [ -z "$(internal_disks)" ] && { bad "Keine interne Festplatte erkannt (Kabel? SATA-Modus RAID statt AHCI im BIOS? NVMe-Treiber?)"; return 1; }
  if [ -d /sys/firmware/efi ]; then bd_uefi "$fix"; else bd_bios "$fix"; fi
  local p
  p=$(ntfs_parts | head -1 | cut -d' ' -f1)
  if [ -n "$p" ]; then
    if mount_win_ro "$p"; then
      ok "Windows-Ordner auf $p lesbar"
      [ -f /mnt/win/hiberfil.sys ] && warn "Windows ist im Ruhezustand/Schnellstart - vor Reparaturen in Windows ganz herunterfahren (Shift + Herunterfahren)"
      umount /mnt/win
    else
      [ $? = 2 ] && warn "Windows-Partition $p nicht lesbar (BitLocker? beschaedigt?)"
    fi
  fi
  return 0
}

bootdoc_menu() {
  local c
  need_boot || return
  while :; do
    c=$(menu "Boot-Doktor" "Fehler 1962 / 'No operating system found' / Windows startet nicht." \
        1 "Pruefen (aendert nichts)" \
        2 "Pruefen und reparieren (mit Rueckfrage)" \
        3 "UEFI-Starteintraege anzeigen" \
        4 "Einmalig von Windows starten (BootNext)" \
        0 "zurueck") || return
    case $c in
      1) clear; bootdoc_run 0; pause ;;
      2) clear; bootdoc_run 1; pause ;;
      3) clear; efibootmgr -v 2>&1 | sed 's/\t/  /g' > /tmp/efi.txt; showfile /tmp/efi.txt "UEFI-Starteintraege" ;;
      4) local e; e=$(efibootmgr -v 2>/dev/null | grep -i 'bootmgfw.efi' | head -1 | sed -E 's/^Boot([0-9A-Fa-f]{4}).*/\1/')
         if [ -n "$e" ]; then efibootmgr -q -n "$e" && ask "Beim naechsten Start einmalig Windows (Boot$e). Jetzt neu starten?" && systemctl reboot
         else msg "Kein Windows-Starteintrag - erst 'Pruefen und reparieren'."; fi ;;
      0) return ;;
    esac
  done
}
