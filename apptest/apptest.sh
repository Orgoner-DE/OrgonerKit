#!/usr/bin/env bash
# Laeuft im Emulator-Runner. Zwei Versuche, weil Android frische Emulatoren beim Aktualisieren der WebView schon mal stoert.
set -uo pipefail
mkdir -p apptest-bild
ausgabe=$(adb install -r -g "$APK" 2>&1) || { echo "::error::Installation abgelehnt: $(tail -1 <<< "$ausgabe")"; exit 1; }
for versuch in 1 2; do
  adb logcat -c; adb shell am force-stop "$PAKET"
  adb shell monkey -p "$PAKET" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
  sleep 20
  adb exec-out screencap -p > "apptest-bild/start-$versuch.png"
  adb logcat -d > "apptest-bild/log-$versuch.txt"
  absturz=$(grep -A6 'FATAL EXCEPTION' "apptest-bild/log-$versuch.txt" | grep -F -A6 "Process: $PAKET" | head -5)
  if [ -n "$(adb shell pidof "$PAKET")" ] && [ -z "$absturz" ]; then echo "$PAKET startet auf Android 15 und laeuft."; exit 0; fi
  echo "Versuch $versuch: App laeuft nicht. $absturz"; sleep 30
done
echo "::error::$PAKET startet nicht oder stuerzt ab. ${absturz//$'\n'/%0A}"
exit 1
