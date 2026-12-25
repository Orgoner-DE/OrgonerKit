// node test/motion.test.js  -> pruefen, was meldet und was nicht
const M = require('../ui/motion.js'), W = 96, H = 54; let seed = 1; const R = () => (seed = seed * 16807 % 2147483647) / 2147483647, N = s => (R() + R() + R() - 1.5) * s;
const base = Array.from({ length: W * H }, (_, i) => 90 + 50 * Math.sin(i % W / 9) + 30 * Math.cos((i / W | 0) / 5));
const scene = (f, { noise = 6, light = 0 } = {}) => t => { const g = new Float32Array(W * H); for (let i = 0; i < g.length; i++) g[i] = base[i] + N(noise) + (typeof light === 'function' ? light(t) : light); f && f(g, t); return g.map(v => Math.max(0, Math.min(255, v))); };
const rect = (g, x, y, w, h, v) => { for (let j = Math.max(0, y | 0); j < Math.min(H, y + h); j++) for (let i = Math.max(0, x | 0); i < Math.min(W, x + w); i++) g[j * W + i] = v; };
const run = (fn, sens, n = 120) => { const m = new M(sens); let hits = 0, first = -1; for (let t = 0; t < n; t++) if (m.step(fn(t))) { hits++; if (first < 0) first = t; } return { hits, first }; };
const C = [ // name, szene, erwartet fuer [niedrig, mittel, hoch]; null = egal
  ['Person geht nah durchs Bild', scene((g, t) => t > 40 && rect(g, (t - 40) * 2.5, 18, 8, 26, 30)), [1, 1, 1]],
  ['Person weiter weg', scene((g, t) => t > 40 && rect(g, (t - 40) * 1.4, 22, 4, 13, 25)), [null, 1, 1]],
  ['Person kommt auf Kamera zu', scene((g, t) => { if (t > 40) { const k = Math.min(1, (t - 40) / 30); rect(g, 48 - 8 * k, 20 - 6 * k, 5 + 14 * k, 12 + 26 * k, 25); } }), [null, 1, 1]],
  ['leeres Bild, Rauschen', scene(), [0, 0, 0]], ['Nacht, starkes Rauschen', scene(null, { noise: 26 }), [0, 0, 0]],
  ['Wolke zieht (Helligkeit langsam)', scene(null, { light: t => 40 * Math.sin(t / 15) }), [0, 0, 0]], ['Licht geht an', scene(null, { light: t => t > 60 ? 70 : 0 }), [0, 0, 0]],
  ['Uhr im Bild laeuft', scene((g, t) => rect(g, 2 + t % 3 * 2, 1, 5, 3, t % 2 ? 250 : 20)), [0, 0, 0]], ['Ast wackelt', scene((g, t) => rect(g, 70 + 1.5 * Math.sin(t * 1.3), 5, 6, 12, 40)), [0, 0, 0]],
  ['Falter (sehr klein)', scene((g, t) => t > 40 && rect(g, (t - 40) * 3 % W, 20 + 5 * Math.sin(t), 2, 2, 240)), [0, 0, null]],
]; let bad = 0; for (const [n, f, e] of C) for (let s = 1; s <= 3; s++) { const r = run(f, s), ok = e[s - 1] === null || !!r.hits === !!e[s - 1]; if (!ok) bad++; console.log(ok ? 'ok    ' : 'FEHLER', n, '| Stufe', s, '|', r.hits, 'Treffer', r.first >= 0 ? 'ab Bild ' + r.first : ''); } process.exit(bad ? 1 : 0);
