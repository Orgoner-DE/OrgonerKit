'use strict';
// Bewegungserkennung am PC, ohne Cloud. Vergleicht verkleinerte Bilder mit einem mitlernenden Hintergrund.
// Gemeldet wird nur, was gross genug ist, mehrere Bilder lang da ist UND sich von der Stelle bewegt.
class Motion {
  constructor(sens) { this.w = 96; this.h = 54; this.n = 96 * 54; this.sens = sens; this.reset(); }
  reset() { this.bg = null; this.noise = null; this.warm = 0; this.hold = 0; this.track = []; }
  // g: Graustufen 0..255 (Float32Array, w*h). Rueckgabe: null oder Rechteck {x,y,w,h} in 0..1
  step(g) {
    const n = this.n; if (!this.bg) { this.bg = Float32Array.from(g); this.noise = new Float32Array(n).fill(4); this.warm = 0; return null; }
    // allgemeine Helligkeitsaenderung herausrechnen (Wolke, Belichtungsautomatik)
    const s = []; for (let i = 0; i < n; i += 7) s.push(g[i] - this.bg[i]); s.sort((a, b) => a - b); const shift = s[s.length >> 1];
    const m = this.mask ??= new Uint8Array(n), T = [0, 26, 18, 12][this.sens]; let c = 0;
    for (let i = 0; i < n; i++) { const d = Math.abs(g[i] - this.bg[i] - shift); m[i] = d > Math.max(T, 3.5 * this.noise[i]) ? 1 : 0; c += m[i]; }
    const learn = this.warm < 12; this.warm++;
    if (c > n * .6) { this.bg.set(g); this.warm = 4; this.track = []; return null; } // Licht an/aus, Nachtsicht-Umschaltung
    for (let i = 0; i < n; i++) { const d = g[i] - this.bg[i] - shift, a = learn ? .3 : m[i] ? .02 : .08; this.bg[i] += shift * (m[i] ? 1 : 0) + (m[i] ? d * a : (g[i] - this.bg[i]) * a); if (!m[i] || learn) this.noise[i] += (Math.min(Math.abs(d), 40) - this.noise[i]) * .08; else this.noise[i] += .05; }
    if (learn) return null;
    const b = this.blob(m), min = n * [0, .02, .008, .003][this.sens]; if (!b || b.a < min) { this.track.push(null); if (this.track.length > 20) this.track.shift(); return null; }
    this.track.push(b); if (this.track.length > 20) this.track.shift();
    const t = this.track.filter(Boolean); if (t.length < 4 || !this.track.slice(-3).every(Boolean)) return null;
    let far = 0; for (const p of t) far = Math.max(far, Math.hypot(p.cx - b.cx, (p.cy - b.cy))); const grow = b.a / Math.min(...t.map(p => p.a));
    if (far < this.w * [0, .09, .06, .04][this.sens] && !(grow > 2.5 && b.a > min * 3 && far > 2)) return null; // wackelnder Ast, Fahne, Uhr im Bild
    return { x: b.x0 / this.w, y: b.y0 / this.h, w: (b.x1 - b.x0 + 1) / this.w, h: (b.y1 - b.y0 + 1) / this.h };
  }
  blob(m) { // groesste zusammenhaengende Flaeche, kleine Luecken werden ueberbrueckt
    const W = this.w, H = this.h, seen = new Uint8Array(this.n), q = new Int32Array(this.n); let best = null;
    for (let s = 0; s < this.n; s++) {
      if (!m[s] || seen[s]) continue; let h = 0, t = 0, a = 0, sx = 0, sy = 0, x0 = W, x1 = 0, y0 = H, y1 = 0; q[t++] = s; seen[s] = 1;
      while (h < t) { const i = q[h++], x = i % W, y = i / W | 0; a++; sx += x; sy += y; if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; for (let dy = -2; dy <= 2; dy++) for (let dx = -2; dx <= 2; dx++) { const X = x + dx, Y = y + dy; if (X < 0 || Y < 0 || X >= W || Y >= H) continue; const j = Y * W + X; if (m[j] && !seen[j]) { seen[j] = 1; q[t++] = j; } } }
      if (!best || a > best.a) best = { a, cx: sx / a, cy: sy / a, x0, x1, y0, y1 };
    } return best;
  }
}
if (typeof module !== 'undefined') module.exports = Motion;
