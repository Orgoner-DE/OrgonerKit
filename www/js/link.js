// Verbindung zu einem HP im Heimnetz: Messwerte im Sekundentakt, Bild per WebRTC, Einzelbilder als Rueckfall.
import * as pf from './platform.js';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
export class Remote {
  /** cb: state(daten), offline(bool), auth() */
  constructor(host, cb) { this.host = host; this.cb = cb; this.run = false; this.at = 0; this.session = null; this.pc = null; this.gen = 0; }
  static async pair(host, pin) { const r = await pf.request(host, '/api/pair', { method: 'POST', body: { pin, device: pf.deviceName() } }); if (r.status !== 200) throw new Error(r.json?.error ?? 'Anmelden hat nicht geklappt.'); return r.json.token; }
  static async hello(host) { const r = await pf.request(host, '/api/hello', { timeout: 4000 }); if (r.status !== 200 || r.json?.app !== 'deskblick') throw new Error('Unter dieser Adresse läuft kein DeskBlick.'); return r.json; }
  async start() {
    if (this.run) return; this.run = true; let bad = 0;
    while (this.run) {
      const t = performance.now();
      try {
        const r = await pf.request(this.host, '/api/status?since=' + this.at, { timeout: 5000 }); if (!this.run) return; if (r.status === 401) { this.stop(); return this.cb.auth(); } if (r.status !== 200) throw new Error();
        this.at = r.json.h.at(-1)?.[0] ?? this.at; if (bad >= 3) this.cb.offline(false); bad = 0; this.cb.state(r.json);
      } catch { if (!this.run) return; if (++bad === 3) this.cb.offline(true); }
      await sleep(Math.max(200, (bad ? 2000 : document.hidden ? 5000 : 1000) - (performance.now() - t)));
    }
  }
  stop() { this.run = false; this.stopVideo(); }
  /** Bild starten. info: mode('live'|'bilder'|'warten'|'fehler', text) */
  async video(el, img, screen, info) {
    this.stopVideo(); const g = ++this.gen, ok = () => g === this.gen; info('warten'); let why = '';
    try {
      const pc = (this.pc = new RTCPeerConnection()), ms = new MediaStream(); el.srcObject = ms; for (const k of ['video', 'audio']) { const t = pc.addTransceiver(k, { direction: 'recvonly' }); try { t.receiver.jitterBufferTarget = k === 'video' ? 0 : 40; } catch { /* aeltere WebView */ } }
      pc.ontrack = (e) => { ms.addTrack(e.track); el.play().catch(() => { el.muted = true; el.play().catch(() => {}); }); };
      await pc.setLocalDescription(await pc.createOffer()); await new Promise((r) => { const t = setTimeout(r, 1200); pc.onicegatheringstatechange = () => { if (pc.iceGatheringState === 'complete') { clearTimeout(t); r(); } }; if (pc.iceGatheringState === 'complete') { clearTimeout(t); r(); } }); if (!ok()) return pc.close();
      const r = await pf.request(this.host, '/api/rtc', { method: 'POST', body: { sdp: pc.localDescription.sdp, screen }, timeout: 15000 }); if (!ok()) return pc.close(); if (r.status !== 200) throw new Error(r.json?.error);
      this.session = r.json.session; await pc.setRemoteDescription({ type: 'answer', sdp: r.json.sdp });
      await new Promise((res, rej) => { const t = setTimeout(() => rej(new Error()), 9000), done = () => { clearTimeout(t); res(); }; if (el.requestVideoFrameCallback) el.requestVideoFrameCallback(done); else el.onloadeddata = done; pc.onconnectionstatechange = () => { if (pc.connectionState === 'failed') { clearTimeout(t); rej(new Error()); } }; }); if (!ok()) return;
      info('live'); pc.onconnectionstatechange = () => { if (ok() && (pc.connectionState === 'failed' || pc.connectionState === 'closed')) setTimeout(() => ok() && this.video(el, img, screen, info), 1000); }; return;
    } catch (e) { why = e.message ?? ''; if (!ok()) return; this.closePc(); }
    // Rueckfall: etwa zwei Einzelbilder pro Sekunde ueber die normale Verbindung
    let url = null, bad = 0; const again = Date.now() + 45000;
    while (ok()) {
      if (Date.now() > again && !document.hidden) { if (url) URL.revokeObjectURL(url); return this.video(el, img, screen, info); }
      if (document.hidden) { await sleep(500); continue; }
      try { const r = await pf.request(this.host, '/api/shot?screen=' + encodeURIComponent(screen ?? ''), { timeout: 8000 }); if (!ok()) break; if (r.status !== 200) throw new Error(r.json?.error); const u = URL.createObjectURL(new Blob([r.bytes], { type: 'image/jpeg' })); img.src = u; await img.decode().catch(() => {}); if (url) URL.revokeObjectURL(url); url = u; bad = 0; info('bilder'); } catch (e) { if (ok() && ++bad >= 2) info('fehler', e.message || why || 'Vom HP kommt gerade kein Bild.'); await sleep(1500); }
      await sleep(350);
    }
    if (url) URL.revokeObjectURL(url);
  }
  closePc() { const s = this.session; this.session = null; try { this.pc?.close(); } catch { /* zu */ } this.pc = null; if (s) pf.request(this.host, '/api/rtc/close', { method: 'POST', body: { session: s } }).catch(() => {}); }
  stopVideo() { this.gen++; this.closePc(); }
}
