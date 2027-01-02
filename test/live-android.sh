#!/bin/bash
# Echtes Update unter Android: 1.0.0 aus dem Netz installieren, in der App aktualisieren, Android-Abfrage bestaetigen
set -x; P=de.h4y.blauzahn; mkdir -p out; O=out
ver() { adb shell dumpsys package $P | grep -m1 versionName | tr -d ' \r'; }
find_() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull -q /sdcard/u.xml $O/u.xml; python3 -I - "$1" $O/u.xml <<'P'
import re,sys
for m in re.finditer(r'<node [^>]*>',open(sys.argv[2],encoding='utf-8').read()):
    n=m.group(0)
    if re.search(r'(text|content-desc)="(?:'+sys.argv[1]+')',n):
        a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n).group(1)))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
P
}
tap() { for i in $(seq 1 ${2:-10}); do XY=$(find_ "$1"); [ -n "$XY" ] && { adb shell input tap $XY; return 0; }; sleep 2; done; echo "nicht gefunden: $1"; return 1; }
adb shell settings put global hide_error_dialogs 1; sleep 60; adb install -r alt.apk || exit 1; V1=$(ver)
for r in BLUETOOTH_SCAN BLUETOOTH_CONNECT ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do adb shell pm grant $P android.permission.$r; done; adb shell appops set $P REQUEST_INSTALL_PACKAGES allow
# Play-Dienste koennen die App im frischen Emulator beenden, dann neu starten. Zahnrad ueber festen Punkt
gear() { for i in 1 2 3 4; do adb shell am start -W -n $P/.MainActivity; sleep 12; find_ x; adb shell input tap 676 212; sleep 3; for k in 1 2 3 4 5; do [ -n "$(find_ 'Geräte ohne Namen')" ] && return 0; sleep 2; done; echo "Versuch $i: $(adb shell pidof $P) $(adb shell dumpsys window | grep -m1 mCurrentFocus) $(grep -o 'text="[^"]\{2,\}"' $O/u.xml | head -12 | tr '\n' ' ')"; adb shell am force-stop $P; sleep 15; done; return 1; }
gear || exit 2; tap "Geräte ohne Namen" || exit 2; sleep 1; [ -n "$(find_ 'Jetzt aktualisieren')" ] || tap "Nach Update suchen"; tap "Jetzt aktualisieren" 12 || exit 2
sleep 6; adb exec-out screencap -p > $O/2.png; tap "Update|Install|Aktualisieren" 15 || exit 2; for i in $(seq 1 30); do sleep 2; V2=$(ver); [ "$V2" != "$V1" ] && break; done; [ "$V2" != "$V1" ] || { echo "nicht aktualisiert"; exit 3; }
gear || exit 2; python3 -I - $O/u.xml <<'P' || exit 4
import re,sys
t=open(sys.argv[1],encoding='utf-8').read(); i=t.find('Ger\u00e4te ohne Namen'); c=re.findall(r'checkable="true" checked="(\w+)"',t); print('Schalter',c); sys.exit(0 if c[2]=='false' and c[0]=='true' else 1)
P
echo "ERGEBNIS Android-Update $V1 auf $V2, Einstellung erhalten"
