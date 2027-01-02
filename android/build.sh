#!/bin/bash
# Baut die APK ohne Gradle. Vorher: tools/build-web.mjs und android/native.sh (legt android/libs/<abi>/*.so ab).
# Signieren: KEY=<p12> KSPASS=<Passwort>, Alias "deskblick". Ohne KEY entsteht nur dist/DeskBlick-<V>-unsigned.apk. TESTBUILD=1 = zum Testen, debugfaehig.
set -euo pipefail; cd "$(dirname "$0")"; B=build; rm -rf "$B"; mkdir -p ../dist $B/gen $B/cls $B/assets $B/stub; V=$(node -p "JSON.parse(require('fs').readFileSync('../package.json')).version"); C=$(node -p "'$V'.split('.').reduce((a,b)=>a*100+ +b,0)")
J=/usr/lib/android-sdk/platforms/android-23/android.jar; cp -r ../www $B/assets/www; rm -f $B/assets/www/caster.html $B/assets/www/js/{caster,teilen,hdmi}.js $B/assets/www/vendor/qrcode.js
ls libs/*/libdbuvc.so >/dev/null || { echo "android/libs fehlt: erst native.sh"; exit 1; }
aapt package ${TESTBUILD:+--debug-mode} -f -m -J $B/gen -M AndroidManifest.xml -S res -I $J --version-name $V --version-code $C --replace-version --min-sdk-version 26 --target-sdk-version 34 -A $B/assets -0 woff2 -F $B/a.apk
javac -nowarn -source 8 -target 8 -d $B/stub $(find compat -name '*.java') 2>/dev/null
javac -nowarn -source 8 -target 8 -encoding UTF-8 -bootclasspath $J -classpath "$J:$B/stub" -d $B/cls $(find src $B/gen -name '*.java') 2>$B/javac.txt || { grep -v -E "^(Note|warning)|JAVA_" $B/javac.txt; exit 1; }
dalvik-exchange --dex --min-sdk-version=26 --output=$B/classes.dex $B/cls
mkdir -p $B/lib; cp -r libs/* $B/lib/; (cd $B && aapt add a.apk classes.dex $(find lib -name '*.so') >/dev/null); O=../dist/DeskBlick-$V${TESTBUILD:+-test}; zipalign -f -p 4 $B/a.apk $O-unsigned.apk
if [ -n "${KEY:-}" ]; then apksigner sign --ks "$KEY" --ks-type PKCS12 --ks-key-alias "${KSALIAS:-deskblick}" --ks-pass env:KSPASS --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --out $O.apk $O-unsigned.apk; rm -f $O.apk.idsig; apksigner verify --print-certs $O.apk | head -2; fi; ls -la ../dist
