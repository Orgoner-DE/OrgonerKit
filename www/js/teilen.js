import { h, fill, btn, toggle, toast } from './core.js';
import * as pf from './platform.js';
import qrcode from '../vendor/qrcode.js';
const qr = (t) => { const q = qrcode(0, 'M'); q.addData(t); q.make(); const n = q.getModuleCount(); let d = ''; for (let y = 0; y < n; y++) for (let x = 0; x < n; x++) if (q.isDark(y, x)) d += 'M' + (x + 3) + ' ' + (y + 3) + 'h1v1h-1z'; const e = document.createElementNS('http://www.w3.org/2000/svg', 'svg'); e.setAttribute('viewBox', '0 0 ' + (n + 6) + ' ' + (n + 6)); e.setAttribute('class', 'qr'); e.setAttribute('role', 'img'); e.setAttribute('aria-label', 'QR-Code zum Verbinden'); e.innerHTML = '<rect width="100%" height="100%" fill="#fff"/><path d="' + d + '" fill="#000" shape-rendering="crispEdges"/>'; return e; };
/** Seite "Im WLAN zeigen" auf dem HP. */
export class Teilen {
  constructor(ctx) { this.ctx = ctx; this.el = h('section.page', { 'aria-label': 'Im WLAN zeigen' }); this.fw = null; this.draw(ctx.share); }
  async show() { if (this.ctx.share.on && this.fw === null) { this.fw = await pf.call('firewall', false).catch(() => null); this.key = null; this.draw(this.ctx.share); } }
  draw(s) {
    const key = JSON.stringify([s, this.fw]); if (key === this.key) return; this.key = key; const ip = s.ips[0], c = this.ctx, url = 'http://' + ip + ':' + s.port + '/';
    fill(this.el, h('h1', {}, 'Im WLAN zeigen'), h('p.lead', {}, 'Handy oder zweiter PC sehen dann das Bild und die Übersicht vom HP. Nur ansehen, niemand kann etwas steuern. Es funktioniert nur im eigenen Netz.'),
      toggle('WLAN-Anzeige einschalten', s.on ? 'Läuft, auch wenn das Fenster zu ist.' : 'Beim ersten Mal fragt Windows nach Admin-Rechten für die Firewall.', s.on, async (on) => { if (on) { this.fw = await pf.call('firewall', false); if (!this.fw) this.fw = await pf.call('firewall', true); if (!this.fw) toast('Ohne die Firewall-Freigabe kommt vermutlich kein anderes Gerät durch.', 'warn', 8000); } c.share = await pf.call('share', on); this.draw(c.share); }),
      s.on ? [
        this.fw === false ? h('p.note', {}, 'Die Windows-Firewall lässt noch niemanden durch. ', btn('Freigeben', async () => { this.fw = await pf.call('firewall', true); this.draw(c.share); if (!this.fw) throw new Error('Windows hat die Freigabe nicht übernommen.'); })) : null,
        ip ? h('div.pair', {}, qr(url + '#pin=' + s.pin), h('div', {}, h('p', {}, 'Mit der Handykamera scannen, oder in der DeskBlick-App den HP antippen und diese PIN eingeben:'), h('p.pin', { 'aria-label': 'PIN ' + s.pin.split('').join(' ') }, s.pin.slice(0, 3), ' ', s.pin.slice(3)), h('p.dim', {}, 'Ohne App im Browser: ' + url), h('p.dim', {}, 'Die PIN gilt für ein Gerät, danach kommt eine neue.'))) : h('p.note', {}, 'Der HP ist gerade in keinem Netz. Verbinde ihn mit WLAN oder Netzwerkkabel.'),
        h('section', {}, h('h2', {}, 'Angemeldete Geräte'), h('ul.plain', {}, s.devices.length ? s.devices.map((d) => h('li', {}, h('b', {}, d.name), h('span', {}, d.active ? 'sieht gerade zu' : 'seit ' + new Date(d.since).toLocaleDateString('de-DE')), btn('Entfernen', () => pf.call('device-remove', d.id)))) : h('li.none', {}, 'Noch keins.'))),
      ] : null);
  }
}
