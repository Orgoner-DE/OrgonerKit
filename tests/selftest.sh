#!/bin/bash
# 2H4Y System - Selbsttest in QEMU (laeuft per 2h4y-test.service, Ausgabe auf ttyS0)
T=/mnt/stick/2H4Y/TEST
PH=$(cat $T/phase 2>/dev/null || echo 1)
# Ausgabe in eine Datei (die serielle Konsole wird von getty uebernommen)
exec > $T/out-$PH.log 2>&1
pass=0; fail=0
t_ok()  { echo "TEST-OK   $*"; pass=$((pass+1)); }
t_nok() { echo "TEST-FAIL $*"; fail=$((fail+1)); }
chk()  { if eval "$2"; then t_ok "$1"; else t_nok "$1"; fi; }
echo "===== 2H4Y SELBSTTEST Phase $PH ====="
. /usr/lib/2h4y/common.sh
. /usr/lib/2h4y/winload.sh
. /usr/lib/2h4y/bootdoc.sh
. /usr/lib/2h4y/tools.sh
export H4Y_YES=1

if [ "$PH" = 1 ]; then
  chk "Version"            '[ -n "$(2h4y version)" ] && 2h4y version'
  chk "Boot-Modus"         '[ "$H4Y_MODE" = boot ]'
  chk "Stick eingehaengt"  'mountpoint -q /mnt/stick'
  chk "Overlay-Root"       'findmnt -no FSTYPE / | grep -q overlay'
  chk "Secure Boot an"     'od -An -t u1 /sys/firmware/efi/efivars/SecureBoot-8be4df61-93ca-11d2-aa0d-00e098032b8c 2>/dev/null | awk "{exit !(\$5==1)}"'
  chk "Tastatur de"        'grep -q "XKBLAYOUT=\"de\"" /etc/default/keyboard'
  chk "Netzwerk (NM)"      'nm-online -q -t 60'
  chk "Entwicklung: Menue da"  'type dev_menu >/dev/null && [ -f /usr/lib/2h4y/2H4Y-Dev.ps1 ]'
  chk "Entwicklung: VS Code laden (liegt danach auf dem Stick)" 'dev_get_cli && [ -x /mnt/stick/2H4Y/DEV/linux/code ] && /mnt/stick/2H4Y/DEV/linux/code --version'
  chk "Stick-Platte erkannt" '[ "$(stick_disk)" = sda ]'
  chk "interne Platte vda" 'internal_disks | grep -qx vda'

  echo "--- interne Test-Platte vorbereiten (GPT: EFI + NTFS 'Windows')"
  sgdisk -Z /dev/vda >/dev/null 2>&1; sgdisk -n1:0:+200M -t1:ef00 -n2:0:0 -t2:0700 /dev/vda >/dev/null && partprobe /dev/vda; udevadm settle; sleep 2
  mkfs.vfat -F32 /dev/vda1 >/dev/null && mkntfs -Q -L Windows /dev/vda2 >/dev/null
  mkdir -p /tmp/e /tmp/n; mount /dev/vda1 /tmp/e; mkdir -p /tmp/e/EFI/Microsoft/Boot; echo x > /tmp/e/EFI/Microsoft/Boot/bootmgfw.efi; echo x > /tmp/e/EFI/Microsoft/Boot/BCD; umount /tmp/e
  ntfs-3g /dev/vda2 /tmp/n; mkdir -p /tmp/n/Windows/System32/drivers /tmp/n/Users/Tester/Documents /tmp/n/Users/Tester/Desktop /tmp/n/Users/Tester/Downloads /tmp/n/Users/Public
  echo "Mein Dokument" > /tmp/n/Users/Tester/Documents/brief.txt; head -c 300000 /dev/urandom > /tmp/n/Users/Tester/Desktop/bild.jpg
  printf 'X5O!P%%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*' > /tmp/n/Users/Tester/Downloads/eicar.com
  E_MD5=$(md5sum /tmp/n/Users/Tester/Downloads/eicar.com | cut -d' ' -f1); E_SZ=$(stat -c %s /tmp/n/Users/Tester/Downloads/eicar.com)
  umount /tmp/n
  chk "Windows-Partition gefunden" 'ntfs_parts | grep -q vda2'

  echo "--- Boot-Doktor"
  efibootmgr -v | grep -i bootmgfw | cut -c1-60
  out=$(bootdoc_run 0 2>&1); echo "$out" | tail -6
  chk "Diagnose: Eintrag fehlt (1962)" 'echo "$out" | grep -q "Kein UEFI-Starteintrag"'
  out=$(bootdoc_run 1 2>&1); echo "$out" | tail -6
  chk "Reparatur: Eintrag angelegt" 'efibootmgr -v | grep -qi "Windows Boot Manager.*bootmgfw"'
  e=$(efibootmgr -v | grep -i 'bootmgfw.efi' | head -1 | sed -E 's/^Boot([0-9A-Fa-f]{4}).*/\1/')
  chk "Reparatur: Windows zuerst" '[ "$(efibootmgr | awk -F": " "/^BootOrder/{print \$2}" | cut -d, -f1)" = "$e" ]'
  chk "Sicherung auf Stick" 'ls /mnt/stick/2H4Y/REPORTS/BootDoktor-* >/dev/null 2>&1'

  echo "--- Virenscan (Test-Signatur EICAR)"
  mkdir -p /tmp/db; echo "$E_MD5:$E_SZ:2H4Y.Test.EICAR" > /tmp/db/test.hdb
  out=$(H4Y_CLAMDB=/tmp/db scan_run full 2>&1); echo "$out" | tail -5
  chk "Fund gemeldet" 'echo "$out" | grep -q "Funde"'
  chk "Kopie in Quarantaene" 'find /mnt/stick/2H4Y/QUARANTAENE -name eicar.com | grep -q .'
  chk "Windows-Platte unveraendert" 'ntfs-3g -o ro /dev/vda2 /tmp/n && [ -f /tmp/n/Users/Tester/Downloads/eicar.com ]; r=$?; umount /tmp/n 2>/dev/null; [ $r = 0 ]'

  echo "--- Daten retten"
  out=$(rescue_run 2>&1); echo "$out" | tail -3
  chk "Dokumente gerettet" 'grep -rq "Mein Dokument" /mnt/stick/2H4Y/RETTUNG/'

  echo "--- Datentraeger-Bericht"
  disks_report >/dev/null 2>&1
  chk "Datentraeger-Bericht" 'ls /mnt/stick/2H4Y/REPORTS/Datentraeger-* >/dev/null 2>&1'

  echo "--- Windows 10 laden (lokaler Test-Server)"
  printf 'http://10.0.2.2:8000/test.iso\r\n' > /mnt/stick/2H4Y/WINLOAD/url.txt
  export H4Y_TESTARGS="h4y.chunk=52428800 h4y.split=60000000" H4Y_NETCHECK=http://10.0.2.2:8000/test.iso
  wl_boot 0 2>&1 | grep -v 'Splitting WIM' | tail -12
  chk "Windows bereit"      '[ -f /mnt/stick/2H4Y/WINLOAD/ready ] && [ -f /mnt/stick/EFI/2H4Y/winsetup.efi ]'
  chk "Abbild geteilt"      'ls /mnt/stick/sources/install*.swm | wc -l | grep -q 3'
  chk "Autoskript Index 2"  'grep -q "<Value>2</Value>" /mnt/stick/autounattend.xml'
  chk "Shim unangetastet"   '[ "$(md5sum < /mnt/stick/EFI/BOOT/BOOTX64.EFI)" = "$(cat /mnt/stick/2H4Y/TEST/shim.md5)" ]'
  chk "Download-Teile geloescht" '! ls /mnt/stick/2H4Y/WINLOAD/iso.0* >/dev/null 2>&1'
  rm -f /mnt/stick/2H4Y/WINLOAD/url.txt

  echo "--- Speicher (Persistenz) - beim ersten Start automatisch angelegt"
  chk "persist.img angelegt" '[ -f /mnt/stick/2H4Y/SYSTEM/persist.img ]'
  chk "Overlay auf persist.img" 'findmnt -no SOURCE /mnt/persist | grep -q loop'
  echo "2H4Y war hier" > /root/merker.txt

  echo "--- Stick-Start erzwingen"
  force_on
  chk "Eintrag '2H4Y Stick' an erster Stelle" 'force_status'
  chk "Eintrag zeigt auf den Stick" 'efibootmgr -v | grep -F "2H4Y Stick" | grep -qi "EFI.BOOT.BOOTX64.EFI"'

  echo "--- BIOS-Start einrichten"
  out=$(biosboot_run 2>&1); echo "$out" | tail -3
  chk "BIOS-Lader auf Stick" '[ -f /mnt/stick/2H4Y/BIOS/grub/i386-pc/core.img ] && [ -f /mnt/stick/2H4Y/BIOS/grub/grub.cfg ]'
  echo 2 > $T/phase
elif [ "$PH" = fo ]; then
  force_on; chk "erzwungen" force_status; echo done > $T/phase
elif [ "$PH" = 2 ]; then
  echo "--- Phase 2 (UEFI-Neustart): Persistenz"
  chk "Overlay auf persist.img" 'findmnt -no SOURCE /mnt/persist | grep -q loop'
  chk "Datei hat Neustart ueberlebt" 'grep -q "2H4Y war hier" /root/merker.txt'
  chk "Firmware hat ueber '2H4Y Stick' gestartet" '[ "$(efibootmgr | awk "/^BootCurrent/{print \$2}")" = "$(force_entries | head -1)" ]'
  force_off
  chk "Stick-Start aufgehoben" '[ -z "$(force_entries)" ]'
  echo bios > $T/phase
else
  echo "--- Phase 3: Start auf altem BIOS-PC (SeaBIOS)"
  chk "BIOS-Modus" '[ ! -d /sys/firmware/efi ]'
  chk "Stick eingehaengt" 'mountpoint -q /mnt/stick'
  chk "Persistenz auch im BIOS-Modus" 'grep -q "2H4Y war hier" /root/merker.txt'
  chk "Stick-Start im BIOS-Modus: sauberer Hinweis" '! force_on'
  echo done > $T/phase
fi
echo "===== ERGEBNIS Phase $PH: $pass ok, $fail Fehler ====="
sync
