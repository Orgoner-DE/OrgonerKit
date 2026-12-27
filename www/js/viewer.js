// Zuschauen: HP im Netz finden, anmelden, Bild zeigen (mit Zoom per Finger oder Mausrad).
import { h, fill, btn, toast, store } from './core.js';
import * as pf from './platform.js';
import { Remote } from './link.js';
import { mark } from './cockpit.js';
export const hosts = { all: () => store.get('hosts', []), save(x) { const l = hosts.all().filter((y) => y.id !== x.id); l.unshift(x); store.set('hosts', l.slice(0, 12)); }, drop(id) { store.set('hosts', hosts.all().filter((y) => y.id !== id)); if (store.get('host') === id) store.set('host', null); } };
/** Verbinden: gefundene HPs, Adresse von Hand, PIN. done(host) bei Erfolg. */
export class Verbinden {
  constructor(done) { this.done = done; this.el = h('section.page', { 'aria-label': 'Verbinden' }); this.found = []; this.busy = false; }
  async show(msg) {
    if (pf.kind === 'browser') { const m = /pin=(\d{6})/.exec(location.hash); if (m) { history.replaceState(null, '', '/'); try { return await this.login({ id: 'here' }, m[1]); } catch (e) { msg = e.message; } } return this.pin({ id: 'here', name: '' }, msg); }
    this.msg = msg; this.draw(); if (!this.busy) this.search();
  }
  async search() { this.busy = true; this.draw(); try { this.found = await pf.discover(); } catch (e) { toast(e.message, 'bad'); } this.busy = false; if (this.el.isConnected && !this.asking) this.draw(); }
  draw() {
    this.asking = false; const known = hosts.all(), seen = new Set(this.found.map((f) => f.id)), list = [...this.found, ...known.filter((k) => !seen.has(k.id)).map((k) => ({ ...k, away: true }))], ip = h('input', { type: 'text', inputmode: 'decimal', placeholder: 'z. B. 192.168.0.42', 'aria-label': 'Adresse vom HP', autocomplete: 'off' });
    const go = async () => { const m = /^\s*(?:https?:\/\/)?(\d{1,3}(?:\.\d{1,3}){3})(?::(\d+))?\/?\s*$/.exec(ip.value); if (!m) throw new Error('Das ist keine gültige Adresse. Sie steht am HP unter „Im WLAN zeigen“.'); const x = { ip: m[1], port: Number(m[2] ?? 47800) }; await this.take({ ...(await Remote.hello(x)), ...x }); };
    fill(this.el, h('h1', {}, 'Welchen HP willst du sehen?'), this.msg ? h('p.note', {}, this.msg) : null, h('ul.hosts', {}, list.map((x) => h('li', {}, h('button', { type: 'button', onclick: () => this.take(x).catch((e) => toast(e.message, 'bad', 6000)) }, h('b', {}, x.name), h('span', {}, [x.model, x.ip].filter(Boolean).join(', ')), h('em', {}, x.away ? 'gerade nicht gefunden' : known.some((k) => k.id === x.id) ? 'angemeldet' : 'neu'))))), h('p.dim', { role: 'status' }, this.busy ? 'Suche im WLAN …' : list.length ? '' : 'Noch keinen HP gefunden.'),
      !this.busy && !this.found.length ? h('section', {}, h('h2', {}, 'So klappt es'), h('ol.steps', {}, h('li', {}, 'DeskBlick auf dem HP installieren und „Das ist der HP“ wählen.'), h('li', {}, 'Dort „Im WLAN zeigen“ einschalten.'), h('li', {}, 'Dieses Gerät muss im selben WLAN sein wie der HP, nicht im Gastnetz.'))) : null, h('p.btns', {}, btn('Noch mal suchen', () => this.search())), h('form.addr', { onsubmit: (e) => { e.preventDefault(); this.goBtn.click(); } }, h('label', {}, 'Oder Adresse eintippen', ip), (this.goBtn = btn('Verbinden', go))));
  }
  async take(x) { const k = hosts.all().find((y) => y.id === x.id); if (k?.token) { const y = { ...k, ...x, token: k.token }; delete y.away; hosts.save(y); return this.done(y); } if (x.away) throw new Error('Dieser HP antwortet gerade nicht.'); this.pin(x); }
  pin(x, msg) {
    this.asking = true; const i = h('input.pinin', { type: 'text', inputmode: 'numeric', autocomplete: 'one-time-code', maxlength: '7', 'aria-label': 'PIN' }), err = h('p.err', { role: 'alert' }, msg ?? ''), b = btn('Verbinden', async () => { const p = i.value.replace(/\D/g, ''); err.textContent = ''; if (p.length !== 6) { err.textContent = 'Die PIN hat 6 Ziffern.'; return; } try { await this.login(x, p); } catch (e) { err.textContent = e.message; i.select(); } }, 'main'); i.addEventListener('input', () => { if (i.value.replace(/\D/g, '').length === 6) b.click(); });
    fill(this.el, h('h1', {}, 'PIN eingeben'), h('p.lead', {}, 'Sie steht am HP' + (x.name ? ' „' + x.name + '“' : '') + ' unter „Im WLAN zeigen“.'), h('form', { onsubmit: (e) => { e.preventDefault(); b.click(); } }, i, err, h('p.btns', {}, b, pf.kind === 'browser' ? null : btn('Zurück', () => this.draw())))); i.focus();
  }
  async login(x, pin) { const token = await Remote.pair(x, pin), y = { id: x.id, name: x.name ?? '', model: x.model ?? '', ip: x.ip, port: x.port, token }; if (pf.kind === 'browser') { const n = await Remote.hello(y).catch(() => ({})); y.name = n.name ?? ''; } hosts.save(y); this.done(y); }
}
const awake = (on) => { if (pf.kind === 'android') pf.call('awake', on).catch(() => {}); }; // Handy nicht einschlafen lassen, solange das Bild laeuft
/** Das Bild vom HP. */
export class Bild {
  constructor(big) {
    this.big = big; this.v = h('video', { autoplay: true, playsinline: true, muted: !store.get('ton', false) }); this.v.muted = !store.get('ton', false); this.img = h('img', { alt: 'Bild vom HP', hidden: true }); this.box = h('div.media', {}, this.v, this.img); this.msg = h('div.msg', { role: 'status' }); this.stage = h('div.stage', {}, this.box, this.msg);
    this.sel = h('select', { 'aria-label': 'Bildschirm', hidden: true, onchange: () => { this.screen = this.sel.value; this.again(); } }); this.mode = h('span.dim'); this.ton = btn('', () => { const on = this.v.muted; this.v.muted = !on; store.set('ton', on); this.label(); }); this.fs = btn('Vollbild', () => this.big(true));
    this.el = h('section.bild', { 'aria-label': 'Bild vom HP' }, this.stage, h('div.tools', {}, this.mode, this.sel, this.ton, this.fs)); this.label(); this.zoom();
  }
  label() { this.ton.textContent = this.v.muted ? 'Ton an' : 'Ton aus'; }
  screens(l) { const k = JSON.stringify(l); if (k === this.k) return; this.k = k; this.sel.hidden = l.length < 2; fill(this.sel, l.map((s, i) => h('option', { value: s.id }, 'Bildschirm ' + (i + 1) + (s.label && !/^Bildschirm/.test(s.label) ? ': ' + s.label : '')))); const cur = l.find((s) => s.id === this.screen) ?? l.find((s) => s.primary) ?? l[0]; if (cur) { const change = this.screen && this.screen !== cur.id; this.screen = cur.id; this.sel.value = cur.id; if (change && this.remote) this.again(); } }
  start(remote) { if (this.remote === remote) return; this.remote = remote; this.again(); awake(true); }
  stop() { if (this.remote) awake(false); this.remote?.stopVideo(); this.remote = null; this.v.srcObject = null; }
  again() { this.reset(); this.remote?.video(this.v, this.img, this.screen ?? '', (m, t) => { this.v.hidden = m === 'bilder' || m === 'fehler'; this.img.hidden = m !== 'bilder'; this.msg.hidden = m === 'live' || m === 'bilder'; this.ton.hidden = m === 'bilder'; if (m === 'warten') fill(this.msg, mark('wait'), h('p', {}, 'Das Bild vom HP wird geholt …')); if (m === 'fehler') fill(this.msg, mark('warn'), h('p', {}, t)); this.mode.textContent = m === 'live' ? 'Live' : m === 'bilder' ? 'Einzelbilder, weil die Live-Verbindung nicht durchkommt' : ''; }); }
  offline(on) { if (on) { this.msg.hidden = false; fill(this.msg, mark('warn'), h('p', {}, 'Der HP antwortet nicht. Ist er an und im selben WLAN? DeskBlick versucht es weiter.')); } else this.again(); }
  reset() { this.z = 1; this.x = this.y = 0; this.apply(); }
  apply() { const r = this.stage.getBoundingClientRect(), mx = (r.width * (this.z - 1)) / 2, my = (r.height * (this.z - 1)) / 2; this.x = Math.max(-mx, Math.min(mx, this.x)); this.y = Math.max(-my, Math.min(my, this.y)); this.box.style.transform = this.z === 1 ? '' : `translate(${this.x}px,${this.y}px) scale(${this.z})`; this.stage.classList.toggle('zoomed', this.z > 1); }
  at(cx, cy, z) { const r = this.stage.getBoundingClientRect(), px = cx - r.left - r.width / 2, py = cy - r.top - r.height / 2; z = Math.max(1, Math.min(6, z)); this.x = px - ((px - this.x) * z) / this.z; this.y = py - ((py - this.y) * z) / this.z; this.z = z; this.apply(); }
  zoom() {
    this.z = 1; this.x = this.y = 0; const P = new Map(); let d0 = 0, z0 = 1, tap = 0, moved = false; const st = this.stage; const mid = () => { const [a, b] = [...P.values()]; return [(a.x + b.x) / 2, (a.y + b.y) / 2, Math.hypot(a.x - b.x, a.y - b.y)]; };
    st.addEventListener('pointerdown', (e) => { P.set(e.pointerId, { x: e.clientX, y: e.clientY }); try { st.setPointerCapture(e.pointerId); } catch { /* egal */ } moved = false; if (P.size === 2) { d0 = mid()[2]; z0 = this.z; } });
    st.addEventListener('pointermove', (e) => { const p = P.get(e.pointerId); if (!p) return; const dx = e.clientX - p.x, dy = e.clientY - p.y; if (Math.abs(dx) + Math.abs(dy) > 6) moved = true; p.x = e.clientX; p.y = e.clientY; if (P.size === 2) { const [x, y, d] = mid(); this.at(x, y, (z0 * d) / Math.max(20, d0)); } else if (this.z > 1) { this.x += dx; this.y += dy; this.apply(); } });
    const up = (e) => { const was = P.size; P.delete(e.pointerId); if (e.type === 'pointerup' && was === 1 && !moved) { if (e.timeStamp - tap < 320) { tap = 0; this.at(e.clientX, e.clientY, this.z > 1 ? 1 : 2.5); } else tap = e.timeStamp; } }; st.addEventListener('pointerup', up); st.addEventListener('pointercancel', up); st.addEventListener('wheel', (e) => { e.preventDefault(); this.at(e.clientX, e.clientY, this.z * Math.exp(-e.deltaY / 400)); }, { passive: false });
  }
}
/** HDMI-Eingang am Handy: das Bild selbst zeigt ein eigenes Android-Fenster. */
export class HdmiHandy {
  constructor() { this.el = h('section.page', { 'aria-label': 'HDMI-Eingang' }); }
  async show() { this.on = true; await this.look(); clearInterval(this.t); this.t = setInterval(() => this.look().catch(() => {}), 2500); } hide() { this.on = false; clearInterval(this.t); }
  async look() {
    const l = await pf.call('usb'), k = JSON.stringify(l); if (k === this.k) return; this.k = k; const v = l.filter((d) => d.video);
    fill(this.el, h('h1', {}, 'HDMI-Eingang'), v.length ? [h('p.lead', {}, 'Gefunden: ' + v[0].name), h('p.btns', {}, btn('Bild anzeigen', () => pf.call('uvc', { id: v[0].id }), 'main')), h('p.dim', {}, 'Android fragt beim ersten Mal nach Kamera und USB-Gerät. Beides ist nur für diesen Adapter. Der Ton bleibt hier aus.')]
      : [h('p.lead', {}, 'Am Handy hängt kein HDMI-Eingang.' + (l.length ? ' Erkannt wurde nur: ' + l.map((d) => d.name).join(', ') + '.' : '')), h('p', {}, 'Der HDMI-Anschluss an einem normalen USB-C-Verteiler ist ein Ausgang. Er kann ein Bild nur abgeben, nicht annehmen. Das lässt sich mit keiner App ändern.'), h('section', {}, h('h2', {}, 'Zwei Wege zum Bild vom HP'), h('ul.steps', {}, h('li', {}, 'Ohne Zubehör: über das WLAN, unter „Bild“.'), h('li', {}, 'Über Kabel: mit einem Adapter mit HDMI-Eingang („HDMI Capture“, „UVC“). HDMI-Kabel vom HP in den Adapter, Adapter ans Handy. Er erscheint dann hier von selbst.')))]);
  }
}
