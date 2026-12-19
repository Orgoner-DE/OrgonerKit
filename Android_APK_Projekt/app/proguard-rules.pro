# JavaScript-Brücke (window.AndroidMidi) muss erhalten bleiben
-keepclassmembers class com.brett1312.prox.MainActivity$MidiBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
