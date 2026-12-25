'use strict';
// Empfaengt fertige Bilder vom Kern und zeigt sie sofort: Hardware-Decoder, kein Zwischenspeicher.
class Player {
  constructor(cam, canvas, onState, q) {
    this.cam = cam; this.cv = canvas; this.on = onState; this.want = q; this.q = cam.Sub && (cam.Mode === 'weit' || q === 'sub') ? 'sub' : 'main';
    this.ctx = canvas.getContext('2d', { alpha: false, desynchronized: cam.Mode === 'turbo' });
    this.recv = new Map(); this.lat = 0; this.st = { state: 'verbinde' }; this.sound = false; this.badLag = 0; this.back = 60; this.shown = 0; this.open();
  }
  open() {
    if (this.dead) return;
    const w = this.ws = new WebSocket(`ws://${location.host}/ws?id=${this.cam.Id}&q=${this.q}`); w.binaryType = 'arraybuffer'; this.born = Date.now();
    w.onmessage = e => { if (this.ws !== w) return; typeof e.data === 'string' ? this.text(JSON.parse(e.data)) : this.data(e.data); };
    w.onclose = () => { if (this.ws === w && !this.dead) { this.reset(); clearTimeout(this.rt); this.rt = setTimeout(() => this.open(), 700); } };
  }
  setQ(q) { if (this.q === q || (q === 'sub' && !this.cam.Sub)) return; this.q = q; const o = this.ws; this.ws = null; o.close(); this.reset(); this.open(); }
  // Einzelansicht = volle Aufloesung, viele Kacheln = kleiner Stream (spart Funk und Grafikkarte)
  prefer(q) { this.want = q; if (this.cam.Mode === 'weit' && this.cam.Sub) q = 'sub'; if (this.cooling) q = 'sub'; this.setQ(q); }
  text(m) {
    if (m.t === 'cfg') { this.cfg = m; this.ready = false; this.setup(); return; }
    this.st = m;
    if (this.cam.Mode === 'auto' && this.q === 'main' && this.cam.Sub && m.state === 'live') {
      this.badLag = m.lag > 800 ? this.badLag + 1 : 0;
      if (this.badLag >= 3) { // Funk zu schwach fuer den grossen Stream
        this.badLag = 0; this.cooling = true; this.setQ('sub'); clearTimeout(this.ct);
        this.ct = setTimeout(() => { this.cooling = false; this.prefer(this.want || 'main'); }, this.back * 1000); this.back = Math.min(900, this.back * 2);
      }
    }
    this.on(this);
  }
  async setup() {
    const c = this.cfg; this.err = ''; if (c.codec === 'jpeg') { this.ready = true; return; }
    const my = this.gen = (this.gen || 0) + 1; let conf;
    for (const hw of ['prefer-hardware', 'no-preference']) {
      const t = { codec: c.cs, optimizeForLatency: true, hardwareAcceleration: hw }; if (c.w > 0) { t.codedWidth = c.w; t.codedHeight = c.h; }
      try { if ((await VideoDecoder.isConfigSupported(t)).supported) { conf = t; break; } } catch { }
    }
    if (my !== this.gen || this.dead) return;
    if (!conf) {
      if (c.codec === 'h265' && this.q === 'main' && this.cam.Sub) { this.cooling = true; this.setQ('sub'); return; }
      this.err = c.codec === 'h265' ? 'Dieser PC kann H.265 nicht abspielen. Stell die Kamera auf H.264 um oder installiere die „HEVC-Videoerweiterungen“ aus dem Microsoft Store.' : 'Dieses Videoformat wird nicht unterstützt.'; this.on(this); return;
    }
    try { this.dec?.close(); } catch { }
    this.dec = new VideoDecoder({ output: f => this.show(f), error: () => { this.needKey = true; this.ready = false; if (!this.dead && this.cfg) setTimeout(() => this.cfg && this.setup(), 200); } });
    this.dec.configure(conf); this.needKey = true; this.ready = true; const p = this.pend || []; this.pend = null; for (const x of p) this.feed(...x);
  }
  data(buf) {
    const d = new DataView(buf), kind = d.getUint8(0), key = d.getUint8(1) === 1, ts = d.getFloat64(8, true), rc = d.getFloat64(16, true), body = new Uint8Array(buf, 24);
    if (kind === 2) { if (this.sound && !this.mute) this.play(body, ts); return; }
    if (this.cam.Mode === 'weit') { // kleiner Puffer gleicht Funkschwankungen aus
      const o = rc - ts / 1000; this.base = this.base === undefined || o < this.base || o > this.base + 5000 ? o : this.base + 0.02;
      const wait = ts / 1000 + this.base + 300 - Date.now(); if (wait > 2 && wait < 1500) { const g = this.ep || 0; setTimeout(() => g === (this.ep || 0) && this.feed(kind, key, ts, rc, body), wait); return; }
    }
    this.feed(kind, key, ts, rc, body);
  }
  feed(kind, key, ts, rc, body) {
    if (this.dead) return;
    if (kind === 3) {
      if (this.busy) { this.next = [ts, rc, body]; return; } this.busy = true;
      createImageBitmap(new Blob([body], { type: 'image/jpeg' })).then(b => { this.draw(b, b.width, b.height, rc); b.close(); }).catch(() => { }).finally(() => { this.busy = false; const n = this.next; this.next = null; if (n) this.feed(3, true, ...n); }); return;
    }
    if (!this.ready) { if (this.err) return; if (key) this.pend = []; if (this.pend && this.pend.length < 600) this.pend.push([kind, key, ts, rc, body]); return; }
    if (this.needKey) { if (!key) return; this.needKey = false; }
    if (this.dec.state !== 'configured') return;
    if (this.dec.decodeQueueSize > 25 && Date.now() - this.born > 4000) { // PC kommt nicht nach: nie hinterherlaufen, sondern zum naechsten vollen Bild springen
      this.needKey = true; const n = Date.now(); this.over = (this.over || []).filter(t => n - t < 60000); this.over.push(n);
      if (this.over.length >= 3 && this.q === 'main' && this.cam.Sub) { this.over = []; this.cooling = true; this.slow = true; this.setQ('sub'); clearTimeout(this.ct); this.ct = setTimeout(() => { this.cooling = false; this.slow = false; this.prefer(this.want || 'main'); }, 300000); }
      return;
    }
    this.recv.set(Math.round(ts), rc); if (this.recv.size > 700) this.recv.clear();
    try { this.dec.decode(new EncodedVideoChunk({ type: key ? 'key' : 'delta', timestamp: Math.round(ts), data: body })); } catch { this.needKey = true; }
  }
  show(f) { const rc = this.recv.get(f.timestamp); this.recv.delete(f.timestamp); // Beim Aufholen veraltete Bilder gar nicht erst zeichnen
    if (!this.dead && !(this.pic && this.dec && (this.dec.decodeQueueSize > 2 || (rc && Date.now() - rc > (this.cam.Mode === 'weit' ? 600 : 180))) && Date.now() - (this.ld || 0) < 250)) { this.ld = Date.now(); this.draw(f, f.displayWidth, f.displayHeight, rc); } f.close(); }
  draw(img, w, h, rc) {
    if (this.cv.width !== w || this.cv.height !== h) { this.cv.width = w; this.cv.height = h; }
    this.ctx.drawImage(img, 0, 0, w, h); this.shown++; if (this.fx) this.fx(img, w, h);
    if (rc) { const l = Math.max(0, Date.now() - rc); if (l < 1500) this.lat = this.lat ? this.lat * .9 + l * .1 : l; }
    if (!this.pic) { this.pic = true; this.on(this); } if (this.watch) this.watch(this);
  }
  reset() { this.ep = (this.ep || 0) + 1; this.gen = (this.gen || 0) + 1; this.ready = false; this.pend = null; this.recv.clear(); this.lat = 0; this.base = undefined; try { this.dec?.close(); } catch { } this.dec = null; this.cfg = null; this.err = ''; try { this.adec?.close(); } catch { } this.adec = null; }
  setSound(on) { this.sound = on; if (on && !this.ac) this.ac = new AudioContext({ latencyHint: 'interactive' }); if (on) this.ac.resume(); else this.ac?.suspend(); this.at = 0; }
  play(b, ts) {
    const [c, r, ch, cfg] = (this.cfg?.audio || '').split(','); const rate = +r;
    if (c === 'pcmu' || c === 'pcma') {
      const n = b.length, a = this.ac.createBuffer(1, n, rate), o = a.getChannelData(0);
      for (let i = 0; i < n; i++) o[i] = (c === 'pcmu' ? Player.ulaw(b[i]) : Player.alaw(b[i])) / 32768; this.sched(a);
    } else if (c === 'aac') {
      if (!this.adec) {
        this.adec = new AudioDecoder({ output: d => { const a = this.ac.createBuffer(d.numberOfChannels, d.numberOfFrames, d.sampleRate); for (let i = 0; i < d.numberOfChannels; i++) d.copyTo(a.getChannelData(i), { planeIndex: i, format: 'f32-planar' }); d.close(); this.sched(a); }, error: () => { this.adec = null; } });
        this.adec.configure({ codec: 'mp4a.40.2', sampleRate: rate, numberOfChannels: +ch, description: new Uint8Array(cfg.match(/../g).map(x => parseInt(x, 16))) });
      }
      if (this.adec.state === 'configured') this.adec.decode(new EncodedAudioChunk({ type: 'key', timestamp: Math.round(ts), data: b }));
    }
  }
  sched(a) { const t = this.ac.currentTime; if (this.at < t) this.at = t + .05; if (this.at > t + .3) return; const s = this.ac.createBufferSource(); s.buffer = a; s.connect(this.ac.destination); s.start(this.at); this.at += a.duration; }
  static ulaw(u) { u = ~u & 255; const t = (((u & 15) << 3) + 132 << ((u & 112) >> 4)) - 132; return u & 128 ? -t : t; }
  static alaw(a) { a ^= 85; let t = (a & 15) << 4; const s = (a & 112) >> 4; t = s === 0 ? t + 8 : s === 1 ? t + 264 : t + 264 << s - 1; return a & 128 ? t : -t; }
  close() { this.dead = true; clearTimeout(this.rt); clearTimeout(this.ct); this.ws?.close(); this.reset(); this.ac?.close(); }
}
