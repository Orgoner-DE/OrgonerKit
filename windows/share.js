'use strict';
// Freigabe im Heimnetz: Status und Bild fuer angemeldete Geraete. Nur ansehen, keine Fernsteuerung.
// Anmeldung mit 6-stelliger PIN (wird nach jeder Anmeldung neu gewuerfelt), danach mit einem Schluessel pro Geraet.
const http = require('node:http'), dgram = require('node:dgram'), crypto = require('node:crypto'), fs = require('node:fs'), path = require('node:path'), os = require('node:os');
const DISCOVERY_PORT = 47801, ASK = 'DESKBLICK?1';
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.svg': 'image/svg+xml', '.woff2': 'font/woff2' };
const CSP = "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; media-src 'self' blob:; connect-src 'self'; object-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
const sha = (t) => crypto.createHash('sha256').update(t).digest('hex');
/** Nur Adressen aus dem eigenen Netz (auch IPv6-gemappt). */
function isLocal(a) {
  a = String(a).replace(/^::ffff:/i, ''); if (a === '::1' || /^fe80:/i.test(a) || /^f[cd]/i.test(a)) return true;
  const p = a.split('.').map(Number); if (p.length !== 4 || p.some((x) => !(x >= 0 && x <= 255))) return false;
  return p[0] === 10 || p[0] === 127 || (p[0] === 192 && p[1] === 168) || (p[0] === 172 && p[1] >= 16 && p[1] <= 31) || (p[0] === 169 && p[1] === 254);
}
function addresses() {
  const r = []; for (const [name, l] of Object.entries(os.networkInterfaces())) for (const a of l ?? []) if (a.family === 'IPv4' && !a.internal && isLocal(a.address) && !a.address.startsWith('169.254.')) r.push({ ip: a.address, virtual: /vethernet|virtual|vmware|hyper-v|docker|wsl|tap|vpn/i.test(name) });
  return r.sort((a, b) => a.virtual - b.virtual).map((x) => x.ip);
}
class Share {
  /** hooks: hello(), status(since), rtc(req), closeRtc(id), shot(screen), devices(), saveDevices(list), changed() */
  constructor(www, hooks) { this.www = www; this.h = hooks; this.server = null; this.udp = null; this.port = 0; this.fails = new Map(); this.newPin(); this.seen = new Map(); }
  newPin() { this.pin = String(crypto.randomInt(0, 1e6)).padStart(6, '0'); }
  get running() { return !!this.server; }
  async start(port) {
    if (this.server) return this.port;
    for (let p = port; p < port + 10; p++) {
      const s = http.createServer((q, r) => this.handle(q, r).catch(() => { if (!r.headersSent) this.json(r, 500, { error: 'Interner Fehler.' }); else r.destroy(); }));
      s.requestTimeout = 20000; s.headersTimeout = 10000; s.maxConnections = 200;
      const ok = await new Promise((res, rej) => { s.once('error', (e) => (e.code === 'EADDRINUSE' || e.code === 'EACCES' ? res(false) : rej(e))); s.listen(p, '0.0.0.0', () => res(true)); });
      if (ok) { this.server = s; this.port = p; s.on('error', () => {}); break; }
    }
    if (!this.server) throw new Error('Kein freier Netzwerk-Anschluss gefunden (Port ' + port + ' bis ' + (port + 9) + ').');
    const u = dgram.createSocket({ type: 'udp4', reuseAddr: true }); u.on('error', () => { try { u.close(); } catch { /* schon zu */ } this.udp = null; });
    u.on('message', (m, from) => { if (m.length < 64 && m.toString('latin1').trim() === ASK && isLocal(from.address)) u.send(JSON.stringify({ ...this.h.hello(), port: this.port }), from.port, from.address, () => {}); });
    u.bind(DISCOVERY_PORT); this.udp = u; return this.port;
  }
  async stop() { const s = this.server; this.server = null; this.port = 0; try { this.udp?.close(); } catch { /* egal */ } this.udp = null; if (s) { s.closeAllConnections(); await new Promise((r) => s.close(r)); } }
  json(r, code, o) { const b = Buffer.from(JSON.stringify(o)); r.writeHead(code, { 'Content-Type': 'application/json; charset=utf-8', 'Content-Length': b.length, 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' }); r.end(b); }
  body(q, max = 262144) { return new Promise((res, rej) => { const l = []; let n = 0; q.on('data', (c) => { n += c.length; if (n > max) { rej(new Error('zu gross')); q.destroy(); } else l.push(c); }); q.on('end', () => { try { const o = JSON.parse(Buffer.concat(l).toString('utf8') || '{}'); res(o && typeof o === 'object' ? o : {}); } catch { res({}); } }); q.on('error', rej); }); }
  device(q) { const m = /^Bearer ([A-Za-z0-9_-]{43})$/.exec(q.headers.authorization ?? ''); if (!m) return null; const h = sha(m[1]); return this.h.devices().find((d) => d.key === h) ?? null; }
  /** Zu viele falsche PINs: erst fuer die Adresse, dann fuer alle kurz sperren. */
  locked(ip) { const now = Date.now(); for (const k of [ip, '*']) { const f = this.fails.get(k); if (f && f.until > now) return Math.ceil((f.until - now) / 1000); } return 0; }
  fail(ip) { const now = Date.now(); if (this.fails.size > 500) this.fails.clear(); for (const [k, max] of [[ip, 5], ['*', 20]]) { const f = this.fails.get(k) ?? { n: 0, until: 0 }; f.n++; if (f.n >= max) { f.n = 0; f.until = now + 60000; if (k === '*') { this.newPin(); this.h.changed(); } } this.fails.set(k, f); } }
  async handle(q, r) {
    const ip = q.socket.remoteAddress ?? ''; if (!isLocal(ip)) { r.destroy(); return; }
    // Nur ueber IP-Adresse, localhost oder einfachen Rechnernamen: verhindert, dass fremde Webseiten sich per DNS-Trick einklinken
    const host = (q.headers.host ?? '').replace(/:\d+$/, ''); if (!/^(\d{1,3}(\.\d{1,3}){3}|localhost|[A-Za-z0-9-]+(\.(local|fritz\.box|lan|home|station|speedport\.ip))?)$/i.test(host)) return this.json(r, 403, { error: 'Unbekannte Adresse.' });
    const u = new URL(q.url, 'http://x'), p = u.pathname;
    if (p === '/api/hello' && q.method === 'GET') return this.json(r, 200, this.h.hello());
    if (p === '/api/pair' && q.method === 'POST') {
      const w = this.locked(ip); if (w) return this.json(r, 429, { error: 'Zu viele falsche PINs. Bitte ' + w + ' Sekunden warten.', wait: w });
      const b = await this.body(q, 4096), pin = String(b.pin ?? '').replace(/\D/g, '');
      if (pin.length !== 6 || !crypto.timingSafeEqual(Buffer.from(pin), Buffer.from(this.pin))) { this.fail(ip); return this.json(r, 403, { error: 'Die PIN stimmt nicht. Sie steht am HP unter „Im WLAN zeigen“.' }); }
      this.fails.delete(ip); this.newPin(); const token = crypto.randomBytes(32).toString('base64url'), list = this.h.devices().slice(-19);
      list.push({ id: crypto.randomUUID(), key: sha(token), name: String(b.device ?? 'Gerät').replace(/[^\p{L}\p{N} ._()-]/gu, '').slice(0, 40).trim() || 'Gerät', since: Date.now() }); this.h.saveDevices(list); this.h.changed(); return this.json(r, 200, { token });
    }
    if (p.startsWith('/api/')) {
      const d = this.device(q); if (!d) return this.json(r, 401, { error: 'Bitte neu mit der PIN anmelden.' });
      const before = this.seen.get(d.id) ?? 0; this.seen.set(d.id, Date.now()); if (Date.now() - before > 15000) this.h.changed();
      if (p === '/api/status' && q.method === 'GET') return this.json(r, 200, this.h.status(Number(u.searchParams.get('since')) || 0));
      if (p === '/api/rtc' && q.method === 'POST') { try { return this.json(r, 200, await this.h.rtc({ ...(await this.body(q)), device: d.id, name: d.name })); } catch (e) { return this.json(r, 503, { error: e.message }); } }
      if (p === '/api/rtc/close' && q.method === 'POST') { const b = await this.body(q, 4096); this.h.closeRtc(String(b.session ?? ''), d.id); return this.json(r, 200, {}); }
      if (p === '/api/shot' && q.method === 'GET') { try { const j = await this.h.shot(String(u.searchParams.get('screen') ?? '')); r.writeHead(200, { 'Content-Type': 'image/jpeg', 'Content-Length': j.length, 'Cache-Control': 'no-store' }); return r.end(j); } catch (e) { return this.json(r, 503, { error: e.message }); } }
      return this.json(r, 404, { error: 'Gibt es nicht.' });
    }
    if (q.method !== 'GET' && q.method !== 'HEAD') return this.json(r, 405, { error: 'Nicht erlaubt.' });
    const f = path.normalize(path.join(this.www, p === '/' ? 'index.html' : decodeURIComponent(p)));
    if (!f.startsWith(this.www + path.sep) || !TYPES[path.extname(f)]) return this.json(r, 404, { error: 'Gibt es nicht.' });
    let b; try { b = await fs.promises.readFile(f); } catch { return this.json(r, 404, { error: 'Gibt es nicht.' }); }
    r.writeHead(200, { 'Content-Type': TYPES[path.extname(f)], 'Content-Length': b.length, 'Cache-Control': f.endsWith('.woff2') ? 'max-age=86400' : 'no-cache', 'Content-Security-Policy': CSP, 'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer' }); r.end(q.method === 'HEAD' ? undefined : b);
  }
  active(ms = 15000) { const now = Date.now(); return [...this.seen].filter(([, t]) => now - t < ms).map(([id]) => id); }
}
/** Sucht DeskBlick-Rechner im eigenen Netz. */
function discover(ms = 1600, extra = []) {
  return new Promise((res) => {
    const found = new Map(), s = dgram.createSocket('udp4'); let t; const end = () => { clearTimeout(t); try { s.close(); } catch { /* zu */ } res([...found.values()]); };
    s.on('error', end); s.on('message', (m, f) => { try { const o = JSON.parse(m); if (o.app === 'deskblick' && Number.isInteger(o.port) && isLocal(f.address)) found.set(o.id, { id: String(o.id), name: String(o.name).slice(0, 60), model: String(o.model ?? '').slice(0, 80), version: String(o.version ?? ''), ip: f.address, port: o.port }); } catch { /* fremde Antwort */ } });
    s.bind(0, () => {
      s.setBroadcast(true); const to = new Set(['255.255.255.255', ...extra]); for (const l of Object.values(os.networkInterfaces())) for (const a of l ?? []) if (a.family === 'IPv4' && !a.internal) { const ip = a.address.split('.').map(Number), nm = a.netmask.split('.').map(Number); to.add(ip.map((x, i) => (x & nm[i]) | (~nm[i] & 255)).join('.')); }
      const ask = () => { for (const x of to) s.send(ASK, DISCOVERY_PORT, x, () => {}); }; ask(); setTimeout(() => { try { ask(); } catch { /* zu */ } }, 500); t = setTimeout(end, ms);
    });
  });
}
/** Einfache HTTP-Anfrage an einen DeskBlick-Rechner im eigenen Netz. */
function request({ ip, port, method = 'GET', path: p, token, body, timeout = 8000 }) {
  return new Promise((res, rej) => {
    if (!isLocal(ip) || !(port > 0 && port < 65536) || !/^\/api\//.test(p)) return rej(new Error('Die Adresse gehört nicht zum eigenen Netz.'));
    const b = body === undefined ? null : Buffer.from(JSON.stringify(body)), q = http.request({ host: ip, port, method, path: p, timeout, headers: { ...(token ? { Authorization: 'Bearer ' + token } : {}), ...(b ? { 'Content-Type': 'application/json', 'Content-Length': b.length } : {}) } }, (r) => { const l = []; let n = 0; r.on('data', (c) => { n += c.length; if (n > 3e7) q.destroy(new Error('Antwort zu groß')); else l.push(c); }); r.on('end', () => { const d = Buffer.concat(l), j = /json/.test(r.headers['content-type'] ?? ''); let v = null; try { v = j ? JSON.parse(d.toString('utf8')) : d; } catch { /* leer */ } res({ status: r.statusCode, [j ? 'json' : 'bytes']: v }); }); r.on('error', rej); });
    q.on('timeout', () => q.destroy(new Error('Der HP antwortet nicht.'))); q.on('error', (e) => rej(new Error(/ECONNREFUSED|EHOSTUNREACH|ENETUNREACH|ETIMEDOUT/.test(e.code ?? '') ? 'Der HP ist nicht erreichbar.' : e.message))); q.end(b);
  });
}
module.exports = { Share, discover, request, isLocal, addresses, DISCOVERY_PORT };
