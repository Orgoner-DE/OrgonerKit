set -e
# Lokaler, SIGNIERTER Release-Build (eigener privater Keystore 2h4y-rctandem.keystore).
# Aus dem android/-Ordner starten:  bash build.sh
cd "$(dirname "$0")"
AJ=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf gen build/classes build/*.apk build/*.ap_ build/classes.dex
mkdir -p gen build/classes out assets
echo "[0/7] game.html bauen (Offline-Einzeldatei als Asset)"
node ../build/inline.js assets/game.html
echo "[1/7] aapt package (R.java + resources + assets)"
aapt package -f -m -J gen -S res -M AndroidManifest.xml -A assets -I $AJ -F build/app.ap_
echo "[2/7] javac"
javac -source 8 -target 8 -bootclasspath $AJ -classpath $AJ -d build/classes   gen/de/orgoner/rctandem/R.java src/de/orgoner/rctandem/MainActivity.java 2>&1 | grep -v "warning:\|Note:\|bootstrap\|Picked up\|^1 warning\|deprecat" || true
echo "[3/7] dex"
dalvik-exchange --dex --output=build/classes.dex build/classes
echo "[4/7] add dex to apk"
cp build/app.ap_ build/unsigned.apk
( cd build && aapt add -k unsigned.apk classes.dex >/dev/null )
echo "[5/7] zipalign"
zipalign -f 4 build/unsigned.apk build/aligned.apk
echo "[6/7] sign"
# Eigener privater Keystore, falls vorhanden; sonst wird einer erzeugt (nicht ins Repo!)
if [ ! -f 2h4y-rctandem.keystore ]; then
  echo "    (kein 2h4y-rctandem.keystore -> erzeuge lokalen Signaturschluessel)"
  keytool -genkeypair -v -keystore 2h4y-rctandem.keystore -alias rctandem \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass 2h4ytandem -keypass 2h4ytandem \
    -dname "CN=2HARD4YOU RC TANDEM, O=2HARD4YOU Mittelthueringen 777, L=Mittelthueringen, C=DE" >/dev/null 2>&1
fi
apksigner sign --ks 2h4y-rctandem.keystore --ks-key-alias rctandem   --ks-pass pass:2h4ytandem --key-pass pass:2h4ytandem   --out out/2H4Y-RC-TANDEM-8.2.1.apk build/aligned.apk
echo "[7/7] verify"
apksigner verify --print-certs out/2H4Y-RC-TANDEM-8.2.1.apk | grep -i "signer\|SHA-256" | head -4
echo "FERTIG: android/out/2H4Y-RC-TANDEM-8.2.1.apk"
