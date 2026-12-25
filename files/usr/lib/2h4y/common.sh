#!/bin/bash
# 2H4Y // SYSTEM - gemeinsame Funktionen (Boot-Modus und Windows/WSL-Modus)

H4Y_VER=$(cat /usr/lib/2h4y/VERSION 2>/dev/null || echo dev)
export NEWT_COLORS='
root=white,black
window=white,black
border=magenta,black
shadow=black,black
title=brightmagenta,black
button=black,magenta
actbutton=black,cyan
compactbutton=cyan,black
listbox=white,black
actlistbox=black,cyan
sellistbox=black,magenta
actsellistbox=black,cyan
textbox=white,black
acttextbox=black,cyan
entry=white,black
checkbox=cyan,black
actcheckbox=black,cyan
emptyscale=black,black
fullscale=magenta,magenta
helpline=cyan,black
roottext=brightcyan,black
label=cyan,black
'
BT="2HARD4YOU // MITTELTHUERINGEN 777  -  2H4Y System v$H4Y_VER"

# ------------------------------------------------------------------ Modus
if grep -qiE 'microsoft|wsl' /proc/sys/kernel/osrelease 2>/dev/null; then
  H4Y_MODE=wsl
else
  H4Y_MODE=boot
fi
[ -n "$H4Y_FORCE_MODE" ] && H4Y_MODE=$H4Y_FORCE_MODE
STICK=/mnt/stick
if [ "$H4Y_MODE" = wsl ]; then
  WINPUB=/mnt/c/Users/Public/2H4Y
  REPORTS=$WINPUB/REPORTS
else
  REPORTS=$STICK/2H4Y/REPORTS
fi
mkdir -p "$REPORTS" 2>/dev/null || REPORTS=/root/2h4y-reports
mkdir -p "$REPORTS" 2>/dev/null
LOGFILE="$REPORTS/System-$(hostname 2>/dev/null)-$(date +%Y%m%d).log"

M='\033[1;35m'; C='\033[1;36m'; G='\033[1;32m'; Y='\033[1;33m'; R='\033[1;31m'; N='\033[0m'
log()  { echo "$(date '+%F %T') $*" >> "$LOGFILE" 2>/dev/null; }
say()  { printf "$C[..]$N %s\n" "$*"; log "$*"; }
ok()   { printf "$G[OK]$N %s\n" "$*"; log "OK $*"; }
warn() { printf "$Y[!!]$N %s\n" "$*"; log "WARN $*"; }
bad()  { printf "$R[XX]$N %s\n" "$*"; log "FEHLER $*"; }

# ------------------------------------------------------------------ Dialoge (whiptail; mit H4Y_YES=1 ohne Rueckfrage)
H() { local l c; l=$(tput lines 2>/dev/null || echo 24); c=$(tput cols 2>/dev/null || echo 80); echo $((l>30?26:l-4)) $((c>100?90:c-4)); }
msg()   { [ -n "$H4Y_YES" ] && { echo "$1"; return 0; }; whiptail --backtitle "$BT" --title "${2:-2H4Y}" --ok-button "OK" --msgbox "$1" $(H); }
ask()   { [ -n "$H4Y_YES" ] && return 0; whiptail --backtitle "$BT" --title "${2:-Bestaetigen}" --yes-button "Ja" --no-button "Nein" --yesno "$1" $(H); }
input() { whiptail --backtitle "$BT" --title "${3:-Eingabe}" --ok-button "OK" --cancel-button "Abbrechen" --inputbox "$1" 10 76 "$2" 3>&1 1>&2 2>&3; }
pause() { [ -n "$H4Y_YES" ] && return 0; echo; printf "$M  Weiter mit Enter ...$N"; read -r _; }
showfile() { [ -n "$H4Y_YES" ] && { cat "$1"; return 0; }; whiptail --backtitle "$BT" --title "${2:-Bericht}" --ok-button "Zurueck" --scrolltext --textbox "$1" $(H); }
# menu "Titel" "Text" tag1 text1 tag2 text2 ...  -> gibt tag aus
menu() { local t=$1 x=$2; shift 2; local hw; hw=($(H)); whiptail --backtitle "$BT" --title "$t" --ok-button "Auswaehlen" --cancel-button "Zurueck" --menu "$x" ${hw[0]} ${hw[1]} $((hw[0]-8)) "$@" 3>&1 1>&2 2>&3; }

need_boot() {
  [ "$H4Y_MODE" = boot ] && return 0
  msg "Diese Funktion braucht direkten Zugriff auf die Hardware und geht nur, wenn der PC vom Stick ins 2H4Y System gestartet ist.\n\nIn Windows: StickDoc > 2H4Y System > 'Neustart ins Boot-System' oder beim Start F12/F11/Esc/F8 druecken und den Stick waehlen." "Nur im Boot-Modus"
  return 1
}

stick_ok() {
  [ "$H4Y_MODE" = boot ] && mountpoint -q $STICK && return 0
  return 1
}

# Datentraeger des Sticks (z. B. sda) - nie anfassen
stick_disk() {
  local src; src=$(findmnt -no SOURCE $STICK 2>/dev/null)
  [ -n "$src" ] && lsblk -no PKNAME "$src" 2>/dev/null | head -1
}

# interne Datentraeger (ohne Stick, ohne Loop/ROM)
internal_disks() {
  local s; s=$(stick_disk)
  lsblk -dno NAME,TYPE | awk '$2=="disk"{print $1}' | grep -v -x "${s:-NONE}" | grep -vE '^(loop|zram|sr|ram)'
}

# Netz da? sonst anbieten, WLAN einzurichten
net_check() { local u; for u in ${H4Y_NETCHECK:-https://github.com https://www.microsoft.com}; do curl -sI --max-time 10 -o /dev/null "$u" && return 0; done; return 1; }
net_ready() {
  if [ "$H4Y_MODE" = wsl ]; then net_check; return; fi
  for i in 1 2 3; do
    nm-online -q -t 20 2>/dev/null && net_check && return 0
    [ -n "$H4Y_YES" ] && { sleep 5; continue; }
    if ask "Keine Internetverbindung.\n\n- LAN-Kabel einstecken, oder\n- Handy per USB anschliessen und 'USB-Tethering' einschalten, oder\n- WLAN einrichten.\n\nJetzt WLAN einrichten?" "Internet"; then nmtui-connect; else sleep 5; fi
  done
  return 1
}

# Windows-Partitionen (NTFS) auf internen Platten: "name groesse label"
ntfs_parts() {
  local d
  for d in $(internal_disks); do
    lsblk -lnpo NAME,FSTYPE,SIZE,LABEL "/dev/$d" | awk '$2=="ntfs"{n=$1; s=$3; $1=$2=$3=""; sub(/^ +/,""); print n, s, ($0==""?"-":$0)}'
  done
}

# Windows-Partition lesend einhaengen -> /mnt/win ; Rueckgabe 0 wenn Windows-Ordner gefunden
mount_win_ro() {
  local p=$1
  mkdir -p /mnt/win; umount /mnt/win 2>/dev/null
  mount -t ntfs3 -o ro "$p" /mnt/win 2>/dev/null || ntfs-3g -o ro "$p" /mnt/win 2>/dev/null || return 2
  [ -d /mnt/win/Windows ] && return 0
  return 1
}

pick_windows_partition() {
  local list=() n s l
  while read -r n s l; do [ -n "$n" ] && list+=("$n" "$s  $l"); done < <(ntfs_parts)
  [ ${#list[@]} -eq 0 ] && { msg "Keine Windows-Partition (NTFS) auf den internen Laufwerken gefunden.\n\nBitLocker-verschluesselte Laufwerke erscheinen hier nicht (erst in Windows entsperren/entschluesseln)." "Windows-Partition"; return 1; }
  if [ ${#list[@]} -eq 2 ] || [ -n "$H4Y_YES" ]; then echo "${list[0]}"; return 0; fi
  menu "Windows-Partition" "Welche Partition?" "${list[@]}"
}

human() { numfmt --to=iec --suffix=B "$1" 2>/dev/null || echo "$1"; }
