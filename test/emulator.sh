#!/bin/bash
# Im Android-Emulator: installieren, Rechte geben, echten Scan starten, Bildschirm pruefen
set -x; O=out/emu; mkdir -p $O; APK=$(ls out/*.apk); P=de.h4y.blauzahn
tap() { for i in 1 2 3 4 5 6 7 8; do adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull -q /sdcard/u.xml $O/u.xml; XY=$(python3 -I - "$1" $O/u.xml <<'P'
import re,sys
t=open(sys.argv[2],encoding='utf-8').read()
for m in re.finditer(r'<node [^>]*>',t):
    n=m.group(0)
    if re.search(r'(text|content-desc)="[^"]*'+re.escape(sys.argv[1]),n):
        a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n).group(1)))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
P
); [ -n "$XY" ] && { adb shell input tap $XY; return 0; }; sleep 2; done; echo "nicht gefunden: $1"; return 1; }
adb install -r "$APK" || exit 1
for r in BLUETOOTH_SCAN BLUETOOTH_CONNECT ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do adb shell pm grant $P android.permission.$r; done
adb shell cmd location set-location-enabled true; adb shell cmd bluetooth_manager enable; sleep 6; adb shell settings get global bluetooth_on
NS=$(find $ANDROID_HOME/emulator -name netsim -type f | head -1); find $ANDROID_HOME/emulator -name "netsim*" | head; if [ -n "$NS" ]; then export LD_LIBRARY_PATH=$ANDROID_HOME/emulator/lib64; $NS version; $NS devices; $NS beacon create ble --help; $NS beacon create ble BZTEST --device-name BZTEST --address 24:0a:c4:11:22:33 --tx-power-level 4; $NS devices; fi; unset LD_LIBRARY_PATH # virtuelles Bluetooth-Geraet, falls der Emulator es kann
adb logcat -c; adb shell am start -W -n $P/.MainActivity; sleep 8; adb exec-out screencap -p > $O/1-start.png
tap "Scan starten" || exit 2; sleep 14; adb exec-out screencap -p > $O/2-scan.png; adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull -q /sdcard/u.xml $O/scan.xml; adb shell dumpsys bluetooth_manager | grep -A25 -i "blauzahn" | head -40 > $O/dumpsys.txt
grep -q "Scan stoppen" $O/scan.xml || { echo "Scan laeuft nicht"; adb logcat -d | tail -150 > $O/logcat.txt; exit 3; }
adb shell input keyevent HOME; sleep 2; adb shell am start -n $P/.MainActivity; sleep 4; adb exec-out screencap -p > $O/3-zurueck.png
tap "Scan stoppen"; sleep 2; tap "Mit Beispielger"; sleep 7; adb exec-out screencap -p > $O/4-beispiele.png; adb shell input tap 400 1780; sleep 2; adb exec-out screencap -p > $O/5-detail.png; adb shell input keyevent BACK; sleep 1; adb shell pidof $P; adb shell input tap 676 212; sleep 2; adb exec-out screencap -p > $O/6-einstellungen.png
adb shell pidof $P || { echo abgestuerzt; adb logcat -d | tail -200 > $O/logcat.txt; exit 4; }; adb logcat -d | grep -E "AndroidRuntime|FATAL|blauzahn|chromium" | tail -60 > $O/logcat.txt; grep -q "FATAL EXCEPTION" $O/logcat.txt && exit 5; exit 0
