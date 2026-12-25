#!/bin/bash
# Test im Emulator: Messtest + Bedienung mit Screenshots
API=$1; P=de.h4y.stufenlos; OUT=shots; mkdir -p $OUT
adb wait-for-device
adb logcat -c
gradle connectedDebugAndroidTest assembleDebug --no-daemon > $OUT/test.txt 2>&1; T=$?
tail -40 $OUT/test.txt
cp -r app/build/outputs/androidTest-results/connected $OUT/results 2>/dev/null
adb logcat -d -v epoch | grep STUFENLOS > $OUT/messung.txt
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
tap "UPDATE"; sleep 3; tap "AUTOSTART"; sleep 1; shot 06_autostart; tap "Weiter"; sleep 2; shot 06b_akku; adb shell input keyevent BACK; sleep 1; adb shell dumpsys deviceidle whitelist +$P; adb shell am start -n $P/.MainActivity; sleep 2; shot 06c_an; tap "AUTOSTART: AN"; sleep 1; tap "OK"
adb shell input keyevent HOME; sleep 1
adb shell dumpsys activity services $P | grep -E "isForeground|ServiceRecord" >> $OUT/steps.txt
PID=$(adb shell pidof $P); cpu() { adb shell cat /proc/$PID/stat | awk '{print $14+$15}'; }
sleep 10; C1=$(cpu); sleep 60; C2=$(cpu); echo "Hintergrund 60 s: $(( (C2-C1)*10 )) ms Rechenzeit; Wakelocks: $(adb shell dumpsys power | grep -c "$P.*WAKE_LOCK")" >> $OUT/steps.txt
adb shell cmd statusbar expand-notifications; sleep 2; shot 07_notification; adb shell cmd statusbar collapse; sleep 1
adb shell am start -n $P/.MainActivity; sleep 2; tap "BEENDEN"; sleep 2; vol beendet
echo "Dienste nach Beenden: $(adb shell dumpsys activity services $P | grep -c ServiceRecord)" >> $OUT/steps.txt
adb logcat -d > /tmp/lc.txt
# Autostart: Regler auf Zwischenwert, Handy neu starten, nichts antippen
adb shell am start -n $P/.MainActivity; sleep 3
adb shell input swipe $X $((H*56/100)) $X $((H*20/100)) 800; sleep 1; adb shell input swipe $X $((H*32/100)) $X $((H*49/100)) 1200; sleep 3; shot 08_vor_neustart
# Systemweite Übernahme: echte Tastensignale (nicht "input keyevent", das umgeht den Filter)
pos() { adb shell "cat /data/data/$P/shared_prefs/stufenlos.xml" | grep -o 'name="pos" value="[^"]*' | grep -o '[0-9.E-]*$'; }
key() { adb shell "sendevent $DEV 1 $1 1; sendevent $DEV 0 0 0; sleep $2; sendevent $DEV 1 $1 0; sendevent $DEV 0 0 0"; }
root() { adb root >/dev/null; sleep 3; adb wait-for-device; DEV=$(adb shell getevent -pl | awk '/^add device/{d=$4} /KEY_VOLUMEDOWN/{print d; exit}' | tr -d '\r'); echo "Tastengerät $DEV" >> $OUT/steps.txt; }
root
tap "SYSTEM"; sleep 1; shot 10_system_dialog; adb shell input keyevent BACK
adb shell settings put secure enabled_accessibility_services $P/$P.KeyService; adb shell settings put secure accessibility_enabled 1; sleep 3
adb shell am start -a android.settings.SETTINGS; sleep 3
A=$(pos); key 114 0.05; sleep 1; shot 11_ueber_app; B=$(pos); key 114 0.05; key 114 0.05; sleep 1.5; C=$(pos)
adb shell dumpsys window windows | grep -oE "Window\{[^}]*(Stufenlos-Regler|VolumeDialog)[^}]*" >> $OUT/steps.txt
key 115 1.5; sleep 0.8; shot 12_gehalten; sleep 1; D=$(pos); sleep 3; shot 13_weg
echo "Taste in fremder App: $A -> 1x leiser $B -> 2x leiser $C -> lauter gehalten $D" >> $OUT/steps.txt
python3 -c "
a,b,c,d=map(float,'$A $B $C $D'.split())
assert abs(a-b-.01)<.0015 and abs(b-c-.02)<.0015 and d>c+.1" || echo "UEBERNAHME FALSCH" > $OUT/FAILED
adb shell dumpsys window windows | grep -c "Stufenlos-Regler" >> $OUT/steps.txt
# Beenden gibt die Tasten zurück
adb shell am start -n $P/.MainActivity; sleep 2; tap "BEENDEN"; sleep 2; adb shell am start -a android.settings.SETTINGS; sleep 2
A=$(pos); key 114 0.05; sleep 1; shot 14_nach_beenden; echo "nach Beenden: $A -> $(pos)" >> $OUT/steps.txt; [ "$A" = "$(pos)" ] || echo "TASTEN NICHT FREI" > $OUT/FAILED
adb shell am start -n $P/.MainActivity; sleep 4; adb shell input keyevent HOME; sleep 1
VOR=$(pos)
adb reboot; sleep 5; adb wait-for-device
for i in $(seq 1 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 2; done
for i in $(seq 1 30); do adb shell dumpsys activity services $P | grep -q isForeground=true && break; sleep 2; done
sleep 8
echo "Nach Neustart: $(adb shell dumpsys activity services $P | grep -o 'isForeground=[a-z]*')" >> $OUT/steps.txt
adb shell dumpsys activity services $P | grep -q isForeground=true || echo "KEIN AUTOSTART" > $OUT/FAILED
adb shell dumpsys media.audio_flinger | grep -A8 -m1 "Effect ID" > $OUT/effekt_nach_neustart.txt
root
A=$(pos); key 114 0.05; sleep 1.5; echo "Neustart: vorher $VOR, danach $A, Taste $(pos)" >> $OUT/steps.txt; shot 15_neustart_taste
adb shell am start -n $P/.MainActivity; sleep 5; shot 09_nach_neustart
adb logcat -d | grep -A25 "FATAL EXCEPTION" | grep -B3 -A25 "$P" >> $OUT/crash.txt; [ -s $OUT/crash.txt ] && echo 1 > $OUT/FAILED
grep -A25 "FATAL EXCEPTION" /tmp/lc.txt | grep -B3 -A25 "$P" > $OUT/crash.txt
[ -s $OUT/crash.txt ] && echo 1 > $OUT/FAILED
cat $OUT/steps.txt $OUT/crash.txt
exit 0
