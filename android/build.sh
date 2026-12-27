set -e
AJ=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf gen build/classes build/*.apk build/*.ap_ build/classes.dex
mkdir -p gen build/classes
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
apksigner sign --ks 2h4y-rctandem.keystore --ks-key-alias rctandem   --ks-pass pass:2h4ytandem --key-pass pass:2h4ytandem   --out /home/claude/tandem/out/2H4Y-RC-TANDEM-8.2.0.apk build/aligned.apk
echo "[7/7] verify"
apksigner verify --print-certs /home/claude/tandem/out/2H4Y-RC-TANDEM-8.2.0.apk | grep -i "signer\|SHA-256" | head -4
