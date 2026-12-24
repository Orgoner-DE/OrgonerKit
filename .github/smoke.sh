#!/bin/bash
# Test im Emulator: Messtest + Bedienung mit Screenshots
API=$1; P=de.h4y.stufenlos; OUT=shots; mkdir -p $OUT
adb wait-for-device
adb logcat -c
(pactl info; pactl list short sink-inputs; ps aux | grep -i [q]emu) > $OUT/audio.txt 2>&1
date +%s.%N > /tmp/rec0; parecord -d stufen.monitor --rate=16000 --channels=1 --format=s16le --raw /tmp/rec.raw & REC=$!
gradle connectedDebugAndroidTest assembleDebug --no-daemon > $OUT/test.txt 2>&1; T=$?
tail -40 $OUT/test.txt
cp -r app/build/outputs/androidTest-results/connected $OUT/results 2>/dev/null
kill $REC
pactl list short sink-inputs >> $OUT/audio.txt
adb logcat -d -v epoch | grep STUFENLOS > $OUT/log.txt
echo "Uhr Emulator $(adb shell date +%s) Host $(date +%s)" > $OUT/messung.txt
python3 .github/pegel.py /tmp/rec.raw $(cat /tmp/rec0) $OUT/log.txt >> $OUT/messung.txt || echo "PEGEL FALSCH" > $OUT/FAILED
cat $OUT/messung.txt
[ $T = 0 ] || echo "TEST FEHLGESCHLAGEN" > $OUT/FAILED
adb logcat -c
adb shell settings put global hide_error_dialogs 1
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
shot() { adb exec-out screencap -p > $OUT/$1.png; }
vol() { echo "$1: $(adb shell cmd media_session volume --stream 3 --get 2>&1 | grep -o 'volume is.*')" >> $OUT/steps.txt; }
tap() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml $OUT/ui.xml > /dev/null 2>&1
  XY=$(python3 .github/tap.py $OUT/ui.xml "$1")
  if [ -n "$XY" ]; then adb shell input tap $XY; echo "tap $1" >> $OUT/steps.txt; else echo "NICHT GEFUNDEN: $1" >> $OUT/steps.txt; echo 1 > $OUT/FAILED; fi
}
SZ=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); W=${SZ%x*}; H=${SZ#*x}; X=$((W/2))
adb shell am start -W -n $P/.MainActivity; sleep 5; shot 01_start; vol start
adb shell input swipe $X $((H*45/100)) $X $((H*60/100)) 1500; sleep 2; shot 02_leise; vol leise
adb shell input swipe $X $((H*65/100)) $X $((H*40/100)) 1500; sleep 2; shot 03_lauter; vol lauter
tap "+ 0,1"; sleep 1; adb shell input keyevent VOLUME_UP; sleep 1; shot 04_fein
tap "STUMM"; sleep 1; shot 05_stumm; vol stumm; tap "TON AN"; sleep 1; vol tonan
tap "TESTTON"; sleep 1; tap "TON STOPPEN"
tap "UPDATE"; sleep 3; shot 06_update
adb shell input keyevent HOME; sleep 1
adb shell dumpsys activity services $P | grep -E "isForeground|ServiceRecord" >> $OUT/steps.txt
adb shell cmd statusbar expand-notifications; sleep 2; shot 07_notification; adb shell cmd statusbar collapse; sleep 1
adb shell am start -n $P/.MainActivity; sleep 2; tap "BEENDEN"; sleep 2; vol beendet
echo "Dienste nach Beenden: $(adb shell dumpsys activity services $P | grep -c ServiceRecord)" >> $OUT/steps.txt
adb logcat -d > /tmp/lc.txt
grep -A25 "FATAL EXCEPTION" /tmp/lc.txt | grep -B3 -A25 "$P" > $OUT/crash.txt
[ -s $OUT/crash.txt ] && echo 1 > $OUT/FAILED
cat $OUT/steps.txt $OUT/crash.txt
exit 0
