import SwiftUI
import WebKit
import CoreMIDI

@main
struct H4YMidiApp: App {
    var body: some Scene {
        WindowGroup {
            WebHost().ignoresSafeArea().statusBarHidden(true).background(Color.black)
        }
    }
}

struct WebHost: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> HostVC { HostVC() }
    func updateUIViewController(_ vc: HostVC, context: Context) {}
}

// Ein Gerät = Ziel (senden) und/oder Quelle (empfangen) mit gleichem Namen
struct Dev { var name: String; var dest: MIDIEndpointRef; var src: MIDIEndpointRef }

final class HostVC: UIViewController, WKScriptMessageHandler {
    var web: WKWebView!
    var client = MIDIClientRef()
    var inPort = MIDIPortRef()
    var outPort = MIDIPortRef()
    var devs: [Dev] = []
    var connected = Set<MIDIEndpointRef>()

    override var prefersStatusBarHidden: Bool { true }
    override var prefersHomeIndicatorAutoHidden: Bool { true }

    static let shim = """
    window.AndroidMidi={_d:'[]',
     devices:function(){return this._d},
     openAll:function(){webkit.messageHandlers.h4y.postMessage({a:'open'})},
     send:function(i,c){webkit.messageHandlers.h4y.postMessage({a:'send',i:i,c:c})},
     saveFile:function(n,b){webkit.messageHandlers.h4y.postMessage({a:'save',n:n,b:b});return 'Teilen-Menü geöffnet (In Dateien sichern)'},
     version:function(){return '4.1.0'},
     openUrl:function(u){webkit.messageHandlers.h4y.postMessage({a:'url',u:u})}};
    """

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        let cfg = WKWebViewConfiguration()
        cfg.userContentController.add(self, name: "h4y")
        cfg.userContentController.addUserScript(WKUserScript(source: HostVC.shim, injectionTime: .atDocumentStart, forMainFrameOnly: true))
        cfg.setValue(true, forKey: "allowFileAccessFromFileURLs")
        cfg.preferences.setValue(true, forKey: "allowFileAccessFromFileURLs")
        cfg.allowsInlineMediaPlayback = true
        cfg.mediaTypesRequiringUserActionForPlayback = []
        web = WKWebView(frame: view.bounds, configuration: cfg)
        web.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        web.scrollView.contentInsetAdjustmentBehavior = .never
        web.scrollView.bounces = false
        web.isOpaque = false
        web.backgroundColor = .black
        view.addSubview(web)
        if let u = Bundle.main.url(forResource: "index", withExtension: "html") {
            web.loadFileURL(u, allowingReadAccessTo: u.deletingLastPathComponent())
        }
        setupMIDI()
    }

    // MARK: MIDI
    func setupMIDI() {
        MIDIClientCreateWithBlock("H4Y" as CFString, &client) { [weak self] _ in
            DispatchQueue.main.async { self?.refresh() }
        }
        MIDIInputPortCreateWithBlock(client, "in" as CFString, &inPort) { [weak self] list, _ in
            self?.handle(list)
        }
        MIDIOutputPortCreate(client, "out" as CFString, &outPort)
        refresh()
    }

    func name(_ e: MIDIEndpointRef) -> String {
        var s: Unmanaged<CFString>?
        MIDIObjectGetStringProperty(e, kMIDIPropertyDisplayName, &s)
        return (s?.takeRetainedValue() as String?) ?? "MIDI-Gerät"
    }

    func refresh() {
        var list: [Dev] = []
        for i in 0..<MIDIGetNumberOfDestinations() {
            let d = MIDIGetDestination(i)
            list.append(Dev(name: name(d), dest: d, src: 0))
        }
        for i in 0..<MIDIGetNumberOfSources() {
            let s = MIDIGetSource(i), n = name(s)
            if let k = list.firstIndex(where: { $0.name == n && $0.src == 0 }) { list[k].src = s }
            else { list.append(Dev(name: n, dest: 0, src: s)) }
        }
        devs = list
        for d in devs where d.src != 0 && !connected.contains(d.src) {
            MIDIPortConnectSource(inPort, d.src, nil)
            connected.insert(d.src)
        }
        let arr: [[String: Any]] = devs.map { ["name": $0.name, "out": $0.dest != 0, "inp": $0.src != 0] }
        if let data = try? JSONSerialization.data(withJSONObject: arr), let js = String(data: data, encoding: .utf8) {
            let esc = js.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "'", with: "\\'")
            web.evaluateJavaScript("AndroidMidi._d='\(esc)';window.onNativeStatus&&onNativeStatus()", completionHandler: nil)
        }
    }

    func handle(_ list: UnsafePointer<MIDIPacketList>) {
        var p = list.pointee.packet
        for _ in 0..<list.pointee.numPackets {
            let n = Int(p.length)
            let bytes: [UInt8] = withUnsafeBytes(of: p.data) { Array($0.prefix(n)) }
            let s = bytes.map { String($0) }.joined(separator: ",")
            DispatchQueue.main.async { [weak self] in
                self?.web.evaluateJavaScript("window.onNativeMidi&&onNativeMidi(0,'\(s)')", completionHandler: nil)
            }
            p = MIDIPacketNext(&p).pointee
        }
    }

    func send(_ idx: Int, _ csv: String) {
        guard idx >= 0, idx < devs.count, devs[idx].dest != 0 else { return }
        let b = csv.split(separator: ",").compactMap { UInt8($0.trimmingCharacters(in: .whitespaces)) }
        if b.isEmpty { return }
        var buf = [UInt8](repeating: 0, count: 1024)
        buf.withUnsafeMutableBytes { raw in
            let pl = raw.baseAddress!.assumingMemoryBound(to: MIDIPacketList.self)
            let pk = MIDIPacketListInit(pl)
            _ = MIDIPacketListAdd(pl, 1024, pk, 0, b.count, b)
            MIDISend(outPort, devs[idx].dest, pl)
        }
    }

    // MARK: JS-Brücke
    func userContentController(_ c: WKUserContentController, didReceive m: WKScriptMessage) {
        guard let d = m.body as? [String: Any], let a = d["a"] as? String else { return }
        switch a {
        case "open": refresh()
        case "send":
            if let i = d["i"] as? Int ?? Int("\(d["i"] ?? "")"), let c = d["c"] as? String { send(i, c) }
        case "save":
            if let n = d["n"] as? String, let b = d["b"] as? String, let data = Data(base64Encoded: b) {
                let url = FileManager.default.temporaryDirectory.appendingPathComponent(n)
                try? data.write(to: url)
                let vc = UIActivityViewController(activityItems: [url], applicationActivities: nil)
                vc.popoverPresentationController?.sourceView = view
                vc.popoverPresentationController?.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.midY, width: 1, height: 1)
                present(vc, animated: true)
            }
        case "url":
            if let u = d["u"] as? String, let url = URL(string: u) { UIApplication.shared.open(url) }
        default: break
        }
    }
}
