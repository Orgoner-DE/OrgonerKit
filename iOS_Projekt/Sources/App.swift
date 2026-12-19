import UIKit
import WebKit
import CoreMIDI
import AVFoundation

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        configureLowLatencyAudio()
        let w = UIWindow(frame: UIScreen.main.bounds)
        w.rootViewController = WebController()
        w.makeKeyAndVisible()
        window = w
        application.isIdleTimerDisabled = true   // Bildschirm bleibt beim Auflegen an
        return true
    }

    /// Wiedergabe-Session mit kleinstem I/O-Puffer (5 ms) für niedrige Latenz, läuft auch im Hintergrund.
    private func configureLowLatencyAudio() {
        let s = AVAudioSession.sharedInstance()
        try? s.setCategory(.playback, mode: .default, options: [])
        try? s.setPreferredIOBufferDuration(0.005)
        try? s.setActive(true)
    }
}

/// WKWebView-Hülle mit CoreMIDI-Brücke (USB über Kamera-Adapter, Netzwerk- und Bluetooth-MIDI).
/// Das WebMIDI-Polyfill in der HTML-Datei spricht über webkit.messageHandlers.midi mit dieser Klasse.
final class WebController: UIViewController, WKScriptMessageHandler, WKNavigationDelegate {
    private var web: WKWebView!
    private var client = MIDIClientRef()
    private var outPort = MIDIPortRef()
    private var inPort = MIDIPortRef()
    private var connected = Set<MIDIUniqueID>()

    override var prefersStatusBarHidden: Bool { true }
    override var prefersHomeIndicatorAutoHidden: Bool { true }
    override var supportedInterfaceOrientations: UIInterfaceOrientationMask { .landscape }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor(red: 5/255, green: 6/255, blue: 11/255, alpha: 1)
        let cfg = WKWebViewConfiguration()
        cfg.allowsInlineMediaPlayback = true
        cfg.mediaTypesRequiringUserActionForPlayback = []
        cfg.userContentController.add(WeakHandler(self), name: "midi")
        web = WKWebView(frame: view.bounds, configuration: cfg)
        web.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        web.navigationDelegate = self
        web.isOpaque = false
        web.backgroundColor = view.backgroundColor
        web.scrollView.isScrollEnabled = false
        web.scrollView.bounces = false
        web.scrollView.contentInsetAdjustmentBehavior = .never
        view.addSubview(web)
        if let url = Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "www") {
            web.loadFileURL(url, allowingReadAccessTo: url.deletingLastPathComponent())
        }
        setupMIDI()
    }

    // MARK: MIDI
    private func setupMIDI() {
        MIDIClientCreateWithBlock("BrettProX" as CFString, &client) { [weak self] _ in
            DispatchQueue.main.async { self?.refresh() }
        }
        MIDIOutputPortCreate(client, "out" as CFString, &outPort)
        MIDIInputPortCreateWithBlock(client, "in" as CFString, &inPort) { [weak self] list, refCon in
            let uid = Int(bitPattern: refCon)
            var bytes: [Int] = []
            for packet in list.unsafeSequence() {
                let len = Int(packet.pointee.length)
                guard len > 0, let off = MemoryLayout<MIDIPacket>.offset(of: \MIDIPacket.data) else { continue }
                let raw = UnsafeRawPointer(packet).advanced(by: off).assumingMemoryBound(to: UInt8.self)
                for i in 0..<len { bytes.append(Int(raw[i])) }
            }
            if bytes.isEmpty { return }
            let js = "window.__midiIn&&__midiIn('i\(uid)',[\(bytes.map(String.init).joined(separator: ","))])"
            DispatchQueue.main.async { self?.web.evaluateJavaScript(js, completionHandler: nil) }
        }
        refresh()
    }

    private func uniqueID(_ obj: MIDIObjectRef) -> MIDIUniqueID {
        var id: MIDIUniqueID = 0
        MIDIObjectGetIntegerProperty(obj, kMIDIPropertyUniqueID, &id)
        return id
    }

    private func name(_ obj: MIDIObjectRef) -> String {
        var cf: Unmanaged<CFString>?
        if MIDIObjectGetStringProperty(obj, kMIDIPropertyDisplayName, &cf) == noErr, let s = cf?.takeRetainedValue() {
            return s as String
        }
        return "MIDI"
    }

    private func refresh() {
        var list: [[String: String]] = []
        for i in 0..<MIDIGetNumberOfSources() {
            let src = MIDIGetSource(i)
            let uid = uniqueID(src)
            if uid == 0 { continue }
            if !connected.contains(uid) {
                MIDIPortConnectSource(inPort, src, UnsafeMutableRawPointer(bitPattern: Int(uid)))
                connected.insert(uid)
            }
            list.append(["id": "i\(uid)", "name": name(src), "type": "input"])
        }
        for i in 0..<MIDIGetNumberOfDestinations() {
            let dst = MIDIGetDestination(i)
            let uid = uniqueID(dst)
            if uid == 0 { continue }
            list.append(["id": "o\(uid)", "name": name(dst), "type": "output"])
        }
        guard let data = try? JSONSerialization.data(withJSONObject: list),
              let json = String(data: data, encoding: .utf8) else { return }
        web?.evaluateJavaScript("window.__midiPorts&&__midiPorts(\(json))", completionHandler: nil)
    }

    private func send(to id: String, bytes: [UInt8]) {
        guard id.hasPrefix("o"), let uid = Int32(id.dropFirst()), !bytes.isEmpty, bytes.count <= 256 else { return }
        var obj = MIDIObjectRef()
        var type = MIDIObjectType.destination
        guard MIDIObjectFindByUniqueID(uid, &obj, &type) == noErr else { return }
        var packetList = MIDIPacketList()
        withUnsafeMutablePointer(to: &packetList) { pl in
            let pkt = MIDIPacketListInit(pl)
            _ = MIDIPacketListAdd(pl, MemoryLayout<MIDIPacketList>.size, pkt, 0, bytes.count, bytes)
            MIDISend(outPort, MIDIEndpointRef(obj), pl)
        }
    }

    func userContentController(_ ucc: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let body = message.body as? [String: Any], let cmd = body["cmd"] as? String else { return }
        switch cmd {
        case "list":
            refresh()
        case "send":
            if let id = body["id"] as? String, let data = body["data"] as? [Any] {
                let bytes = data.compactMap { ($0 as? NSNumber).map { UInt8(truncatingIfNeeded: $0.intValue) } }
                send(to: id, bytes: bytes)
            }
        default:
            break
        }
    }

    // MARK: Externe Links in Safari öffnen
    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        if let url = action.request.url, !url.isFileURL, url.scheme != "about", url.scheme != "blob", url.scheme != "data" {
            UIApplication.shared.open(url)
            decisionHandler(.cancel)
            return
        }
        decisionHandler(.allow)
    }
}

/// Verhindert einen Retain-Zyklus zwischen WKUserContentController und Controller.
final class WeakHandler: NSObject, WKScriptMessageHandler {
    weak var target: WKScriptMessageHandler?
    init(_ t: WKScriptMessageHandler) { target = t }
    func userContentController(_ ucc: WKUserContentController, didReceive message: WKScriptMessage) {
        target?.userContentController(ucc, didReceive: message)
    }
}
