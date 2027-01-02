#!/bin/bash
# Rauchtest im Emulator – wie ein neuer Nutzer, ohne Shizuku.
API=$1; APK=$2; P=de.h4y.hoerwaechter; OUT=shots
mkdir -p $OUT
adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb install -r -g "$APK" > $OUT/install.txt 2>&1; cat $OUT/install.txt
adb logcat -c
shot() { adb exec-out screencap -p > $OUT/$1.png; }
tap() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml $OUT/ui.xml > /dev/null 2>&1
  XY=$(python3 .github/tap.py $OUT/ui.xml "$1")
  if [ -n "$XY" ]; then adb shell input tap $XY; echo "tap '$1' -> $XY" >> $OUT/steps.txt; else echo "NICHT GEFUNDEN: '$1'" >> $OUT/steps.txt; fi
}
adb shell am start -n $P/.MainActivity; sleep 1.3; shot 00_intro; sleep 5
tap "Allow"; tap "Zulassen"; sleep 3; shot 01_start
adb shell dumpsys activity services $P > $OUT/services.txt
grep -q "WatchService" $OUT/services.txt && echo "Waechter laeuft" >> $OUT/steps.txt || echo "WAECHTER LAEUFT NICHT" >> $OUT/steps.txt
tap "Autoverbindung"; sleep 2; shot 02_auto_aus
tap "Autoverbindung"; sleep 2; shot 03_auto_an
adb shell am start -n $P/.MainActivity --ei tab 1; sleep 4; shot 03b_monitor
adb shell am start -n $P/.MainActivity --ei tab 2; sleep 3; shot 04_einfach
adb shell input swipe 160 560 160 100 300; sleep 1; shot 04b_einfach_unten
tap "Große Schrift"; sleep 2; shot 04c_gross; tap "Große Schrift"; sleep 1
for k in 1 2 3; do adb shell input swipe 160 560 160 100 300; sleep 1; done; shot 04d_arbeit
for k in 1 2 3; do adb shell input swipe 160 560 160 100 300; sleep 1; done; shot 04e_ueber
tap "Lizenzen"; sleep 2; shot 04f_lizenzen; adb shell input keyevent BACK; sleep 1
adb shell am start -n $P/.MainActivity --ei tab 2; sleep 2; adb shell input swipe 160 150 160 600 300; sleep 1; tap "Profi"; sleep 2; shot 05_profi
adb shell input swipe 160 560 160 100 300; sleep 1; adb shell input swipe 160 560 160 100 300; sleep 1
tap "Verlauf & Bericht"; sleep 2; shot 06_verlauf
tap "Verlauf & Bericht"; sleep 1; tap "Tune-up, Eingriffe & Systemrechte"; sleep 3; shot 07_tools
adb shell cmd uimode night yes; sleep 2; adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 6; shot 08_dunkel
adb shell cmd uimode night no
adb shell dumpsys batterystats --charged $P 2>/dev/null | grep -iE "wake|bluetooth|scan" | head -30 > $OUT/akku.txt
adb logcat -d > $OUT/logcat.txt
grep -n "FATAL EXCEPTION" -A25 $OUT/logcat.txt | grep -B3 -A25 "$P" > $OUT/crash.txt
cat $OUT/steps.txt
if [ -s $OUT/crash.txt ]; then echo "::error::ABSTURZ auf API $API"; cat $OUT/crash.txt; echo 1 > $OUT/FAILED; fi
exit 0
