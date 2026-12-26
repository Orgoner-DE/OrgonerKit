#!/bin/sh
timeout ${T:-1500} qemu-system-x86_64 -machine q35,smm=on -m 3072 -smp 2 \
 -global driver=cfi.pflash01,property=secure,value=on \
 -drive if=pflash,format=raw,unit=0,readonly=on,file=/usr/share/OVMF/OVMF_CODE_4M.secboot.fd \
 -drive if=pflash,format=raw,unit=1,file=vars.fd \
 -drive file=disk.img,if=virtio,format=raw \
 -netdev user,id=n -device e1000e,netdev=n \
 -display none -vga std -monitor unix:mon.sock,server,nowait -serial file:serial-nostick.log
