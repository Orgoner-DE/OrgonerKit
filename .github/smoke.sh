#!/bin/bash
# Rauchtest im Emulator – ohne Shizuku, wie bei jedem normalen Nutzer.
API=$1; APK=$2; P=de.h4y.hoerwaechter; OUT=shots
mkdir -p $OUT
adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb install -r -g "$APK" > $OUT/install.txt 2>&1; cat $OUT/install.txt
# wie bei einem normalen Nutzer: Systemrechte gibt es erst nach der Shizuku-Einrichtung
adb shell pm revoke $P android.permission.WRITE_SECURE_SETTINGS 2>/dev/null
adb shell settings put global adb_wifi_enabled 0 2>/dev/null
adb logcat -c
shot() { adb exec-out screencap -p > $OUT/$1.png; }
tap() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml $OUT/ui.xml > /dev/null 2>&1
  XY=$(python3 .github/tap.py $OUT/ui.xml "$1")
  if [ -n "$XY" ]; then adb shell input tap $XY; echo "tap '$1' -> $XY" >> $OUT/steps.txt; else echo "NICHT GEFUNDEN: '$1'" >> $OUT/steps.txt; fi
}
adb shell am start -n $P/.MainActivity; sleep 8; shot 01_start
tap "Los"; sleep 2; shot 02_plattform
tap "KINDconnect"; sleep 5; shot 03_tuneup
tap "OK"; sleep 3; shot 04_status
tap "BERWACHUNG STARTEN"; sleep 4
tap "Später"; sleep 2
adb shell dumpsys activity services $P > $OUT/services.txt
grep -q "WatchService" $OUT/services.txt && echo "Waechter laeuft" >> $OUT/steps.txt || echo "WAECHTER LAEUFT NICHT" >> $OUT/steps.txt
tap "BLUETOOTH JETZT NEU STARTEN"; sleep 12; shot 05_bt_neustart
adb shell settings get global bluetooth_on >> $OUT/steps.txt
adb shell input swipe 500 1600 500 500 400; sleep 2; shot 06_status_unten
adb shell input swipe 500 1600 500 500 400; sleep 2; shot 07_system_karte
adb shell am start -n $P/.MainActivity --ei tab 0; sleep 3; shot 00_uebersicht
adb shell cmd uimode night yes; sleep 2; adb shell am force-stop $P; adb shell am start -n $P/.MainActivity --ei tab 0; sleep 5; shot 00b_dunkel; adb shell cmd uimode night no; sleep 2; adb shell am force-stop $P; adb shell am start -n $P/.MainActivity --ei tab 0; sleep 5
adb shell am start -n $P/.MainActivity --ei tab 1; sleep 3; shot 08_protokoll
adb shell am start -n $P/.MainActivity --ei tab 2; sleep 3; shot 09_fix
adb shell input swipe 160 560 160 100 300; sleep 1; adb shell input swipe 160 560 160 100 300; sleep 1; adb shell input swipe 160 560 160 100 300; sleep 1; tap "Erweitert"; sleep 3; shot 10_info
tap "JETZT NACH UPDATES SUCHEN"; sleep 6; shot 11_update
adb shell cmd notification post -h 2>/dev/null >/dev/null
adb shell dumpsys notification --noredact | grep -A3 "pkg=$P" | head -40 > $OUT/notifications.txt
adb logcat -d > $OUT/logcat.txt
grep -n "FATAL EXCEPTION" -A25 $OUT/logcat.txt | grep -B3 -A25 "$P" > $OUT/crash.txt
grep -E "AndroidRuntime|$P|HoerWaechter" $OUT/logcat.txt | tail -200 > $OUT/app_log.txt
cat $OUT/steps.txt
if [ -s $OUT/crash.txt ]; then echo "::error::ABSTURZ auf API $API"; cat $OUT/crash.txt; echo 1 > $OUT/FAILED; fi
exit 0
