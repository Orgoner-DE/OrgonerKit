#!/bin/bash
# Baut das 2H4Y System aus Ubuntu 24.04 (noble).
#   sudo ./build.sh VERSION
# Ergebnis in out/:
#   2H4Y-System-VERSION-boot.zip   (Dateien fuer die Stick-Wurzel, FAT32)
#   2H4Y-System-VERSION-wsl.tar.gz (dieselbe Umgebung fuer Windows/WSL)
#   *.sha256
set -euo pipefail
VER=${1:-0.0.0}
HERE=$(cd "$(dirname "$0")" && pwd)
W=${WORK:-$HERE/work}; OUT=$HERE/out
MIRROR=${MIRROR:-http://archive.ubuntu.com/ubuntu}
SUITE=noble
RF=$W/rootfs
mkdir -p "$W" "$OUT"; rm -f "$OUT"/*
export DEBIAN_FRONTEND=noninteractive LC_ALL=C

step() { echo; echo "=== $*"; }

# ------------------------------------------------------------------ Basis
if [ ! -f "$W/.base-ok" ]; then
  step "debootstrap $SUITE"
  rm -rf "$RF"
  debootstrap --variant=minbase --arch=amd64 $SUITE "$RF" "$MIRROR" >/dev/null
  touch "$W/.base-ok"
fi

mounts() {
  mount --bind /dev "$RF/dev"; mount --bind /dev/pts "$RF/dev/pts"
  mount -t proc proc "$RF/proc"; mount -t sysfs sys "$RF/sys"
}
umounts() { for m in dev/pts dev proc sys; do umount -lf "$RF/$m" 2>/dev/null || true; done; }
trap umounts EXIT

cat > "$RF/etc/apt/sources.list" <<EOF
deb $MIRROR $SUITE main restricted universe
deb $MIRROR $SUITE-updates main restricted universe
deb http://security.ubuntu.com/ubuntu $SUITE-security main restricted universe
EOF
# keine Doku/Manpages/fremden Sprachen (spart Platz)
cat > "$RF/etc/dpkg/dpkg.cfg.d/01-2h4y-nodoc" <<'EOF'
path-exclude /usr/share/doc/*
path-include /usr/share/doc/*/copyright
path-exclude /usr/share/man/*
path-exclude /usr/share/info/*
path-exclude /usr/share/locale/*
path-include /usr/share/locale/de/*
path-include /usr/share/locale/locale.alias
EOF
echo 'APT::Install-Recommends "false";' > "$RF/etc/apt/apt.conf.d/99-2h4y"
rm -f "$RF/etc/resolv.conf"; cp /etc/resolv.conf "$RF/etc/resolv.conf" 2>/dev/null || echo "nameserver 1.1.1.1" > "$RF/etc/resolv.conf"
# keine Dienste im Bau-Chroot starten
printf '#!/bin/sh\nexit 101\n' > "$RF/usr/sbin/policy-rc.d"; chmod +x "$RF/usr/sbin/policy-rc.d"

step "Pakete"
mounts
chroot "$RF" bash -c "echo 'keyboard-configuration keyboard-configuration/layoutcode string de' | debconf-set-selections"
chroot "$RF" apt-get -q update
chroot "$RF" apt-get -q -y install \
  systemd systemd-sysv udev kmod dbus iproute2 iputils-ping network-manager wpasupplicant iw wireless-regdb rfkill \
  ca-certificates curl jq wimtools p7zip-full dmsetup ntfs-3g dosfstools exfatprogs e2fsprogs parted gdisk fdisk \
  efibootmgr smartmontools nvme-cli hdparm clamav clamav-freshclam whiptail nano less mc pciutils usbutils rsync lsof \
  locales console-setup kbd keyboard-configuration grub-pc-bin grub2-common tzdata bash-completion procps psmisc htop \
  unzip zip file util-linux sudo
chroot "$RF" apt-get -q -y dist-upgrade

step "Konfiguration"
cp -a "$HERE/files/." "$RF/"
mkdir -p "$RF/mnt/stick" "$RF/mnt/persist" "$RF/mnt/system" "$RF/mnt/win" "$RF/mnt/iso"
echo "$VER" > "$RF/usr/lib/2h4y/VERSION"
chmod +x "$RF/usr/local/bin/2h4y"
echo 2h4y > "$RF/etc/hostname"
printf '127.0.0.1 localhost\n127.0.1.1 2h4y\n' > "$RF/etc/hosts"
sed -i 's/^# *de_DE.UTF-8/de_DE.UTF-8/' "$RF/etc/locale.gen"; grep -q '^de_DE.UTF-8' "$RF/etc/locale.gen" || echo 'de_DE.UTF-8 UTF-8' >> "$RF/etc/locale.gen"
chroot "$RF" locale-gen >/dev/null
ln -sf /usr/share/zoneinfo/Europe/Berlin "$RF/etc/localtime"; echo Europe/Berlin > "$RF/etc/timezone"
chroot "$RF" passwd -l root >/dev/null
chroot "$RF" systemctl enable NetworkManager 2h4y-test.service >/dev/null 2>&1 || true
for s in clamav-freshclam apt-daily.timer apt-daily-upgrade.timer e2scrub_reap.service systemd-timesyncd; do chroot "$RF" systemctl disable $s >/dev/null 2>&1 || true; done
chroot "$RF" systemctl mask systemd-networkd-wait-online.service NetworkManager-wait-online.service >/dev/null 2>&1 || true
: > "$RF/etc/fstab"
echo "2H4Y System $VER - 2HARD4YOU // MITTELTHUERINGEN 777" > "$RF/etc/issue.net"
printf '\n  \\e[1;35m2H4Y // SYSTEM %s\\e[0m  -  2HARD4YOU // MITTELTHUERINGEN 777\n\n' "$VER" > "$RF/etc/issue"

step "Kernel, Module, Firmware"
mkdir -p "$W/pkgs"; cd "$W/pkgs"; rm -f *.deb
K=$(chroot "$RF" apt-cache depends linux-image-generic | grep -o 'linux-image-[0-9][^ ]*-generic' | head -1); KV=${K#linux-image-}
echo "Kernel $KV"
chroot "$RF" bash -c "cd /tmp && apt-get download $K linux-modules-$KV linux-modules-extra-$KV linux-firmware-intel-wireless linux-firmware-realtek linux-firmware-mediatek linux-firmware-broadcom-wireless linux-firmware-qualcomm-wireless shim-signed grub-efi-amd64-signed busybox-static >/dev/null && mv /tmp/*.deb /root/"
mv "$RF"/root/*.deb .
X=$W/x; rm -rf "$X"; mkdir -p "$X"
for d in linux-image-*.deb linux-modules-*.deb shim-signed*.deb grub-efi-amd64-signed*.deb busybox-static*.deb; do dpkg -x "$d" "$X"; done
# Module ins System
mkdir -p "$RF/usr/lib/modules"; rm -rf "$RF/usr/lib/modules/$KV"
cp -a "$X/usr/lib/modules/$KV" "$RF/usr/lib/modules/" 2>/dev/null || cp -a "$X/lib/modules/$KV" "$RF/usr/lib/modules/"
chroot "$RF" depmod $KV
# Firmware: WLAN/LAN-Chips (Intel, Realtek, MediaTek, Atheros/Qualcomm, Broadcom) + Grafik-Grundlagen
FW=$W/fw; rm -rf "$FW"; mkdir -p "$FW"
for d in linux-firmware-*.deb; do dpkg -x "$d" "$FW"; done
mkdir -p "$RF/usr/lib/firmware"
cp -a "$FW/usr/lib/firmware/." "$RF/usr/lib/firmware/" 2>/dev/null || cp -a "$FW/lib/firmware/." "$RF/usr/lib/firmware/"
# sehr grosse, fuer einen Rettungsstick unnoetige Teile weglassen (Server-/Mobilfunk-Chips)
rm -rf "$RF/usr/lib/firmware/ath11k/IPQ"* "$RF/usr/lib/firmware/ath11k/QCN"* "$RF/usr/lib/firmware/ath12k" "$RF/usr/lib/firmware/qcom" "$RF/usr/lib/firmware/mediatek/mt8"* "$RF/usr/lib/firmware/mediatek/sof"* 2>/dev/null || true
du -sh "$RF/usr/lib/firmware" "$RF/usr/lib/modules"

step "Aufraeumen"
chroot "$RF" apt-get -q -y clean
rm -rf "$RF"/var/lib/apt/lists/* "$RF"/var/cache/apt/*.bin "$RF"/tmp/* "$RF"/var/log/*.log "$RF"/root/*.deb
rm -f "$RF/usr/sbin/policy-rc.d" "$RF/etc/resolv.conf"; ln -sf ../run/NetworkManager/resolv.conf "$RF/etc/resolv.conf" 2>/dev/null || true
: > "$RF/etc/machine-id"
umounts; trap - EXIT

step "System-Abbild (squashfs)"
mkdir -p "$W/stick/2H4Y/SYSTEM"
mksquashfs "$RF" "$W/stick/2H4Y/SYSTEM/system.sfs" -noappend -comp xz -Xbcj x86 -b 1M -e proc sys dev run tmp boot -quiet
ls -la "$W/stick/2H4Y/SYSTEM/system.sfs"

step "WSL-Paket"
tar -C "$RF" --numeric-owner --exclude=./usr/lib/modules --exclude=./usr/lib/firmware --exclude=./boot \
    --exclude=./proc/* --exclude=./sys/* --exclude=./dev/* -czf "$OUT/2H4Y-System-$VER-wsl.tar.gz" .

step "Initramfs"
R=$W/initrd; rm -rf "$R"; mkdir -p $R/{bin,sbin,proc,sys,dev,tmp,stick,lower,persist,newroot}
cp "$X/usr/bin/busybox" $R/bin/busybox
for a in $($R/bin/busybox --list); do [ -e $R/bin/$a ] || ln -s busybox $R/bin/$a; done
MODS="xhci_pci xhci_pci_renesas ehci_pci ohci_pci uhci_hcd usb_storage uas sd_mod sdhci_pci sdhci_acpi mmc_block rtsx_pci_sdmmc vfat nls_cp437 nls_iso8859_1 nls_utf8 squashfs overlay loop ext4 virtio_blk virtio_pci"
MB=$RF/usr/lib/modules/$KV
for m in $MODS; do modprobe -d "$RF" -S $KV --show-depends $m 2>/dev/null | awk '$1=="insmod"{print $2}' || true; done | sort -u | while read -r f; do
  rel=${f#$RF}; rel=${rel#/usr}; dst=$R${rel%.zst}; mkdir -p "$(dirname "$dst")"
  case "$f" in *.zst) zstd -qdf "$f" -o "$dst" ;; *) cp "$f" "$dst" ;; esac
done
cp "$MB"/modules.order "$MB"/modules.builtin* $R/lib/modules/$KV/ 2>/dev/null || true
depmod -b $R $KV
echo "Initramfs-Module: $(find $R/lib/modules -name '*.ko' | wc -l)"
cp "$HERE/initramfs/init" $R/init; cp "$HERE/initramfs/shutdown" $R/shutdown; chmod +x $R/init $R/shutdown
(cd $R && find . | cpio -o -H newc --quiet | gzip -9) > "$W/stick/2H4Y/BOOT.initrd"

step "Stick-Paket"
S=$W/stick; mkdir -p $S/EFI/BOOT $S/2H4Y/BOOT
cp -r "$HERE/stick/." $S/
mv $S/2H4Y/BOOT.initrd $S/2H4Y/BOOT/initrd.img
cp "$X/usr/lib/shim/shimx64.efi.signed.latest" $S/EFI/BOOT/BOOTX64.EFI
cp "$X/usr/lib/shim/mmx64.efi" $S/EFI/BOOT/mmx64.efi
cp "$X/usr/lib/grub/x86_64-efi-signed/grubx64.efi.signed" $S/EFI/BOOT/grubx64.efi
cp "$X/boot/vmlinuz-$KV" $S/2H4Y/BOOT/vmlinuz
cp "$HERE/LIESMICH-2H4Y-SYSTEM.txt" $S/
echo "$VER" > $S/2H4Y/BOOT/system.version
(cd $S && zip -q -0 -r "$OUT/2H4Y-System-$VER-boot.zip" .)
(cd "$OUT" && for f in *.zip *.tar.gz; do sha256sum "$f" > "$f.sha256"; done)
ls -la "$OUT"
