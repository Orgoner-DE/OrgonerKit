#!/usr/bin/env bash
# Setzt fuer die folgenden Schritte KS (Datei), KSPASS und KSALIAS.
set -euo pipefail
ks="$RUNNER_TEMP/signatur.p12"; rm -f "$ks"
if [ -n "$B64" ] && [ -n "$PASSWORT" ]; then
  tr -d '[:space:]' <<< "$B64" | base64 -d > "$ks" || { echo "::error::$NAMEN: kein gueltiger Base64-Text."; exit 1; }
  liste=$(LC_ALL=C keytool -list -keystore "$ks" -storepass:env PASSWORT 2>&1) || { echo "::error::$NAMEN: Datei oder Passwort passt nicht."; exit 1; }
  da=true
else
  echo "::warning title=Nur Test-Build::Secrets $NAMEN fehlen. Alles wird gebaut und getestet, aber nicht veroeffentlicht."
  echo "**Nicht veröffentlicht:** Die Secrets $NAMEN fehlen. Die Dateien unten tragen nur einen Test-Schlüssel." >> "$GITHUB_STEP_SUMMARY"
  export PASSWORT=nurfuertests
  keytool -genkeypair -storetype PKCS12 -keystore "$ks" -storepass:env PASSWORT -alias test -keyalg RSA -keysize 2048 -validity 30 -dname CN=Test 2> /dev/null
  liste=$(LC_ALL=C keytool -list -keystore "$ks" -storepass:env PASSWORT)
  da=false
fi
name=$(awk -F, '/PrivateKeyEntry/ && !n++ {print $1}' <<< "$liste")
[ -n "$name" ] || { echo "::error::$NAMEN: in der Datei steckt kein Schluessel."; exit 1; }
{ echo "KS=$ks"; echo "KSPASS=$PASSWORT"; echo "KSALIAS=$name"; } >> "$GITHUB_ENV"
echo "da=$da" >> "$GITHUB_OUTPUT"
echo "Schluessel \"$name\", echt: $da"
