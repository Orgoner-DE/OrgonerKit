'use strict';
// Gesprühter Schriftzug: eigene Buchstaben als Striche, werden beim Start "gesprüht". Danach bewegt sich nur noch der Geist (kostet keine Leistung).
const Logo = {
  G: { // Buchstabe: [Breite, Striche]
    I: [24, ['M12 10L13 60']], S: [50, ['M43 17C30 4 6 10 10 25C14 38 43 32 42 48C40 62 14 64 4 52']], E: [46, ['M41 10L8 13L10 60L43 56', 'M10 36L33 34']], W: [66, ['M5 11L17 60L31 28L45 60L59 11']], O: [54, ['M27 10C6 10 2 60 26 61C52 62 50 10 27 10']], H: [50, ['M9 11L10 61', 'M41 9L42 60', 'M10 37L41 34']],
    R: [50, ['M10 61L9 13C33 4 47 14 41 27C37 36 23 38 11 38', 'M24 38L46 61']], N: [52, ['M9 61L8 12L43 59L43 10']], U: [50, ['M8 11C6 40 8 61 25 61C43 61 43 40 42 10']], ' ': [22, []] },
  T: ['ISSE WO', 'IHR NUSS IS'], ROT: [-5, 4, -3, 5, -4, 3],
  // Zeilen setzen: [x, y, Drehung, Striche], jede Zeile mittig
  get L() { if (this._l) return this._l; const w = this.T.map(t => [...t].reduce((n, c) => n + this.G[c][0] + 3, 0)), W = this.W = Math.max(...w), r = []; this.T.forEach((t, j) => { let x = (W - w[j]) / 2; [...t].forEach((c, i) => { const [b, p] = this.G[c]; if (p.length) r.push([x, j * 78, this.ROT[(i + j) % 6], p, b]); x += b + 3; }); }); return this._l = r; },
  D: [[24, 144, 12], [98, 142, 18], [176, 143, 10], [262, 144, 16], [352, 142, 11], [430, 143, 17]],
  s(t, a, ...k) { const e = document.createElementNS('http://www.w3.org/2000/svg', t); for (const i in a) e.setAttribute(i, a[i]); e.append(...k); return e; },
  svg(uid) {
    const s = this.s, L0 = this.L, g = (cls, w, col, dy = 0) => s('g', { class: cls, fill: 'none', stroke: col, 'stroke-width': w, 'stroke-linecap': 'round', 'stroke-linejoin': 'round', transform: `translate(0 ${dy})` }, ...this.L.map(([x, y, r, p, b], i) => s('g', { transform: `translate(${x + 8} ${y + 12}) rotate(${r} ${b / 2} 36)` }, ...p.map((d, j) => { const e = s('path', { d, pathLength: 100, class: 'sp' }); e.style.animationDelay = i * .065 + j * .06 + 's'; return e; }))));
    const grad = s('linearGradient', { id: uid, x1: 0, y1: 0, x2: 0, y2: 78, gradientUnits: 'userSpaceOnUse' }, s('stop', { offset: '.1', 'stop-color': '#7df6ff' }), s('stop', { offset: '.5', 'stop-color': '#29e0f0' }), s('stop', { offset: '.95', 'stop-color': '#ff3da8' }));
    const drips = s('g', { class: 'dr', stroke: '#ff3da8', 'stroke-width': 4, 'stroke-linecap': 'round' }, ...this.D.map(([x, y, h], i) => { const e = s('path', { d: `M${x + 8} ${y + 6}v${h}`, pathLength: 100 }); e.style.animationDelay = 1 + i * .12 + 's'; return e; }));
    const dots = s('g', { class: 'dt', fill: '#29e0f0' }, ...[[4, 10, 2.4], [70, 6, 1.8], [420, 20, 3], [446, 52, 2], [20, 60, 2.6], [250, 4, 2], [150, 162, 2.2], [330, 164, 2.6], [462, 130, 2.4]].map(([cx, cy, r]) => s('circle', { cx, cy, r })));
    return s('svg', { viewBox: `-4 0 ${this.W + 24} 172`, 'aria-hidden': 'true', class: 'tag' }, s('defs', {}, grad), dots, drips, g('o1', 21, '#ff3da8', 3), g('o2', 16, '#0b0f18'), g('o3', 10, `url(#${uid})`), g('o4', 2, '#ffffffcc', -2.5));
  },
  ghost() { const s = this.s; return s('svg', { viewBox: '0 0 47 56', class: 'gh', 'aria-hidden': 'true' }, s('path', { d: 'M5 45C3 20 8 4 23 4C38 4 41 21 39 44C35 48 32 40 28 44C24 49 21 41 17 45C13 49 9 42 5 45Z', fill: '#e9edf7', stroke: '#0b0f18', 'stroke-width': 3, 'stroke-linejoin': 'round' }), s('path', { d: 'M15 17l5 3M31 16l-5 4', stroke: '#0b0f18', 'stroke-width': 2.5, 'stroke-linecap': 'round' }), s('ellipse', { cx: 18, cy: 24, rx: 2.8, ry: 4, fill: '#0b0f18' }), s('ellipse', { cx: 28, cy: 24, rx: 2.8, ry: 4, fill: '#0b0f18' }), s('path', { d: 'M17 32c4 3 8 2 11-1', fill: 'none', stroke: '#ff3da8', 'stroke-width': 2.5, 'stroke-linecap': 'round' }), s('path', { d: 'M27 40C27 49 33 53 35 54C37 53 43 49 43 40Z', fill: '#c98a45', stroke: '#0b0f18', 'stroke-width': 2, 'stroke-linejoin': 'round' }), s('path', { d: 'M25 40C25 33 45 33 45 40ZM35 35V31', fill: '#7a4a22', stroke: '#0b0f18', 'stroke-width': 2, 'stroke-linejoin': 'round', 'stroke-linecap': 'round' })); },
  spray(box) { box.classList.remove('go'); void box.offsetWidth; box.classList.add('go'); },
  init() {
    const b = document.querySelector('.brand'), box = document.createElement('span'); box.className = 'logo'; box.append(this.svg('lg1'), this.ghost()); const sub = document.createElement('span'); sub.className = 'sub'; sub.textContent = 'HOME CENTER · 2H4Y'; b.replaceChildren(box, sub); b.title = 'Isse wo ihr Nuss is // Home Center'; b.setAttribute('aria-label', 'Isse wo ihr Nuss is, Home Center'); b.setAttribute('role', 'img'); this.spray(box); b.onclick = () => this.spray(box);
    if (matchMedia('(prefers-reduced-motion:reduce)').matches) return;
    const i = document.createElement('div'); i.className = 'intro'; const l = document.createElement('span'); l.className = 'logo go'; l.append(this.svg('lg2'), this.ghost()); i.append(l); document.body.append(i); setTimeout(() => i.remove(), 2700); // liegt nur darüber, die Kameras laden schon
  }
};
Logo.init();
