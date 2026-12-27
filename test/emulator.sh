#!/bin/bash
# Android-App gegen ein echtes DeskBlick (Electron unter Linux, nachgemachte Messwerte) auf demselben Rechner.
O=test/out; mkdir -p $O; adb install -r dist/DeskBlick-*-test.apk && adb logcat -c && adb shell am start -W -n de.h4y.deskblick/.MainActivity
for i in $(seq 1 60); do S=$(adb shell cat /proc/net/unix | grep -o 'webview_devtools_remote_[0-9]*' | head -1); [ -n "$S" ] && break; sleep 1; done; adb forward tcp:9222 localabstract:$S; adb shell dumpsys webviewupdate | grep -i 'current webview' | tee $O/webview.txt
timeout 420 xvfb-run -a -s "-screen 0 1920x1080x24" node test/emulator.mjs 2>&1 | tee $O/ablauf.txt; adb exec-out screencap -p > $O/ende.png; adb logcat -d -s DeskBlick AndroidRuntime chromium | tail -150 > $O/logcat.txt; grep -q 'ALLES OK' $O/ablauf.txt
