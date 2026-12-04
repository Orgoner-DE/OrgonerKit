package de.h4y.midikorg

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var mm: MidiManager
    private val h = Handler(Looper.getMainLooper())
    private var infos: Array<MidiDeviceInfo> = emptyArray()
    private var fileCb: ValueCallback<Array<Uri>>? = null

    // Alle Geräte gleichzeitig offen (volca = Ausgang, Controller = Eingang/LED-Ausgang)
    private class Port(val dev: MidiDevice, val inPort: MidiInputPort?, val outPort: MidiOutputPort?, val rx: MidiReceiver?)
    private val ports = HashMap<Int, Port>()

    private fun js(code: String) {
        h.post { web.evaluateJavascript(code, null) }
    }

    private fun closeAll() {
        for (p in ports.values) {
            try { if (p.rx != null) p.outPort?.disconnect(p.rx) } catch (e: Exception) {}
            try { p.inPort?.close() } catch (e: Exception) {}
            try { p.outPort?.close() } catch (e: Exception) {}
            try { p.dev.close() } catch (e: Exception) {}
        }
        ports.clear()
    }

    inner class Bridge {
        @JavascriptInterface
        fun devices(): String {
            infos = mm.devices
            val a = JSONArray()
            for (i in infos) {
                val o = JSONObject()
                o.put("name", i.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "MIDI-Gerät")
                o.put("out", i.inputPortCount > 0)   // wir können senden
                o.put("inp", i.outputPortCount > 0)  // wir können empfangen
                a.put(o)
            }
            return a.toString()
        }

        @JavascriptInterface
        fun openAll() {
            closeAll()
            infos = mm.devices
            for (idx in infos.indices) {
                val info = infos[idx]
                mm.openDevice(info, { d: MidiDevice? ->
                    if (d != null) {
                        val ip = if (info.inputPortCount > 0) d.openInputPort(0) else null
                        var op: MidiOutputPort? = null
                        var rx: MidiReceiver? = null
                        if (info.outputPortCount > 0) {
                            op = d.openOutputPort(0)
                            rx = object : MidiReceiver() {
                                override fun onSend(data: ByteArray, offset: Int, count: Int, timestamp: Long) {
                                    val s = (offset until offset + count).joinToString(",") { (data[it].toInt() and 0xFF).toString() }
                                    js("window.onNativeMidi && onNativeMidi($idx,'$s')")
                                }
                            }
                            op?.connect(rx)
                        }
                        ports[idx] = Port(d, ip, op, rx)
                        js("window.onNativeStatus && onNativeStatus()")
                    }
                }, h)
            }
        }

        @JavascriptInterface
        fun send(idx: Int, csv: String) {
            try {
                val b = csv.split(",").map { it.trim().toInt().toByte() }.toByteArray()
                ports[idx]?.inPort?.send(b, 0, b.size)
            } catch (e: Exception) { }
        }

        @JavascriptInterface
        fun saveFile(name: String, b64: String): String {
            return try {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                if (Build.VERSION.SDK_INT >= 29) {
                    val v = ContentValues()
                    v.put(MediaStore.Downloads.DISPLAY_NAME, name)
                    v.put(MediaStore.Downloads.MIME_TYPE, if (name.endsWith(".zip")) "application/zip" else "audio/wav")
                    v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
                    if (uri == null) "FEHLER" else {
                        contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        "Download/" + name
                    }
                } else {
                    val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    val f = File(dir, name)
                    f.writeBytes(bytes)
                    f.absolutePath
                }
            } catch (e: Exception) { "FEHLER: " + e.message }
        }

        @JavascriptInterface
        fun version(): String = "4.1.0"

        @JavascriptInterface
        fun readAsset(path: String): String {
            return try {
                if (path.contains("..")) "" else
                Base64.encodeToString(assets.open(path).use { it.readBytes() }, Base64.NO_WRAP)
            } catch (e: Exception) { "" }
        }

        @JavascriptInterface
        fun openUrl(u: String) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mm = getSystemService(Context.MIDI_SERVICE) as MidiManager
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = WebViewClient()
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                w: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams
            ): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                val i = Intent(Intent.ACTION_GET_CONTENT)
                i.addCategory(Intent.CATEGORY_OPENABLE)
                i.type = "audio/*"
                startActivityForResult(Intent.createChooser(i, "Sample wählen"), 77)
                return true
            }
        }
        web.addJavascriptInterface(Bridge(), "AndroidMidi")
        mm.registerDeviceCallback(object : MidiManager.DeviceCallback() {
            override fun onDeviceAdded(info: MidiDeviceInfo) { js("window.onNativeChange && onNativeChange()") }
            override fun onDeviceRemoved(info: MidiDeviceInfo) { js("window.onNativeChange && onNativeChange()") }
        }, h)
        web.loadUrl("file:///android_asset/index.html")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == 77) {
            val u = data?.data
            val r: Array<Uri>? = if (resultCode == RESULT_OK && u != null) arrayOf(u) else null
            fileCb?.onReceiveValue(r)
            fileCb = null
        } else {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    override fun onDestroy() {
        closeAll()
        super.onDestroy()
    }
}
