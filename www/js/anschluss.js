import { h, fill, text, btn, num } from './core.js';
import { anschluss } from './lage.js';
import { mark } from './cockpit.js';
import * as pf from './platform.js';
const KIND = { hub: 'Verteiler', billboard: 'Meldung vom Verteiler: kein Bild über USB-C', video: 'Kamera oder HDMI-Eingang', stick: 'Speicher', eingabe: 'Tastatur, Maus oder Funkempfänger', ton: 'Ton', netz: 'Netzwerk', usbgrafik: 'USB-Grafik', geraet: 'Gerät' };
/** Seite "Anschluss": prueft, ob der HDMI-Bildschirm am Verteiler ein Bild bekommt. local = laeuft direkt auf dem HP. */
export class Anschluss {
  constructor(local) { this.local = local; this.mk = h('span.mk'); this.t = h('h1'); this.d = h('p.detail'); this.body = h('div'); this.el = h('section.page', { 'aria-label': 'Anschluss' }, h('div.lage', { role: 'status' }, this.mk, h('div', {}, this.t, this.d)), this.body); }
  update(s) {
    const key = JSON.stringify([s.displays, s.usb]); if (key === this.key) return; this.key = key; const v = anschluss(s.displays, s.usb); this.el.dataset.level = v.level; fill(this.mk, mark(v.level)); text(this.t, v.title); text(this.d, v.detail ?? '');
    fill(this.body,
      v.fix && this.local ? h('p', {}, btn('Bild auf diesen Bildschirm schicken', () => pf.call('ask', v.fix), 'main')) : null,
      v.steps.length ? h('section', {}, h('h2', {}, 'So bekommst du ein Bild'), h('ol.steps', {}, v.steps.map((x) => h('li', {}, x)))) : null, v.notes.map((n) => h('p.note', {}, n)),
      h('section', {}, h('h2', {}, 'Bildschirme'), h('ul.plain', {}, s.displays.length ? s.displays.map((d) => h('li', {}, h('b', {}, d.name || (d.tech === 'intern' ? 'Eingebauter Bildschirm' : 'Bildschirm ohne Namen')), h('span', {}, d.active ? d.w + ' × ' + d.h + (d.hz ? ', ' + num(d.hz) + ' Hz' : '') : 'abgeschaltet'), h('span', {}, d.tech))) : h('li.none', {}, 'Windows meldet keinen.')), s.displays.some((d) => d.tech === 'DisplayPort') ? h('p.dim', {}, 'Ein HDMI-Bildschirm am USB-C-Verteiler steht hier meistens als DisplayPort, weil das Signal erst im Verteiler zu HDMI wird.') : null),
      h('section', {}, h('h2', {}, 'Am USB angeschlossen'), h('ul.plain', {}, s.usb.length ? this.group(s.usb).map(([n, k, c, e]) => h('li' + (e ? '.err' : ''), {}, h('b', {}, n), h('span', {}, k + (c > 1 ? ', ' + c + ' Stück' : '')), h('span', {}, e ? 'Fehler ' + e : ''))) : h('li.none', {}, 'Nichts gefunden.'))),
      this.local ? h('p.btns', {}, btn('Neu prüfen', async () => { this.key = null; await pf.call('ask', 'usb'); await new Promise((r) => setTimeout(r, 1200)); }), btn('Windows-Anzeigeeinstellungen', () => pf.openUrl('ms-settings:display'))) : null);
  }
  group(l) { const m = new Map(); for (const u of l) { const k = u.name + '|' + u.kind + '|' + u.err; const o = m.get(k); if (o) o[2]++; else m.set(k, [u.name || 'Ohne Namen', KIND[u.kind] ?? 'Gerät', 1, u.err]); } const w = ['billboard', 'hub', 'video', 'usbgrafik', 'netz', 'stick', 'ton', 'eingabe', 'geraet']; return [...m.entries()].sort((a, b) => w.indexOf(a[0].split('|')[1]) - w.indexOf(b[0].split('|')[1])).map((x) => x[1]); }
}
