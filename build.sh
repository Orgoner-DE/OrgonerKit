#!/bin/bash
# Baut den 2H4Y WinLoader (Stick-Dateien) aus Ubuntu-24.04-Paketen.
# Aufruf: ./build.sh VERSION   -> out/WinLoader-VERSION.zip
set -euo pipefail
VER=${1:-0.0.0}
HERE=$(cd "$(dirname "$0")" && pwd)
W=$HERE/work; OUT=$HERE/out
rm -rf "$W" "$OUT"; mkdir -p "$W/pkgs" "$W/x" "$OUT"
cd "$W/pkgs"
K=$(apt-cache depends linux-image-generic | grep -o 'linux-image-[0-9][^ ]*-generic' | head -1); KV=${K#linux-image-}
apt-get download shim-signed grub-efi-amd64-signed "$K" "linux-modules-$KV" "linux-modules-extra-$KV" busybox-static dmsetup libdevmapper1.02.1 ca-certificates >/dev/null
for d in *.deb; do dpkg -x "$d" "$W/x"; done
X=$W/x
echo "Kernel $KV"

R=$W/initrd; mkdir -p $R/{bin,sbin,lib,lib64,usr/bin,usr/lib,etc/ssl,proc,sys,dev,tmp,mnt,run}
cp $X/usr/bin/busybox $R/bin/busybox
for a in $($R/bin/busybox --list); do [ -e $R/bin/$a ] || ln -s busybox $R/bin/$a; done
# dynamische Programme + Bibliotheken
cp $X/sbin/dmsetup $R/bin/ 2>/dev/null || cp $X/usr/sbin/dmsetup $R/bin/
for p in /usr/bin/curl /usr/bin/jq /usr/bin/wimlib-imagex; do cp -L $p $R/bin/; done
for b in $R/bin/curl $R/bin/jq $R/bin/wimlib-imagex $R/bin/dmsetup; do
  LD_LIBRARY_PATH=$X/lib/x86_64-linux-gnu:$X/usr/lib/x86_64-linux-gnu ldd $b | grep -o '/[^ ]*' | while read l; do
    [ -f "$l" ] || continue
    case "$l" in /lib64/*) cp --update=none -L "$l" $R/lib64/ ;; *) cp --update=none -L "$l" $R/lib/ ;; esac
  done
done
# eigene libdevmapper aus dem Paket bevorzugen
cp -L $X/usr/lib/x86_64-linux-gnu/libdevmapper.so.1.02.1 $R/lib/
# CA-Zertifikate (Mozilla-Liste aus dem Paket)
cat $X/usr/share/ca-certificates/mozilla/*.crt > $R/etc/ssl/ca.crt
# Module: Abhaengigkeiten aufloesen, entpacken
depmod -b $X $KV
MODS="xhci_pci ehci_pci ohci_pci uhci_hcd usb_storage uas udf nls_cp437 nls_iso8859_1 nls_utf8 e1000e e1000 igb igc r8169 tg3 alx atl1c bnx2 virtio_net virtio_pci r8152 cdc_ether cdc_ncm rndis_host ipheth ax88179_178a asix"
for m in $MODS; do
  modprobe -d $X -S $KV --show-depends $m 2>/dev/null | awk '$1=="insmod"{print $2}' || true
done | sort -u | while read f; do
  rel=${f#$X}; dst=$R${rel%.zst}; mkdir -p "$(dirname "$dst")"
  case "$f" in *.zst) zstd -qdf "$f" -o "$dst" ;; *) cp "$f" "$dst" ;; esac
done
cp $X/lib/modules/$KV/modules.order $X/lib/modules/$KV/modules.builtin* $R/lib/modules/$KV/ 2>/dev/null || true
depmod -b $R $KV
echo "Module: $(find $R/lib/modules -name '*.ko' | wc -l)"
cp $HERE/rootfs/init $R/init; chmod +x $R/init
cp -r $HERE/rootfs/etc/* $R/etc/; chmod +x $R/etc/udhcpc.script
echo "$VER" > $R/etc/winloader.version
(cd $R && find . | cpio -o -H newc --quiet | gzip -9) > $W/initrd.img

S=$W/stick; mkdir -p $S
cp -r $HERE/stick/. $S/
mkdir -p $S/EFI/BOOT $S/2H4Y/BOOT
cp $X/usr/lib/shim/shimx64.efi.signed.latest $S/EFI/BOOT/BOOTX64.EFI
cp $X/usr/lib/shim/mmx64.efi $S/EFI/BOOT/mmx64.efi
cp $X/usr/lib/grub/x86_64-efi-signed/grubx64.efi.signed $S/EFI/BOOT/grubx64.efi
cp $X/boot/vmlinuz-$KV $S/2H4Y/BOOT/vmlinuz
cp $W/initrd.img $S/2H4Y/BOOT/initrd.img
cp $HERE/LIESMICH-WINLOADER.txt $S/
echo "$VER" > $S/2H4Y/BOOT/winloader.version
(cd $S && zip -qr $OUT/WinLoader-$VER.zip .)
(cd $OUT && sha256sum WinLoader-$VER.zip > WinLoader-$VER.zip.sha256)
ls -la $OUT; du -sh $S/2H4Y/BOOT/*
