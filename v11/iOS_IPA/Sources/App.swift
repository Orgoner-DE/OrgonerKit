import UIKit
import WebKit
import CoreMIDI
import AVFoundation
#if !targetEnvironment(simulator)
import CoreAudioKit
#endif

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        configureLowLatencyAudio()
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

/// Fenster über den Szenen-Lebenszyklus (neuere iOS-SDKs starten Apps ohne ihn nicht mehr).
final class SceneDelegate: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        guard let ws = scene as? UIWindowScene else { return }
        let w = UIWindow(windowScene: ws)
        w.rootViewController = WebController()
        w.makeKeyAndVisible()
        window = w
    }
    func sceneDidBecomeActive(_ scene: UIScene) {
        (window?.rootViewController as? WebController)?.resumeAudio()
    }
}

/// Zerlegt eine MIDI-Paketliste in die Bytes der einzelnen Pakete.
func midiBytes(_ list: UnsafePointer<MIDIPacketList>) -> [[UInt8]] {
    var out: [[UInt8]] = []
    for packet in list.unsafeSequence() {
        let len = Int(packet.pointee.length)
        guard len > 0, let off = MemoryLayout<MIDIPacket>.offset(of: \MIDIPacket.data) else { continue }
        let raw = UnsafeRawPointer(packet).advanced(by: off).assumingMemoryBound(to: UInt8.self)
        out.append(Array(UnsafeBufferPointer(start: raw, count: len)))
    }
    return out
}

/// WKWebView-Hülle mit CoreMIDI-Brücke (USB, Bluetooth-MIDI und andere Apps auf dem Gerät).
/// Das WebMIDI-Polyfill in der HTML-Datei spricht über webkit.messageHandlers.midi mit dieser Klasse.
final class WebController: UIViewController, WKScriptMessageHandler, WKNavigationDelegate, WKUIDelegate {
    private(set) var web: WKWebView!
    private var client = MIDIClientRef()
    private var outPort = MIDIPortRef()
    private var inPort = MIDIPortRef()
    private var connected: [MIDIUniqueID: MIDIEndpointRef] = [:]
    // Eigener Ein-/Ausgang, über den andere MIDI-Apps die App sehen
    private var appSource = MIDIEndpointRef()
    private var appDest = MIDIEndpointRef()
    // Eingehende Nachrichten: gesammelt und in einem Rutsch übergeben, damit sich nichts staut
    private let inLock = NSLock()
    private var inQueue: [(id: String, bytes: [UInt8])] = []
    private var inScheduled = false
    private var file: (url: URL, handle: FileHandle)?
    /// Bestätigt die gerade offene Rückfrage (für die automatischen Tests).
    private(set) var pressOK: (() -> Void)?

    override var prefersStatusBarHidden: Bool { true }
    override var prefersHomeIndicatorAutoHidden: Bool { true }
    override var supportedInterfaceOrientations: UIInterfaceOrientationMask { .landscape }

    // Wischen am Rand trifft zuerst die Fader, nicht das Kontrollzentrum
    override var preferredScreenEdgesDeferringSystemGestures: UIRectEdge { .all }

    /// Links und rechts Platz für Notch bzw. Dynamic Island lassen.
    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let s = view.safeAreaInsets
        web.frame = view.bounds.inset(by: UIEdgeInsets(top: 0, left: s.left, bottom: 0, right: s.right))
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor(red: 5/255, green: 6/255, blue: 11/255, alpha: 1)
        let cfg = WKWebViewConfiguration()
        cfg.allowsInlineMediaPlayback = true
        cfg.mediaTypesRequiringUserActionForPlayback = []
        cfg.userContentController.add(WeakHandler(self), name: "midi")
        installStore(cfg.userContentController)
        web = WKWebView(frame: view.bounds, configuration: cfg)
        web.navigationDelegate = self
        web.uiDelegate = self
        web.isOpaque = false
        web.backgroundColor = view.backgroundColor
        web.scrollView.isScrollEnabled = false
        web.scrollView.bounces = false
        web.scrollView.contentInsetAdjustmentBehavior = .never
        view.addSubview(web)
        loadPage()
        setupMIDI()
        NotificationCenter.default.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in
            let t = n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
            if t == AVAudioSession.InterruptionType.ended.rawValue { self?.resumeAudio() }
        }
    }

    func loadPage() {
        if let url = Bundle.main.url(forResource: "1312erBRETTProX", withExtension: "html", subdirectory: "WebApp") {
            web.loadFileURL(url, allowingReadAccessTo: url.deletingLastPathComponent())
        }
    }

    /// Nach Anruf, Wecker oder Rückkehr aus dem Hintergrund den Ton wieder starten.
    func resumeAudio() {
        try? AVAudioSession.sharedInstance().setActive(true)
        web?.evaluateJavaScript("window.__audioResume&&__audioResume()", completionHandler: nil)
    }

    // MARK: Sicherung der Zuweisungen (zusätzlich zum Webspeicher, den iOS leeren darf)
    private static let storeKey = "webstore"
    private func installStore(_ ucc: WKUserContentController) {
        let store = UserDefaults.standard.dictionary(forKey: Self.storeKey) as? [String: String] ?? [:]
        guard let d = try? JSONSerialization.data(withJSONObject: store), let json = String(data: d, encoding: .utf8) else { return }
        ucc.removeAllUserScripts()
        ucc.addUserScript(WKUserScript(source: "window.__nativeStore=\(json);", injectionTime: .atDocumentStart, forMainFrameOnly: true))
    }
    private func store(_ key: String, _ value: String) {
        var s = UserDefaults.standard.dictionary(forKey: Self.storeKey) as? [String: String] ?? [:]
        s[key] = value.isEmpty ? nil : value
        UserDefaults.standard.set(s, forKey: Self.storeKey)
        installStore(web.configuration.userContentController)
    }

    // MARK: MIDI
    private func setupMIDI() {
        MIDIClientCreateWithBlock("BrettProX" as CFString, &client) { [weak self] _ in
            DispatchQueue.main.async { self?.refresh() }
        }
        MIDIOutputPortCreate(client, "out" as CFString, &outPort)
        MIDIInputPortCreateWithBlock(client, "in" as CFString, &inPort) { [weak self] list, refCon in
            self?.receive("i\(Int(bitPattern: refCon))", list)
        }
        let appName = "1312er BRETT PRO X" as CFString
        MIDISourceCreate(client, appName, &appSource)
        MIDIDestinationCreateWithBlock(client, appName, &appDest) { [weak self] list, _ in
            self?.receive("iapp", list)
        }
        refresh()
    }

    /// Läuft auf dem MIDI-Thread.
    private func receive(_ id: String, _ list: UnsafePointer<MIDIPacketList>) {
        let packets = midiBytes(list)
        if packets.isEmpty { return }
        inLock.lock()
        for p in packets { inQueue.append((id, p)) }
        let schedule = !inScheduled
        inScheduled = true
        inLock.unlock()
        if schedule { DispatchQueue.main.async { [weak self] in self?.deliver() } }
    }

    private func deliver() {
        inLock.lock()
        let q = inQueue
        inQueue.removeAll(keepingCapacity: true)
        inScheduled = false
        inLock.unlock()
        var js = "if(window.__midiIn){"
        for m in q { js += "__midiIn('\(m.id)',[\(m.bytes.map(String.init).joined(separator: ","))]);" }
        web.evaluateJavaScript(js + "}", completionHandler: nil)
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
        var present: [MIDIUniqueID: MIDIEndpointRef] = [:]
        for i in 0..<MIDIGetNumberOfSources() {
            let src = MIDIGetSource(i)
            let uid = uniqueID(src)
            if uid == 0 || src == appSource { continue }
            // Wieder eingesteckte Geräte behalten die Kennung, sind aber ein neuer Endpunkt
            if connected[uid] != src {
                MIDIPortConnectSource(inPort, src, UnsafeMutableRawPointer(bitPattern: Int(uid)))
            }
            present[uid] = src
            list.append(["id": "i\(uid)", "name": name(src), "type": "input"])
        }
        for i in 0..<MIDIGetNumberOfDestinations() {
            let dst = MIDIGetDestination(i)
            let uid = uniqueID(dst)
            if uid == 0 || dst == appDest { continue }
            list.append(["id": "o\(uid)", "name": name(dst), "type": "output"])
        }
        connected = present
        list.append(["id": "iapp", "name": "Andere Apps", "type": "input"])
        list.append(["id": "oapp", "name": "Andere Apps", "type": "output"])
        guard let data = try? JSONSerialization.data(withJSONObject: list),
              let json = String(data: data, encoding: .utf8) else { return }
        web?.evaluateJavaScript("window.__midiPorts&&__midiPorts(\(json))", completionHandler: nil)
    }

    private func send(to id: String, bytes: [UInt8]) {
        guard !bytes.isEmpty, bytes.count <= 256 else { return }
        var target = MIDIObjectRef()
        if id != "oapp" {
            var type = MIDIObjectType.destination
            guard id.hasPrefix("o"), let uid = Int32(id.dropFirst()),
                  MIDIObjectFindByUniqueID(uid, &target, &type) == noErr else { return }
        }
        let size = 1024
        let raw = UnsafeMutableRawPointer.allocate(byteCount: size, alignment: MemoryLayout<MIDIPacketList>.alignment)
        defer { raw.deallocate() }
        let pl = raw.bindMemory(to: MIDIPacketList.self, capacity: 1)
        _ = MIDIPacketListAdd(pl, size, MIDIPacketListInit(pl), 0, bytes.count, bytes)
        if id == "oapp" { MIDIReceived(appSource, pl) } else { MIDISend(outPort, MIDIEndpointRef(target), pl) }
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
        case "store":
            if let k = body["key"] as? String, let v = body["value"] as? String { store(k, v) }
        case "bluetooth":
            showBluetooth()
        case "fileBegin":
            beginFile(body["name"] as? String ?? "Datei")
        case "fileChunk":
            if let s = body["data"] as? String, let d = Data(base64Encoded: s) { try? file?.handle.write(contentsOf: d) }
        case "fileEnd":
            endFile()
        default:
            break
        }
    }

    // MARK: Dateien (liegen in der Dateien-App unter „1312er BRETT PRO X“)
    private func beginFile(_ name: String) {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let url = docs.appendingPathComponent((name as NSString).lastPathComponent)
        FileManager.default.createFile(atPath: url.path, contents: nil)
        file = (try? FileHandle(forWritingTo: url)).map { (url, $0) }
    }

    private func endFile() {
        guard let f = file else { return }
        file = nil
        try? f.handle.close()
        let share = UIActivityViewController(activityItems: [f.url], applicationActivities: nil)
        share.popoverPresentationController?.sourceView = view
        share.popoverPresentationController?.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.midY, width: 1, height: 1)
        if presentedViewController == nil { present(share, animated: true) }
    }

    // MARK: Bluetooth-MIDI koppeln
    private func showBluetooth() {
        #if !targetEnvironment(simulator)
        let bt = CABTMIDICentralViewController()
        bt.navigationItem.rightBarButtonItem = UIBarButtonItem(systemItem: .done, primaryAction: UIAction { [weak self] _ in
            self?.dismiss(animated: true)
            self?.refresh()
        })
        let nav = UINavigationController(rootViewController: bt)
        nav.modalPresentationStyle = .formSheet
        if presentedViewController == nil { present(nav, animated: true) }
        #endif
    }

    // MARK: Hinweise und Rückfragen der Oberfläche
    private func ask(_ text: String, cancel: Bool, done: @escaping (Bool) -> Void) {
        guard presentedViewController == nil else { done(false); return }
        let a = UIAlertController(title: nil, message: text, preferredStyle: .alert)
        if cancel { a.addAction(UIAlertAction(title: "Abbrechen", style: .cancel) { [weak self] _ in self?.pressOK = nil; done(false) }) }
        a.addAction(UIAlertAction(title: "OK", style: .default) { [weak self] _ in self?.pressOK = nil; done(true) })
        present(a, animated: true) { [weak self] in
            self?.pressOK = { [weak self] in self?.pressOK = nil; a.dismiss(animated: false) { done(true) } }
        }
    }

    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping () -> Void) {
        ask(message, cancel: false) { _ in completionHandler() }
    }

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
        ask(message, cancel: true, done: completionHandler)
    }

    /// iOS hat den Web-Prozess beendet (z. B. Speicher knapp): neu laden statt weißer Seite.
    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) { loadPage() }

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
