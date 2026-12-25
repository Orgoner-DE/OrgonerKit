'use strict';
// Waechter: Bewegungsmeldung als Option, ab Werk aus
const Guard = {
  m: { Cams: [], Events: [] }, st: new Map(), cv: null,
  async init() { this.m = await api('motion'); },
  on(id) { return this.m.Cams.includes(id); },
  active() { if (this.m.Always) return true; const n = new Date(), t = String(n.getHours()).padStart(2, '0') + ':' + String(n.getMinutes()).padStart(2, '0'), { From: a, To: b } = this.m; return a <= b ? t >= a && t < b : t >= a || t < b; },
  attach(c, p, t) {
    if (!p) return; if (!this.on(c.Id)) { p.watch = null; this.mark(t, null); t.eye?.remove(); t.eye = null; return; }
    if (!t.eye) { t.eye = el('span', { className: 'eye' }, 'Wächter'); t.el.querySelector('.hud b').after(t.eye); }
    if (p.watch) return; const s = { det: new Motion(this.m.Sens), last: 0, w: 0 };
    p.watch = q => { const now = Date.now(); if (now - s.last < 230) return; s.last = now; if (q.cv.width !== s.w) { s.w = q.cv.width; s.det.reset(); } if (s.det.sens !== this.m.Sens) s.det = new Motion(this.m.Sens); if (!this.active()) return; const b = s.det.step(this.gray(q.cv)); this.mark(t, b, q.cv); if (b && now - (s.sent || 0) > 5000) { s.sent = now; this.fire(c, q); } };
  },
  gray(cv) { const k = this.cv ??= Object.assign(document.createElement('canvas'), { width: 96, height: 54 }), x = this.x ??= k.getContext('2d', { willReadFrequently: true }); x.imageSmoothingQuality = 'medium'; x.drawImage(cv, 0, 0, 96, 54); const d = x.getImageData(0, 0, 96, 54).data, g = new Float32Array(96 * 54); for (let i = 0; i < g.length; i++) g[i] = .3 * d[i * 4] + .59 * d[i * 4 + 1] + .11 * d[i * 4 + 2]; return g; },
  mark(t, b, cv) {
    if (!b) { if (t.mb && Date.now() - t.mt > 700) { t.mb.remove(); t.mb = null; } return; } t.mt = Date.now(); if (!t.mb) t.el.append(t.mb = el('div', { className: 'mbox' }));
    const W = t.el.clientWidth, H = t.el.clientHeight, k = Math.min(W / cv.width, H / cv.height), w = cv.width * k, h = cv.height * k; Object.assign(t.mb.style, { left: (W - w) / 2 + b.x * w + 'px', top: (H - h) / 2 + b.y * h + 'px', width: b.w * w + 'px', height: b.h * h + 'px' });
  },
  async fire(c, p) { try { const j = this.m.Snap ? await new Promise(r => p.cv.toBlob(r, 'image/jpeg', .92)) : new Blob(['-']), r = await api('motion/event?id=' + c.Id, 0, j); if (r.fresh) { this.m = await api('motion'); if (this.m.Sound) this.beep(); if (tab === 'guard') this.draw(); } } catch { } },
  async beep() { const a = this.ac ??= new AudioContext(), y = PadAudio.chain(PadAudio.synth('klingel', 48000), 48000, 3), b = a.createBuffer(1, y.length, 48000); await a.resume(); b.copyToChannel(y, 0); const s = a.createBufferSource(); s.buffer = b; s.connect(a.destination); s.start(); },
  draw() {
    const m = this.m, set = run(async d => { this.m = await api('motion/set', d); this.draw(); sync(); }), sw = (k, t, h) => el('label', { className: 'row' }, el('div', {}, t, el('div', { className: 'mut' }, h)), el('input', { type: 'checkbox', checked: m[k], onchange: e => set({ [k]: e.target.checked }) }));
    const sens = sel(String(m.Sens), { 1: 'Niedrig – nur Großes und Nahes', 2: 'Mittel', 3: 'Hoch – auch weit weg' }); sens.style.width = '270px'; sens.onchange = () => set({ Sens: +sens.value });
    const tm = k => el('input', { type: 'time', value: m[k], onchange: e => set({ [k]: e.target.value }) }), time = sel(m.Always ? '1' : '0', { 1: 'Rund um die Uhr', 0: 'Nur zu bestimmten Zeiten' }); time.style.width = '230px'; time.onchange = () => set({ Always: time.value === '1' });
    const on = S.cams.some(c => this.on(c.Id)), w = el('div', { className: 'wrap' }, el('div', { className: 'head' }, el('h1', {}, 'Wächter'), el('button', { className: 'btn', onclick: run(() => api('motion/test')) }, 'Meldung testen')), el('p', { className: 'mut', style: 'margin:0' }, 'Meldet sich, wenn sich vor der Kamera etwas bewegt. Rauschen, Lichtwechsel und wackelnde Äste werden herausgefiltert. Ob es ein Mensch, ein Tier oder ein Auto ist, erkennt der Wächter nicht. Alles läuft auf deinem PC.'));
    if (!S.cams.length) w.append(el('p', {}, 'Füge zuerst eine Kamera hinzu.')); for (const c of S.cams) w.append(el('label', { className: 'row' }, el('div', {}, c.Name, el('div', { className: 'mut' }, this.on(c.Id) ? 'Wird überwacht' : 'Aus')), el('input', { type: 'checkbox', checked: this.on(c.Id), onchange: e => set({ cam: c.Id, on: e.target.checked }) })));
    if (on) {
      w.append(el('div', { className: 'row' }, el('div', {}, 'Empfindlichkeit'), sens), el('div', { className: 'row' }, el('div', {}, 'Wann'), time, ...(m.Always ? [] : [tm('From'), 'bis', tm('To')])), sw('Notify', 'Windows-Meldung', 'Höchstens eine pro Minute und Kamera. Klick öffnet die Kamera.'), sw('Snap', 'Foto speichern', 'Landet im Foto-Ordner.'), sw('Rec', 'Aufnahme starten', 'Läuft bis 20 Sekunden nach der letzten Bewegung.'), sw('Sound', 'Klingelton am PC', 'Zusätzlich zur Meldung.'));
      if (!S.settings.Tray) w.append(el('div', { className: 'row' }, el('div', {}, 'Bei geschlossenem Fenster weiter wachen', el('div', { className: 'mut' }, 'Sonst stoppt der Wächter, sobald du das Programm schließt.')), el('button', { className: 'btn', onclick: run(async () => { await api('settings', { Tray: true }); S.settings.Tray = true; this.draw(); }) }, 'Einschalten')));
      w.append(el('p', { className: 'mut', style: 'margin:0' }, 'Solange der Wächter an ist, geht der PC nicht von selbst in den Ruhezustand.'));
    }
    if (m.Events.length) w.append(el('div', { className: 'head' }, el('h2', { style: 'margin-right:auto' }, 'Letzte Bewegungen'), el('button', { className: 'btn', onclick: () => set({ clear: true }) }, 'Liste leeren')), el('div', { className: 'evs' }, m.Events.slice(0, 24).map(e => el('button', { className: 'ev', onclick: () => focusCam(e.Cam) }, ...(e.File ? [el('img', { src: '/shot?f=' + encodeURIComponent(e.File), alt: '', loading: 'lazy' })] : []), el('b', { style: e.File ? '' : 'margin-top:8px' }, e.Name), el('span', { className: 'mut' }, new Date(e.T).toLocaleString('de-DE', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' }) + ' Uhr')))));
    $('#guard').replaceChildren(w);
  }
};
window.Guard = Guard;
window.focusCam = id => { if (S.cams.some(c => c.Id === id)) { focus = id; go('live'); } };
