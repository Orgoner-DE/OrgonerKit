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
# Beta: Fehler melden
adb shell am start -n $P/.MainActivity --ei tab 2; sleep 2
for k in 1 2 3 4 5 6 7 8; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml $OUT/ui.xml >/dev/null 2>&1; grep -q "Fehler melden" $OUT/ui.xml && break; adb shell input swipe 160 500 160 250 300; sleep 1; done
shot 04g_beta; tap "Fehler melden / Feedback"; sleep 4; shot 04h_feedback; adb shell input keyevent BACK; sleep 1
adb shell am start -n $P/.MainActivity --ei tab 2; sleep 2; adb shell input swipe 160 150 160 600 300; sleep 1; tap "Profi"; sleep 2; shot 05_profi
adb shell input swipe 160 560 160 100 300; sleep 1; adb shell input swipe 160 560 160 100 300; sleep 1
tap "Verlauf & Bericht"; sleep 2; shot 06_verlauf
tap "Verlauf & Bericht"; sleep 1; tap "Tune-up, Eingriffe & Systemrechte"; sleep 3; shot 07_tools
adb shell cmd uimode night yes; sleep 2; adb shell am force-stop $P; adb shell am start -n $P/.MainActivity; sleep 6; shot 08_dunkel
adb shell cmd uimode night no

# ---- Praxistest unter echten Bedingungen ----
echo "== Praxistest" >> $OUT/steps.txt
adb shell am start -n $P/.MainActivity --ei tab 1; sleep 1
for i in 1 2 3 4 5 6 7; do adb shell am start -n $P/.MainActivity --ei tab 0; adb shell am start -n $P/.MainActivity --ei tab 1; done; sleep 2; shot 20_monitor_schnell
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 3; shot 21_quer
adb shell settings put system user_rotation 0; sleep 2
adb shell input keyevent HOME; sleep 3; adb shell am start -n $P/.MainActivity; sleep 3; shot 22_zurueck
adb shell input keyevent HOME; sleep 2; adb shell am kill $P; sleep 2; adb shell am start -n $P/.MainActivity; sleep 5; shot 23_nach_beenden
if [ "$API" -ge 33 ]; then adb shell cmd bluetooth_manager disable; sleep 4; adb shell am start -n $P/.MainActivity --ei tab 0; sleep 3; shot 24_bt_aus; adb shell cmd bluetooth_manager enable; sleep 4; shot 25_bt_wieder_an; fi
if [ "$API" -ge 31 ]; then adb shell pm revoke $P android.permission.BLUETOOTH_CONNECT >> $OUT/steps.txt 2>&1; adb shell dumpsys package $P | grep -m1 "BLUETOOTH_CONNECT" >> $OUT/steps.txt; sleep 2; adb shell am start -n $P/.MainActivity --ei tab 0; sleep 4; shot 26_ohne_berechtigung; adb shell pm grant $P android.permission.BLUETOOTH_CONNECT; fi
adb shell dumpsys activity services $P | grep -q WatchService && echo "Waechter nach Praxistest: laeuft" >> $OUT/steps.txt || echo "Waechter nach Praxistest: AUS" >> $OUT/steps.txt
adb shell dumpsys meminfo $P | grep -E "TOTAL PSS|TOTAL:" | head -2 >> $OUT/steps.txt
adb shell dumpsys batterystats --charged $P 2>/dev/null | grep -iE "wake|bluetooth|scan" | head -30 > $OUT/akku.txt
adb logcat -d > $OUT/logcat.txt
grep -n "FATAL EXCEPTION" -A25 $OUT/logcat.txt | grep -B3 -A25 "$P" > $OUT/crash.txt
cat $OUT/steps.txt
if [ -s $OUT/crash.txt ]; then echo "::error::ABSTURZ auf API $API"; cat $OUT/crash.txt; echo 1 > $OUT/FAILED; fi
exit 0
