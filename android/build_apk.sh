#!/bin/bash
# PhantomNet — Android APK build (plain Java WebView browser, no AndroidX / no Gradle)
set -e
cd "$(dirname "$0")"
VER="${VER:-1.0.0}"
PLAT=/usr/lib/android-sdk/platforms/android-23/android.jar
KS="${KS:-../keys/phantomnet.keystore}"
KSPASS="${KSPASS:-h4y-phantomnet}"
ALIAS="${ALIAS:-phantomnet}"
OUT="../out/PhantomNet-${VER}.apk"

AAPT=$(command -v aapt)
ZIPALIGN=$(command -v zipalign)
APKSIGNER=$(command -v apksigner)
DX=$(command -v dx || command -v dalvik-exchange)

echo ">> tools: aapt=$AAPT dx=$DX"
[ -f "$PLAT" ] || { echo "android.jar missing"; exit 1; }

# refresh web asset (start / new-tab page)
mkdir -p assets
cp -f ../web/index.html assets/index.html

rm -rf build; mkdir -p build/gen build/obj build/dex ../out

echo ">> R.java"
"$AAPT" package -f -m -J build/gen -M AndroidManifest.xml -S res -I "$PLAT"

echo ">> javac"
javac -source 8 -target 8 -nowarn -bootclasspath "$PLAT" -classpath "$PLAT" \
  -d build/obj $(find src build/gen -name '*.java') 2>&1 | grep -v 'warning:' || true

echo ">> dex"
"$DX" --dex --output=build/dex/classes.dex build/obj

echo ">> package resources + assets"
"$AAPT" package -f -M AndroidManifest.xml -S res -A assets -I "$PLAT" -F build/app.unsigned.apk

echo ">> add classes.dex"
( cd build/dex && "$AAPT" add ../app.unsigned.apk classes.dex >/dev/null )

echo ">> zipalign"
"$ZIPALIGN" -f 4 build/app.unsigned.apk build/app.aligned.apk

echo ">> sign"
"$APKSIGNER" sign --ks "$KS" --ks-key-alias "$ALIAS" \
  --ks-pass pass:"$KSPASS" --key-pass pass:"$KSPASS" \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$OUT" build/app.aligned.apk

echo ">> verify"
"$APKSIGNER" verify --print-certs "$OUT" | head -4
ls -la "$OUT"
echo "OK -> $OUT"
