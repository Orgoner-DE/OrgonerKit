#!/bin/bash
# Test-Stick (3 GB, MBR, FAT32) aus dem Bau-Ergebnis
set -e
S=/home/claude/sys/work/stick
rm -f part.img stick.img
truncate -s 4000M part.img
mkfs.fat -F 32 -n 2H4YSTICK part.img >/dev/null
export MTOOLS_SKIP_CHECK=1
mcopy -s -i part.img $S/* ::/
# Test-Startmenue: immer 2H4Y System mit Selbsttest, Ausgabe auch seriell
sed -e 's/^if \[ -f \/EFI\/2H4Y.*$/set default=1/' -e 's#set p="quiet loglevel=3 rdinit=/init"#set p="loglevel=3 rdinit=/init console=tty0 console=ttyS0 h4y.test"#' $S/EFI/ubuntu/grub.cfg > grub-test.cfg
mcopy -o -i part.img grub-test.cfg ::/EFI/ubuntu/grub.cfg
mmd -i part.img ::/2H4Y/TEST
cp run.sh run.tmp; mcopy -i part.img run.tmp ::/2H4Y/TEST/run.sh
md5sum < $S/EFI/BOOT/BOOTX64.EFI > shim.md5; mcopy -i part.img shim.md5 ::/2H4Y/TEST/shim.md5
echo 1 > phase; mcopy -i part.img phase ::/2H4Y/TEST/phase
truncate -s 1M head.img; cat head.img part.img > stick.img; rm part.img
python3 - <<'P'
import struct
f=open('stick.img','r+b'); size=f.seek(0,2); start=2048; n=(size//512)-start
e=bytes([0x80,0,0,0,0x0c,0,0,0])+struct.pack('<II',start,n)
mbr=bytearray(512); mbr[446:462]=e; mbr[510]=0x55; mbr[511]=0xaa
f.seek(0); f.write(mbr); f.close()
P
rm -f disk.img; truncate -s 1G disk.img
cp /usr/share/OVMF/OVMF_VARS_4M.ms.fd vars.fd
echo "Test-Stick fertig"
