#!/usr/bin/env bash
# 2H4Y Explorer – Build ohne Gradle: Icons -> aapt2 -> javac -> d8 -> zipalign -> apksigner
# Benötigt: ANDROID_HOME (build-tools + platform), JDK 17, Schlüssel release.p12 + Umgebungsvariable KSPASS
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
PLAT="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)"
JAR="$PLAT/android.jar"
VER="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml)"
APK="out/2H4Y-Explorer-v$VER.apk"
echo "build-tools: $BT | platform: $PLAT | Version: $VER"
rm -rf out && mkdir -p out/res out/classes out/dex out/gen out/tools
javac -d out/tools tools/Icon.java && java -Djava.awt.headless=true -cp out/tools Icon
"$BT/aapt2" compile --dir res -o out/res/res.zip
"$BT/aapt2" link -o out/base.apk -I "$JAR" --manifest AndroidManifest.xml \
  -A assets --java out/gen out/res/res.zip --min-sdk-version 24 --target-sdk-version 34
javac -source 1.8 -target 1.8 -encoding UTF-8 -Xlint:-options -bootclasspath "$JAR" -classpath "$JAR" \
  -d out/classes $(find src out/gen -name '*.java')
"$BT/d8" --release --min-api 24 --lib "$JAR" --output out/dex $(find out/classes -name '*.class')
cp out/base.apk out/unsigned.apk
(cd out/dex && zip -q -X ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 out/unsigned.apk out/aligned.apk
"$BT/apksigner" sign --ks release.p12 --ks-type PKCS12 --ks-pass env:KSPASS --key-pass env:KSPASS \
  --ks-key-alias explorer --out "$APK" out/aligned.apk
"$BT/apksigner" verify -v "$APK" | head -4
ls -l "$APK"
