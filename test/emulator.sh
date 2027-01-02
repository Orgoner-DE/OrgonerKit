#!/bin/bash
# Im Android-Emulator: installieren, Rechte geben, echten Scan starten, Bildschirm pruefen
set -x; O=out/emu; mkdir -p $O; trap 'adb logcat -d -b all | grep -E "AndroidRuntime|FATAL|blauzahn|am_crash|am_proc_died|am_kill|lowmemory|lmkd|DEBUG  |tombstone|am_anr" | grep -v "uiautomator\|uid 2000\|Calling main\|Shutting down VM\|boot image\|lock profiling" | tail -140 > $O/logcat.txt' EXIT; APK=$(ls out/*.apk); P=de.h4y.blauzahn
tap() { for i in 1 2 3 4 5 6 7 8; do adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull -q /sdcard/u.xml $O/u.xml; XY=$(python3 -I - "$1" $O/u.xml <<'P'
import re,sys
t=open(sys.argv[2],encoding='utf-8').read()
for m in re.finditer(r'<node [^>]*>',t):
    n=m.group(0)
    if re.search(r'(text|content-desc)="[^"]*'+re.escape(sys.argv[1]),n):
        a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n).group(1)))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
P
); grep -q 'text="Wait"' $O/u.xml && adb shell input tap 320 1360; [ -n "$XY" ] && { adb shell input tap $XY; return 0; }; sleep 2; done; echo "nicht gefunden: $1"; return 1; }
adb shell settings put global hide_error_dialogs 1; sleep 60; adb install -r "$APK" || exit 1
for r in BLUETOOTH_SCAN BLUETOOTH_CONNECT ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do adb shell pm grant $P android.permission.$r; done
adb shell cmd location set-location-enabled true; adb shell cmd bluetooth_manager enable; sleep 6; adb shell settings get global bluetooth_on
# virtueller Bluetooth-Lautsprecher, haengt sich in die Funk-Simulation des Emulators
pip install -q bumble==0.0.236 grpcio 2>&1 | tail -1; (timeout 400 python3 test/funkgeraet.py > $O/funkgeraet.txt 2>&1 &); sleep 8; cat $O/funkgeraet.txt
adb logcat -c; adb shell am start -W -n $P/.MainActivity; sleep 8; adb exec-out screencap -p > $O/1-start.png
K="904 211"; Z="676 211"; shot() { adb exec-out screencap -p > $O/$1.png; } # waehrend der Suche aendert sich die Liste staendig, deshalb feste Punkte statt uiautomator
tap "Scan starten" || exit 2; sleep 25; shot 2-scan; adb shell pidof $P || { echo "waehrend der Suche abgestuerzt"; exit 4; };  adb shell dumpsys bluetooth_manager | grep -A25 -i "blauzahn" | head -40 > $O/dumpsys.txt
adb shell input tap $K; sleep 2; adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull -q /sdcard/u.xml $O/scan.xml
grep -q "Scan starten" $O/scan.xml || { echo "Stopp ging nicht"; exit 3; }
if grep -q "^sendet" $O/funkgeraet.txt; then for w in BZTEST-LE BZTEST-BOX Lautsprecher; do grep -q "$w" $O/scan.xml || { echo "nicht empfangen: $w"; adb logcat -d | tail -150 > $O/logcat.txt; exit 3; }; done; grep -q 'text="weg"' $O/scan.xml && { echo "Signal fehlt"; exit 3; }; echo "EMPFANG OK"; fi
adb shell input tap $K; sleep 2; adb shell input keyevent HOME; sleep 2; adb shell am start -n $P/.MainActivity; sleep 6; shot 3-zurueck; adb shell input tap $K; sleep 2
adb shell input tap $Z; sleep 2; tap "Beispielger"; sleep 7; shot 4-beispiele; adb shell input tap 400 1780; sleep 2; shot 5-detail; adb shell input keyevent BACK; sleep 1; adb shell input tap $Z; sleep 2; shot 6-einstellungen
adb shell pidof $P || { echo abgestuerzt; exit 4; }
adb logcat -d | grep -A12 'FATAL EXCEPTION' | grep -q blauzahn && exit 5; exit 0
