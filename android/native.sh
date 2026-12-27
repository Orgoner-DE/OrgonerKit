#!/bin/bash
# Uebersetzt libusb (eigene .so, LGPL) und libuvc + DeskBlick-Teil fuer Android. Braucht NDK=<Pfad zum Android-NDK>. Quellen sind auf feste Staende genagelt.
set -euo pipefail; cd "$(dirname "$0")"; S=${SRC:-build-native/src}; mkdir -p "$S"
get() { [ -d "$S/$1" ] || git clone -q --depth 1 -b "$2" "$3" "$S/$1"; [ "$(git -C "$S/$1" rev-parse HEAD)" = "$4" ] || { echo "$1: unerwarteter Stand"; exit 1; }; }
get libusb v1.0.29 https://github.com/libusb/libusb 15a7ebb4d426c5ce196684347d2b7cafad862626; get libuvc v0.0.9 https://github.com/libuvc/libuvc 448d78b9aa4f54172c1ca5b5d1b4a6b9b93f7957
U=$S/libusb/libusb; V=$S/libuvc; I=build-native/inc/libuvc; mkdir -p $I; cp native/libuvc_config.h $I/; T=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin; F="-O2 -fPIC -shared -Wl,-z,max-page-size=16384 -Wl,--no-undefined -Wl,-s -pthread"
for A in arm64-v8a:aarch64-linux-android armeabi-v7a:armv7a-linux-androideabi x86_64:x86_64-linux-android; do O=libs/${A%%:*}; CC=$T/${A##*:}26-clang; mkdir -p $O
  $CC $F -fvisibility=hidden -I$S/libusb/android -I$U -I$U/os $U/{core,descriptor,hotplug,io,strerror,sync}.c $U/os/{linux_usbfs,linux_netlink,events_posix,threads_posix}.c -Wl,-soname,libusb1.0.so -llog -o $O/libusb1.0.so
  $CC $F -Ibuild-native/inc -I$V/include -I$U $V/src/{ctrl,ctrl-gen,device,diag,frame,init,stream,misc}.c native/dbuvc.c -L$O -lusb1.0 -llog -Wl,-soname,libdbuvc.so -o $O/libdbuvc.so; done
ls -la libs/*
