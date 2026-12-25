'use strict';
// Spezial-Menue: Echtzeitfilter und die Regler in der Kamera
const Spec = {
  all: {}, cam: null, err: '',
  P: { 'Original': {}, 'Nacht klar': { auto: true, gam: 18, den: 80, loc: 30, sha: 10, sat: -15 }, 'Nebel und Regen': { auto: true, loc: 45, con: 8, den: 45, sat: 10 }, 'Gegenlicht': { gam: 30, loc: 55, con: -8 }, 'Details scharf': { sha: 45, loc: 30, con: 8, auto: true, den: 35 }, 'Nachtsicht': { pal: 2, auto: true, den: 60, gam: 20 }, 'Wärmebild-Look': { pal: 3, auto: true, den: 40 }, 'Kanten': { pal: 5, den: 50 }, 'Bewegung': { pal: 6, auto: true, den: 30 } },
  R: [['bri', 'Helligkeit', -100, 100], ['con', 'Kontrast', -100, 100], ['gam', 'Dunkles aufhellen', -100, 100], ['sat', 'Farbe', -100, 100], ['loc', 'Zeichnung in Licht und Schatten', 0, 100], ['sha', 'Schärfe', 0, 100], ['den', 'Rauschen entfernen', 0, 100]],
  PAL: ['Normal', 'Schwarzweiß', 'Nachtsicht grün', 'Wärmebild-Look', 'Invertiert', 'Kanten', 'Bewegung hervorheben'],
  L: { IrCutFilter: 'Tag/Nacht', Brightness: 'Helligkeit', Contrast: 'Kontrast', ColorSaturation: 'Farbe', Sharpness: 'Schärfe', WideDynamicRange: 'Gegenlicht-Ausgleich (WDR)', BacklightCompensation: 'Gegenlicht-Korrektur', brightness: 'Helligkeit', contrast: 'Kontrast', saturation: 'Farbe', sharpness: 'Schärfe', infrared: 'Infrarotlicht', 'aux:tt:IRLamp': 'Infrarotlicht' },
  O: { IrCutFilter: { AUTO: 'Automatik', ON: 'Tag: Farbe', OFF: 'Nacht: Infrarot sehen' }, x: { ON: 'An', OFF: 'Aus', On: 'An', Off: 'Aus', Auto: 'Automatik', AUTO: 'Automatik', auto: 'Automatik', open: 'An', close: 'Aus', 2: 'Automatik', 1: 'An', 0: 'Aus' } },
  async init() { this.all = await api('fx') || {}; },
  f(id) { return this.all[id] = { ...FX.DEF, ...this.all[id] }; },
  attach(c, p, t) {
    const f = this.f(c.Id); if (!f.on || !p) { if (p) p.fx = null; if (t.fxcv) { t.fxcv.remove(); t.fxcv = null; t.fx = null; } return; }
    if (!t.fx) { try { const cv = el('canvas', { className: 'fx' }); t.fx = new FX(cv); t.fxcv = cv; cv.hidden = true; t.cv.after(cv); t.app(); } catch (e) { f.on = false; this.err = e.message; toast(e.message, true); return; } }
    if (!p.fx) p.fx = (img, w, h) => { try { t.fx.draw(img, w, h, this.f(c.Id)); t.fxcv.hidden = !!this.cmp; } catch (e) { p.fx = null; t.fxcv.hidden = true; toast('Filter gestoppt: ' + e.message, true); } };
  },
  open(c) { this.cam = c; focus = c.Id; $('#spec').hidden = false; document.body.classList.add('withspec'); go('live'); this.draw(); this.ctl(); },
  close() { this.cam = null; this.cmp = false; $('#spec').hidden = true; document.body.classList.remove('withspec'); },
  save() { const id = this.cam.Id; clearTimeout(this.st); this.st = setTimeout(() => api('fx/set', { id, f: this.all[id] }).catch(e => toast(e.message, true)), 400); const t = tiles.get(id); if (t) this.attach(this.cam, players.get(id), t); },
  put(d) { const f = this.f(this.cam.Id); Object.assign(f, d); f.on = Object.keys(FX.DEF).some(k => k !== 'on' && f[k] !== FX.DEF[k]); this.save(); },
  draw() {
    const c = this.cam, f = this.f(c.Id), same = p => Object.keys(FX.DEF).every(k => k === 'on' || f[k] === ({ ...FX.DEF, ...p })[k]), chips = el('div', { className: 'chips' }), mark = () => [...chips.children].forEach(b => b.classList.toggle('on', same(this.P[b.textContent])));
    chips.append(...Object.keys(this.P).map(n => el('button', { className: 'btn', onclick: () => { this.put({ ...FX.DEF, ...this.P[n] }); this.draw(); } }, n))); mark();
    const pal = sel(String(f.pal), Object.fromEntries(this.PAL.map((n, i) => [i, n]))); pal.onchange = () => { this.put({ pal: +pal.value }); mark(); }; const hold = v => { this.cmp = v; const t = tiles.get(c.Id); if (t?.fxcv) t.fxcv.hidden = v; };
    this.box ??= el('div', { style: 'display:flex;flex-direction:column;gap:12px' });
    $('#spec').replaceChildren(el('div', { className: 'head' }, el('h2', {}, 'Spezial: ' + c.Name), el('button', { className: 'btn', onclick: () => { this.close(); } }, 'Zu')), chips,
      el('label', { className: 'sl' }, el('span', {}, 'Darstellung'), el('span'), el('span', { style: 'grid-column:1/3' }, pal)), el('label', { className: 'ck' }, el('input', { type: 'checkbox', checked: f.auto, onchange: e => { this.put({ auto: e.target.checked }); mark(); } }), 'Kontrast automatisch strecken'),
      ...this.R.map(([k, n, a, b]) => { const o = el('output', {}, String(f[k])); return el('label', { className: 'sl', ondblclick: () => { this.put({ [k]: 0 }); this.draw(); } }, el('span', {}, n), o, el('input', { type: 'range', min: a, max: b, value: f[k], oninput: e => { o.textContent = e.target.value; this.put({ [k]: +e.target.value }); mark(); } })); }),
      el('button', { className: 'btn', onpointerdown: () => hold(true), onpointerup: () => hold(false), onpointerleave: () => this.cmp && hold(false) }, 'Gedrückt halten: Original'), el('p', { className: 'mut', style: 'margin:0' }, 'Die Filter ändern nur die Anzeige und Fotos. Aufnahmen bleiben im Original.' + (FX.soft ? ' Dein PC rechnet ohne Grafiktreiber, darum läuft das Filterbild kleiner und langsamer.' : '')), el('h3', {}, 'In der Kamera'), this.box);
  },
  async ctl() {
    const c = this.cam, b = this.box; b.replaceChildren(el('span', { className: 'mut' }, 'Frage die Kamera ab …')); let r; try { r = await api('ctl', { id: c.Id }); } catch (e) { if (this.cam === c) b.replaceChildren(el('span', { className: 'mut' }, e.message), el('button', { className: 'btn', onclick: () => this.ctl() }, 'Erneut')); return; } if (this.cam !== c) return;
    const set = run(async (key, val) => { try { await api('ctl/set', { id: c.Id, key, val: String(val) }); back.hidden = false; } catch (e) { this.ctl(); throw e; } }), back = el('button', { className: 'btn', hidden: !r.saved, onclick: run(async () => { await api('ctl/restore', { id: c.Id }); toast('Kamera steht wieder auf den ursprünglichen Werten'); this.ctl(); }) }, 'Kamera auf ursprüngliche Werte'), lab = k => this.L[k] || k.replace(/^aux:(tt:)?/, ''), opt = (k, v) => this.O[k]?.[v] || this.O.x[v.split('|').pop()] || v.split('|').pop();
    if (!r.controls.length) { b.replaceChildren(el('span', { className: 'mut' }, r.note)); return; }
    b.replaceChildren(...r.controls.map(k => {
      if (k.Type === 'range') { const o = el('output', {}, k.Value), st = k.Max - k.Min > 10 ? 1 : (k.Max - k.Min) / 50; return el('label', { className: 'sl' }, el('span', {}, lab(k.Key)), o, el('input', { type: 'range', min: k.Min, max: k.Max, step: st, value: k.Value, oninput: e => o.textContent = e.target.value, onchange: e => set(k.Key, e.target.value) })); }
      if (k.Type === 'button') return el('div', { className: 'sl' }, el('span', {}, lab(k.Key)), el('span'), el('div', { className: 'chips', style: 'grid-column:1/3' }, k.Opts.map(v => el('button', { className: 'btn', onclick: () => set(k.Key, v) }, opt(k.Key, v)))));
      const s = sel(k.Value, Object.fromEntries(k.Opts.map(v => [v, opt(k.Key, v)]))); s.onchange = () => set(k.Key, s.value); return el('label', { className: 'sl' }, el('span', {}, lab(k.Key)), el('span'), el('span', { style: 'grid-column:1/3' }, s));
    }), el('p', { className: 'mut', style: 'margin:0' }, 'Diese Regler verstellen die Kamera selbst. Die Werte von vorher sind gesichert.'), back);
  }
};
window.Spec = Spec;
