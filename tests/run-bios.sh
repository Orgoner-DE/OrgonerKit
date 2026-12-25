#!/bin/sh
timeout ${T:-900} qemu-system-x86_64 -machine q35 -m 3072 -smp 2 \
 -drive file=stick.img,if=none,id=s,format=raw -device qemu-xhci -device usb-storage,drive=s,removable=on,bootindex=0 \
 -drive file=disk.img,if=virtio,format=raw \
 -netdev user,id=n -device e1000e,netdev=n \
 -display none -vga std -serial file:serial-bios.log
