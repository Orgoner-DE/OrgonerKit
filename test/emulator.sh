#!/bin/bash
O=test/out/emu; mkdir -p $O; node test/make_models.mjs; sed 's/9990,ftp/990,ftp/; s/srv(9883/srv(8883/' test/lan_server.py > /tmp/lan.py; sudo python3 /tmp/lan.py > $O/drucker.txt 2>&1 &
adb install -r dist/SchichtWerk-*-test.apk && adb logcat -c && adb shell am start -W -n de.h4y.schichtwerk/.MainActivity; adb shell dumpsys webviewupdate | grep -i "current webview" > $O/webview.txt
for i in $(seq 1 60); do S=$(adb shell cat /proc/net/unix | grep -o 'webview_devtools_remote_[0-9]*' | head -1); [ -n "$S" ] && break; sleep 1; done; adb forward tcp:9222 localabstract:$S
timeout 600 node test/emulator.mjs > $O/ergebnis.txt 2>&1; echo "Ende $?" >> $O/ergebnis.txt; adb exec-out screencap -p > $O/ende.png; adb logcat -d -s SchichtWerk AndroidRuntime chromium | tail -150 > $O/logcat.txt; cat $O/ergebnis.txt; grep -q "ALLES OK" $O/ergebnis.txt
