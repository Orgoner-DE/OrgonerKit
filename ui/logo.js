'use strict';
// Gesprühter Schriftzug GEISTER: eigene Buchstaben als Striche, werden beim Start "gesprüht". Danach bewegt sich nur noch der Geist (kostet keine Leistung).
const Logo = {
  L: [ // [x-Versatz, Drehung, Striche]
    [0, -5, ['M46 18C34 4 8 8 6 34C4 62 30 72 46 56L47 40L29 41']], [54, 4, ['M44 10L10 13L12 60L46 56', 'M12 36L36 34']], [103, -3, ['M14 10L16 60']], [126, 5, ['M45 17C32 4 8 10 12 25C16 38 45 32 44 48C42 64 16 64 6 52']], [176, -4, ['M4 14L50 9', 'M27 12L29 61']], [226, 3, ['M44 10L10 13L12 60L46 56', 'M12 36L36 34']], [275, -4, ['M11 61L10 13C34 4 48 14 42 27C38 36 24 38 12 38', 'M25 38L48 61']]],
  D: [[28, 66, 15], [76, 62, 9], [152, 64, 19], [204, 66, 12], [262, 62, 16], [322, 66, 9]],
  s(t, a, ...k) { const e = document.createElementNS('http://www.w3.org/2000/svg', t); for (const i in a) e.setAttribute(i, a[i]); e.append(...k); return e; },
  svg(uid) {
    const s = this.s, g = (cls, w, col, dy = 0) => s('g', { class: cls, fill: 'none', stroke: col, 'stroke-width': w, 'stroke-linecap': 'round', 'stroke-linejoin': 'round', transform: `translate(0 ${dy})` }, ...this.L.map(([x, r, p], i) => s('g', { transform: `translate(${x + 8} 12) rotate(${r} 28 36)` }, ...p.map((d, j) => { const e = s('path', { d, pathLength: 100, class: 'sp' }); e.style.animationDelay = i * .13 + j * .1 + 's'; return e; }))));
    const grad = s('linearGradient', { id: uid, x1: 0, y1: 0, x2: 0, y2: 80, gradientUnits: 'userSpaceOnUse' }, s('stop', { offset: '.1', 'stop-color': '#7df6ff' }), s('stop', { offset: '.5', 'stop-color': '#29e0f0' }), s('stop', { offset: '.95', 'stop-color': '#ff3da8' }));
    const drips = s('g', { class: 'dr', stroke: '#ff3da8', 'stroke-width': 4, 'stroke-linecap': 'round' }, ...this.D.map(([x, y, h], i) => { const e = s('path', { d: `M${x + 8} ${y + 6}v${h}`, pathLength: 100 }); e.style.animationDelay = 1 + i * .12 + 's'; return e; }));
    const dots = s('g', { class: 'dt', fill: '#29e0f0' }, ...[[2, 6, 2], [58, 3, 1.4], [120, 84, 2], [178, 4, 1.8], [236, 86, 1.5], [300, 5, 2.2], [336, 40, 1.6], [338, 74, 2.4], [96, 5, 1.2]].map(([cx, cy, r]) => s('circle', { cx, cy, r })));
    return s('svg', { viewBox: '-4 0 346 98', 'aria-hidden': 'true', class: 'tag' }, s('defs', {}, grad), dots, drips, g('o1', 21, '#ff3da8', 3), g('o2', 16, '#0b0f18'), g('o3', 10, `url(#${uid})`), g('o4', 2, '#ffffffcc', -2.5));
  },
  ghost() { const s = this.s; return s('svg', { viewBox: '0 0 44 50', class: 'gh', 'aria-hidden': 'true' }, s('path', { d: 'M5 45C3 20 8 4 23 4C38 4 41 21 39 44C35 48 32 40 28 44C24 49 21 41 17 45C13 49 9 42 5 45Z', fill: '#e9edf7', stroke: '#0b0f18', 'stroke-width': 3, 'stroke-linejoin': 'round' }), s('path', { d: 'M15 17l5 3M31 16l-5 4', stroke: '#0b0f18', 'stroke-width': 2.5, 'stroke-linecap': 'round' }), s('ellipse', { cx: 18, cy: 24, rx: 2.8, ry: 4, fill: '#0b0f18' }), s('ellipse', { cx: 28, cy: 24, rx: 2.8, ry: 4, fill: '#0b0f18' }), s('path', { d: 'M17 33c4 4 9 3 12-1', fill: 'none', stroke: '#ff3da8', 'stroke-width': 2.5, 'stroke-linecap': 'round' })); },
  spray(box) { box.classList.remove('go'); void box.offsetWidth; box.classList.add('go'); },
  init() {
    const b = document.querySelector('.brand'), box = document.createElement('span'); box.className = 'logo'; box.append(this.svg('lg1'), this.ghost()); const sub = document.createElement('span'); sub.className = 'sub'; sub.textContent = 'HOME CENTER · 2H4Y'; b.replaceChildren(box, sub); b.title = 'Geister // Home Center'; b.setAttribute('aria-label', 'Geister Home Center'); b.setAttribute('role', 'img'); this.spray(box); b.onclick = () => this.spray(box);
    if (matchMedia('(prefers-reduced-motion:reduce)').matches) return;
    const i = document.createElement('div'); i.className = 'intro'; const l = document.createElement('span'); l.className = 'logo go'; l.append(this.svg('lg2'), this.ghost()); i.append(l); document.body.append(i); setTimeout(() => i.remove(), 2700); // liegt nur darüber, die Kameras laden schon
  }
};
Logo.init();
