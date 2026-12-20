import XCTest
import WebKit
import CoreMIDI
@testable import BrettProX

/// Prüft die laufende App mit einem virtuellen MIDI-Controller: Erkennen, LEARN, Steuern,
/// Rückmeldung an den Controller, Aus-/Einstecken, Speichern und Export.
@MainActor
final class MidiTests: XCTestCase {
    private var client = MIDIClientRef()
    private var source = MIDIEndpointRef()
    private var dest = MIDIEndpointRef()
    private let received = Received()
    private var vc: WebController!

    final class Received: @unchecked Sendable {
        private let lock = NSLock()
        private var items: [(bytes: [UInt8], at: CFAbsoluteTime)] = []
        func add(_ b: [UInt8]) { lock.lock(); items.append((b, CFAbsoluteTimeGetCurrent())); lock.unlock() }
        func clear() { lock.lock(); items.removeAll(); lock.unlock() }
        func time(of b: [UInt8]) -> CFAbsoluteTime? {
            lock.lock(); defer { lock.unlock() }
            return items.first { $0.bytes == b }?.at
        }
        var all: [[UInt8]] { lock.lock(); defer { lock.unlock() }; return items.map { $0.bytes } }
    }

    override func setUp() async throws {
        continueAfterFailure = false
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        vc = try XCTUnwrap(scene.windows.first?.rootViewController as? WebController)
        XCTAssertEqual(MIDIClientCreate("Test" as CFString, nil, nil, &client), noErr)
        try await until("Seite geladen") { await self.js("!!document.getElementById('btnLayout') && !!document.getElementById('midiInSelect')") as? Bool == true }
        await js("localStorage.removeItem('brett1312_s3_v6_maps'); true")
        plug()
        try await waitPorts(true)
    }

    override func tearDown() async throws {
        MIDIClientDispose(client)
    }

    private func plug() {
        let r = received
        XCTAssertEqual(MIDISourceCreate(client, "TestCtl" as CFString, &source), noErr)
        XCTAssertEqual(MIDIDestinationCreateWithBlock(client, "TestCtl" as CFString, &dest) { list, _ in
            for m in midiBytes(list) { r.add(m) }
        }, noErr)
        // feste Kennung wie bei einem echten Gerät, das wieder eingesteckt wird
        MIDIObjectSetIntegerProperty(source, kMIDIPropertyUniqueID, 13121312)
        MIDIObjectSetIntegerProperty(dest, kMIDIPropertyUniqueID, 13121313)
    }

    private func send(_ b: [UInt8]) {
        var list = MIDIPacketList()
        let p = MIDIPacketListInit(&list)
        _ = MIDIPacketListAdd(&list, MemoryLayout<MIDIPacketList>.size, p, 0, b.count, b)
        XCTAssertEqual(MIDIReceived(source, &list), noErr)
    }

    @discardableResult
    private func js(_ s: String) async -> Any? {
        await withCheckedContinuation { c in
            vc.web.evaluateJavaScript(s) { v, e in
                if let e = e { print("JS-Fehler:", e, "bei", s) }
                nonisolated(unsafe) let out = v
                c.resume(returning: out)
            }
        }
    }

    private func until(_ what: String, _ t: Double = 60, _ cond: () async -> Bool) async throws {
        let end = CFAbsoluteTimeGetCurrent() + t
        while CFAbsoluteTimeGetCurrent() < end {
            if await cond() { return }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        if await cond() { return }
        XCTFail("Zeitüberschreitung: \(what)")
    }

    private func waitPorts(_ there: Bool) async throws {
        try await until("Port \(there ? "da" : "weg")") {
            let t = await self.js("document.getElementById('midiInSelect').textContent + '|' + document.getElementById('midiOutSelect').textContent") as? String ?? ""
            return t.contains("IN: TestCtl") == there && t.contains("OUT: TestCtl") == there
        }
    }

    private func selectOut() async {
        await js("(()=>{const s=document.getElementById('midiOutSelect');s.value=[...s.options].find(o=>o.textContent.includes('TestCtl')).value;s.onchange({target:s});})(); true")
    }

    private func learn(_ tab: String, _ slot: String, _ msgs: [[UInt8]], expect: String) async throws {
        await js("document.getElementById('btnS3Modal').click(); document.querySelector('[data-tab=\"\(tab)\"]').click(); document.querySelector('#mapcell-\(slot) [data-act=lrn]').click(); true")
        msgs.forEach(send)
        try await until("LEARN \(slot)") { await self.js("document.querySelector('#mapcell-\(slot) .map-code').textContent") as? String == expect }
    }

    func testAllesMitVirtuellemController() async throws {
        await selectOut()
        // --- LEARN: Taste, 7-Bit, 14-Bit, Pitchbend, Encoder
        try await learn("deckA", "play_A", [[0x90, 11, 127], [0x80, 11, 0]], expect: "MIDI CH1 NOTE#11")
        try await learn("mixer", "vol_A", [[0xB0, 40, 64]], expect: "MIDI CH1 CC#40")
        try await learn("mixer", "vol_B", [[0xB1, 7, 10], [0xB1, 39, 5]], expect: "MIDI14 CH2 CC7+39")
        try await learn("deckB", "pitch_B", [[0xE2, 0, 64]], expect: "PITCHBEND CH3")
        try await learn("browser", "browse_enc", [[0xB0, 50, 1]], expect: "MIDI CH1 CC#50")
        try await learn("mixer", "pfl_A", [[0x90, 12, 127], [0x80, 12, 0]], expect: "MIDI CH1 NOTE#12")
        await js("document.getElementById('btnCloseS3').click(); true")

        // --- Steuern
        send([0xB0, 40, 0])
        try await until("Fader A unten") { (await self.js("document.querySelector('[data-vol=A]').value") as? String).flatMap(Double.init) == 0 }
        send([0xB0, 40, 127])
        try await until("Fader A oben") { (await self.js("document.querySelector('[data-vol=A]').value") as? String).flatMap(Double.init) == 1 }
        send([0xB1, 7, 127]); send([0xB1, 39, 127])
        try await until("14-Bit-Fader B") { (await self.js("document.querySelector('[data-vol=B]').value") as? String).flatMap(Double.init) == 1 }
        send([0xE2, 127, 127])
        try await until("Pitch B") { ((await self.js("document.getElementById('pitch-B').value") as? String).flatMap(Double.init) ?? 0) > 1.159 }

        // --- Play über MIDI, ohne dass vorher der Bildschirm berührt wurde: Ton läuft, LED kommt zurück
        await js("document.getElementById('btnLoadLeft').click(); true")
        try await until("Deck A geladen") { await self.js("window.__brettState().loaded.A") as? Bool == true }
        received.clear()
        send([0x90, 11, 127]); send([0x80, 11, 0])
        try await until("LED an") { self.received.time(of: [0x90, 11, 127]) != nil }
        try await until("Audio läuft") { await self.js("window.__brettState().audio") as? String == "running" }
        let t0 = await js("window.__brettState().time") as? Double ?? 0
        try await until("Audio-Uhr läuft") { (await self.js("window.__brettState().time") as? Double ?? 0) > t0 + 0.2 }
        print("MESSWERT Audio:", await js("JSON.stringify(window.__brettState())") ?? "-")

        XCTAssertEqual(await js("document.getElementById('play-A').textContent") as? String, "PAUSE")

        // --- Tippen am Bildschirm meldet sich ebenfalls am Controller
        for (on, v) in [(true, UInt8(127)), (false, UInt8(18))] {
            received.clear()
            await js("document.getElementById('chCue-A').click(); true")
            try await until("LED \(on ? "an" : "aus") nach Bildschirm-Tipp") { self.received.time(of: [0x90, 12, v]) != nil }
        }

        // --- Reglerstellungen zurückmelden
        await js("document.getElementById('btnOutMode').click(); true")
        received.clear()
        await js("(()=>{const f=document.querySelector('[data-vol=A]');f.value=0.5;f.dispatchEvent(new Event('input',{bubbles:true}));})(); true")
        try await until("Fader am Bildschirm -> MIDI OUT") { self.received.all.contains { $0.count == 3 && $0[0] == 0xB0 && $0[1] == 40 && (63...64).contains($0[2]) } }
        await js("document.getElementById('btnOutMode').click(); true")

        // --- Laufzeit Controller -> App -> Controller
        var ms: [Double] = []
        for i in 0..<60 {
            try await Task.sleep(nanoseconds: 70_000_000)
            received.clear()
            let on: UInt8 = i % 2 == 0 ? 127 : 0
            let t = CFAbsoluteTimeGetCurrent()
            send([0x90, 12, 127])
            while received.time(of: [0x90, 12, on]) == nil && CFAbsoluteTimeGetCurrent() - t < 2 { try await Task.sleep(nanoseconds: 500_000) }
            let r = try XCTUnwrap(received.time(of: [0x90, 12, on]), "keine Antwort \(i): \(received.all)")
            ms.append((r - t) * 1000)
            send([0x80, 12, 0])
        }
        ms.sort()
        print(String(format: "MESSWERT MIDI hin und zurück: Median %.1f ms, 90%% %.1f ms, Maximum %.1f ms", ms[30], ms[54], ms[59]))
        XCTAssertLessThan(ms[30], 30)

        // --- Nachrichtenflut geht nicht verloren, letzter Wert zählt
        for i in 0..<2000 { send([0xB0, 40, UInt8(i % 127)]) }
        send([0xB0, 40, 127])
        try await until("Flut verarbeitet", 5) { (await self.js("document.querySelector('[data-vol=A]').value") as? String).flatMap(Double.init) == 1 }

        // --- Aus- und wieder einstecken: gleiche Kennung, Auswahl und Steuerung bleiben
        MIDIEndpointDispose(source); MIDIEndpointDispose(dest)
        try await waitPorts(false)
        plug()
        try await waitPorts(true)
        send([0xB0, 40, 0])
        try await until("Fader nach Wiedereinstecken") { (await self.js("document.querySelector('[data-vol=A]').value") as? String).flatMap(Double.init) == 0 }
        received.clear()
        await js("document.getElementById('chCue-A').click(); true")
        try await until("LED nach Wiedereinstecken") { self.received.time(of: [0x90, 12, 127]) != nil }

        // --- Neustart der Seite, sogar mit gelöschtem Webspeicher: Zuweisungen sind noch da
        await js("localStorage.clear(); true")
        vc.loadPage()
        try await until("neu geladen") { await self.js("window.__brettState && !window.__brettState().loaded.A") as? Bool == true }
        try await waitPorts(true)
        send([0xB0, 40, 127]); send([0xB0, 40, 0])
        try await until("Zuweisung nach Neustart") { (await self.js("document.querySelector('[data-vol=A]').value") as? String).flatMap(Double.init) == 0 }

        // --- Export landet als Datei, Rückfrage „löschen“ funktioniert
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let file = docs.appendingPathComponent("1312er_S3_MIDI_Mapping.json")
        try? FileManager.default.removeItem(at: file)
        await js("document.getElementById('btnExportMaps').click(); true")
        try await until("Export") { (try? String(contentsOf: file, encoding: .utf8))?.contains("play_A") == true }
        try await until("Teilen-Fenster") { self.vc.presentedViewController != nil }
        await withCheckedContinuation { c in vc.dismiss(animated: false) { c.resume() } }

        vc.web.evaluateJavaScript("document.getElementById('btnResetOverrides').click()", completionHandler: nil)
        try await until("Rückfrage") { self.vc.pressOK != nil }
        vc.pressOK?()
        try await until("Zuweisungen gelöscht") { await self.js("localStorage.getItem('brett1312_s3_v6_maps')") as? String == "{}" }
    }

    /// Werkseinstellungen dürfen nicht aus der App-Sicherung zurückkommen; alle Menüs lassen sich öffnen.
    func testMenuesUndWerkseinstellungen() async throws {
        await js("window.__fehler=[];window.addEventListener('error',e=>__fehler.push(e.message)); true")
        for t in ["vinyl", "gridjog", "soundtab", "s3led", "dj", "perf"] {
            await js("document.getElementById('btnExtrasModal').click(); document.querySelector('.extra-tab[data-etab=\(t)]').click(); true")
            let ok = await js("document.getElementById('etab-\(t)').offsetHeight > 20 && __fehler.length === 0") as? Bool
            XCTAssertEqual(ok, true, "Menü \(t)")
        }
        await js("document.getElementById('optWarnSec').value='30'; document.getElementById('optWarnSec').onchange({target:document.getElementById('optWarnSec')}); true")
        vc.web.evaluateJavaScript("document.getElementById('btnFactoryReset').click()", completionHandler: nil)
        try await until("Rückfrage") { self.vc.pressOK != nil }
        vc.pressOK?()
        try await until("neu geladen") { await self.js("window.__brettState && !window.__fehler") as? Bool == true }
        let left = await js("JSON.stringify([localStorage.getItem('brett1312_s3_v6_maps'), (window.__nativeStore||{})['brett1312_s3_v6_maps']||null])") as? String
        XCTAssertEqual(left, "[null,null]")
    }

    func testAufnahmeWirdGespeichert() async throws {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        func recs() -> [URL] { ((try? FileManager.default.contentsOfDirectory(at: docs, includingPropertiesForKeys: nil)) ?? []).filter { $0.lastPathComponent.contains("S3_MIX") } }
        recs().forEach { try? FileManager.default.removeItem(at: $0) }
        await js("document.getElementById('btnLoadLeft').click(); document.getElementById('play-A').click(); document.getElementById('btnRec').click(); true")
        try await Task.sleep(nanoseconds: 2_000_000_000)
        await js("document.getElementById('btnRec').click(); true")
        try await until("Aufnahme") { recs().contains { ((try? Data(contentsOf: $0).count) ?? 0) > 1000 } }
        print("MESSWERT Aufnahme:", recs().map { $0.lastPathComponent })
        try await until("Teilen-Fenster") { self.vc.presentedViewController != nil }
        await withCheckedContinuation { c in vc.dismiss(animated: false) { c.resume() } }
        await js("document.getElementById('play-A').click(); true")
    }

    func testBildschirmfoto() async throws {
        try await Task.sleep(nanoseconds: 1_000_000_000)
        let img: UIImage = try await vc.web.takeSnapshot(configuration: nil)
        let dir = ProcessInfo.processInfo.environment["SHOT_DIR"] ?? NSTemporaryDirectory()
        let name = UIDevice.current.userInterfaceIdiom == .pad ? "ipad.png" : "iphone.png"
        try XCTUnwrap(img.pngData()).write(to: URL(fileURLWithPath: dir).appendingPathComponent(name))
        XCTAssertGreaterThan(img.size.width, img.size.height)
        let safe = vc.view.safeAreaInsets
        XCTAssertGreaterThanOrEqual(vc.web.frame.minX, safe.left)
        XCTAssertLessThanOrEqual(vc.web.frame.maxX, vc.view.bounds.maxX - safe.right)
        print("MESSWERT Bild: Rand", safe.left, safe.right, "Fläche", vc.web.frame)
    }
}
