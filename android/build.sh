#!/bin/bash
# Baut die signierte APK ohne Gradle. Schluessel: KEY=<p12> KSPASS=<Passwort>, Alias "schichtwerk".
set -euo pipefail; cd "$(dirname "$0")"; B=build; rm -rf "$B"; mkdir -p ../dist; mkdir -p $B/gen $B/cls $B/assets; V=$(python3 -c "import json;print(json.load(open('../package.json'))['version'])"); C=$(python3 -c "a,b,c='$V'.split('.');print(int(a)*10000+int(b)*100+int(c))")
J=/usr/lib/android-sdk/platforms/android-23/android.jar; cp -r ../www $B/assets/www
aapt package ${TESTBUILD:+--debug-mode} -f -m -J $B/gen -M AndroidManifest.xml -S res -I $J --version-name $V --version-code $C --replace-version --min-sdk-version 26 --target-sdk-version 34 -A $B/assets -0 wasm -0 woff2 -F $B/a.apk
SRC=$(find src $B/gen -name '*.java'); mkdir -p $B/stub; javac -nowarn -source 8 -target 8 -d $B/stub $(find compat -name "*.java") 2>/dev/null; X=":$B/stub"
javac -nowarn -source 8 -target 8 -encoding UTF-8 -bootclasspath $J -classpath "$J$X" -d $B/cls $SRC 2>&1 | grep -v -E "^(Note|warning|[0-9]+ warnings?)|JAVA_TOOL" || true
[ -f $B/cls/de/h4y/schichtwerk/MainActivity.class ]; dalvik-exchange --dex --min-sdk-version=26 --output=$B/classes.dex $B/cls; (cd $B && aapt add a.apk classes.dex >/dev/null); zipalign -f 4 $B/a.apk $B/b.apk
[ -n "${KEY:-}" ] && { apksigner sign --ks "$KEY" --ks-type PKCS12 --ks-key-alias "${KSALIAS:-schichtwerk}" --ks-pass env:KSPASS --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --out ../dist/SchichtWerk-$V${TESTBUILD:+-test}.apk $B/b.apk; apksigner verify --print-certs ../dist/SchichtWerk-$V${TESTBUILD:+-test}.apk | head -2; }
