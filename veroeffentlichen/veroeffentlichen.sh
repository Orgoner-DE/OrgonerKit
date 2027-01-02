#!/usr/bin/env bash
set -euo pipefail
shopt -s nullglob
TAG=${TAG:-$APP-$VERSION}; FEST=$APP-latest
bt=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -1)
fehler() { echo "::error::$*"; exit 1; }
angabe() { "$bt/aapt2" dump badging "$2" | sed -n "1s/.* $1='\([^']*\)'.*/\1/p"; }
pruefe() { "$bt/apksigner" verify --print-certs "$1"; }
zertifikat() { awk '/certificate SHA-256 digest/ && !n++ {print $NF}' <<< "$1"; }

cd "$ORDNER"
dateien=(*); [ ${#dateien[@]} -gt 0 ] || fehler "$ORDNER ist leer."
apks=(*.apk); apk=${apks[0]:-}

# 1. APK kontrollieren: Version, eigener Schluessel, und passt sie als Update ueber die letzte?
code=0
if [ -n "$apk" ]; then
  name=$(angabe versionName "$apk"); code=$(angabe versionCode "$apk")
  signatur=$(pruefe "$apk") || fehler "Die APK ist nicht gueltig signiert."
  neu=$(zertifikat "$signatur")
  [ "$name" = "$VERSION" ] || fehler "In der APK steht Version $name statt $VERSION."
  [ -n "$neu" ] || fehler "Kein Zertifikat in der APK gefunden."
  [[ $signatur != *'CN=Android Debug'* ]] || fehler "Die APK traegt den Debug-Schluessel."
  alt=$(mktemp -d)
  if gh release download "$FEST" --pattern '*.apk' --dir "$alt" 2> /dev/null; then
    vor=("$alt"/*.apk)
    [ "$(zertifikat "$(pruefe "${vor[0]}")")" = "$neu" ] || fehler "Anderer Signaturschluessel als bei der letzten Version. Android wuerde das Update ablehnen."
    [ "$code" -ge "$(angabe versionCode "${vor[0]}")" ] || fehler "versionCode $code ist kleiner als bei der letzten Version."
  fi
  echo "APK in Ordnung: $VERSION ($code), Schluessel $neu"
fi

# 2. Release dieser Version. --target sorgt dafuer, dass es in der Liste oben steht (die Apps lesen nur die erste Seite).
notiz=$(head -1 <<< "${COMMIT:-Version $VERSION}")
printf '%s\n' "${TEXT:-$notiz}" > "$RUNNER_TEMP/text.md"
if gh release view "$TAG" > /dev/null 2>&1; then
  gh release upload "$TAG" "${dateien[@]}" --clobber
else
  gh release create "$TAG" "${dateien[@]}" --target "$GITHUB_SHA" --title "$TITEL $VERSION" --notes-file "$RUNNER_TEMP/text.md" --latest=false
fi

# 3. Fester Link: gleiche Dateien ohne Versionsnummer im Namen, dazu version.json
basis="$GITHUB_SERVER_URL/$GITHUB_REPOSITORY/releases/download"; fest=$(mktemp -d)
for f in "${dateien[@]}"; do
  case $f in *.sha256) ;; *) ziel=${f//-$VERSION/}; cp "$f" "$fest/${ziel//$VERSION/}";; esac
done
for f in "${dateien[@]}"; do
  case $f in
    *.apk) art=android;; *.exe) art=windows;; *.ipa) art=ios;; *.html) art=web;; *) continue;;
  esac
  jq -n --arg art "$art" --arg url "$basis/$TAG/$f" --arg sha256 "$(sha256sum "$f" | cut -d' ' -f1)" --argjson size "$(stat -c %s "$f")" \
    '{key: $art, value: {$url, $sha256, $size}}'
done | jq -s --arg app "$TITEL" --arg version "$VERSION" --argjson versionCode "$code" --arg date "$(date -u +%F)" --arg notes "$notiz" \
  '{$app, $version, $versionCode, $date, $notes} + (reverse | from_entries)' > "$fest/version.json"
kopf="$TITEL $VERSION (neueste Version)"
if gh release view "$FEST" > /dev/null 2>&1; then
  gh release upload "$FEST" "$fest"/* --clobber
  gh release edit "$FEST" --title "$kopf" --notes-file "$RUNNER_TEMP/text.md"
else
  gh release create "$FEST" "$fest"/* --target "$GITHUB_SHA" --title "$kopf" --notes-file "$RUNNER_TEMP/text.md" --latest=false
fi

# 4. Link zeigen und melden
link="$GITHUB_SERVER_URL/$GITHUB_REPOSITORY/releases/tag/$TAG"
echo "link=$link" >> "$GITHUB_OUTPUT"
{
  echo "## $TITEL $VERSION ist fertig"; echo
  for f in "${dateien[@]}"; do case $f in *.sha256) ;; *) echo "- [$f]($basis/$TAG/$f)";; esac; done
  echo; echo "**Feste Links (immer die neueste Version):**"; echo
  for f in "$fest"/*; do echo "- $basis/$FEST/$(basename "$f")"; done
} >> "$GITHUB_STEP_SUMMARY"
echo "::notice::$TITEL $VERSION: $link"
if [ -n "$THEMA" ]; then
  jq -n --arg topic "$THEMA" --arg title "$TITEL $VERSION ist fertig" --arg message "Antippen zum Herunterladen." --arg click "$link" \
    '{$topic, $title, $message, $click, tags: ["white_check_mark"]}' |
    curl -fsS --retry 3 -H 'Content-Type: application/json' --data-binary @- https://ntfy.sh/ > /dev/null || echo "::warning::Nachricht ueber ntfy ging nicht raus."
fi
