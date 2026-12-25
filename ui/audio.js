'use strict';
// Klangkette der Pads: sauber filtern -> auf vollen Pegel bringen -> Boost -> vorausschauender Limiter. Nichts uebersteuert.
const PadAudio = {
  // Hochpass 2. Ordnung (Butterworth): kleine Lautsprecher scheppern sonst bei Bass
  highpass(x, rate, hz) {
    const w = 2 * Math.PI * hz / rate, c = Math.cos(w), a = Math.sin(w) / Math.SQRT2, b0 = (1 + c) / 2 / (1 + a), b1 = -(1 + c) / (1 + a), a1 = -2 * c / (1 + a), a2 = (1 - a) / (1 + a), y = new Float32Array(x.length); let x1 = 0, x2 = 0, y1 = 0, y2 = 0;
    for (let i = 0; i < x.length; i++) { const v = b0 * x[i] + b1 * x1 + b0 * x2 - a1 * y1 - a2 * y2; x2 = x1; x1 = x[i]; y2 = y1; y1 = v; y[i] = v; } return y;
  },
  // Limiter: schaut 5 ms voraus, faehrt weich runter, laesst weich los. Garantiert nie ueber der Decke.
  limit(x, rate, ceil) {
    const n = x.length, L = Math.max(2, Math.round(rate * .005)), need = new Float32Array(n + L), out = new Float32Array(n), rel = 1 - Math.exp(-1 / (rate * .09));
    for (let i = 0; i < need.length; i++) { const a = i < n ? Math.abs(x[i]) : 0; need[i] = a > ceil ? ceil / a : 1; }
    const g = new Float32Array(n + L), q = []; let h = 0; // gleitendes Minimum ueber die naechsten L Werte
    for (let i = n + L - 1; i >= 0; i--) { while (q.length > h && need[q[q.length - 1]] >= need[i]) q.pop(); q.push(i); while (q[h] > i + L - 1) h++; g[i] = need[q[h]]; }
    let e = 1; for (let i = 0; i < g.length; i++) { e = g[i] < e ? g[i] : e + (g[i] - e) * rel; g[i] = e; } // Loslassen, bleibt immer <= Minimum
    let sum = 0; const at = i => i < 0 ? g[0] : g[i]; for (let k = -L + 1; k <= 0; k++) sum += at(k);
    for (let i = 0; i < n; i++) { if (i) sum += at(i) - at(i - L); out[i] = Math.max(-ceil, Math.min(ceil, x[i] * sum / L)); } return out;
  },
  chain(x, rate, db) {
    let y = this.highpass(x, rate, 140), p = 0; for (const v of y) p = Math.max(p, Math.abs(v)); if (p < 1e-4) return y;
    const g = Math.pow(10, db / 20) / p; for (let i = 0; i < y.length; i++) y[i] *= g;
    y = this.limit(y, rate, .891); // -1 dBFS
    const f = Math.min(y.length >> 1, Math.round(rate * .004)); for (let i = 0; i < f; i++) { y[i] *= i / f; y[y.length - 1 - i] *= i / f; } return y; // kein Knacken
  },
  mono(b) { const o = new Float32Array(b.length); for (let c = 0; c < b.numberOfChannels; c++) { const d = b.getChannelData(c); for (let i = 0; i < o.length; i++) o[i] += d[i] / b.numberOfChannels; } return o; },
  trim(x, rate) { let a = 0, e = x.length, p = 0; for (const v of x) p = Math.max(p, Math.abs(v)); const t = p * .004; while (a < e && Math.abs(x[a]) < t) a++; while (e > a && Math.abs(x[e - 1]) < t) e--; a = Math.max(0, a - (rate * .005 | 0)); return x.slice(a, Math.min(x.length, e + (rate * .05 | 0), a + rate * 60)); },
  async decode(bytes, rate) { const c = new OfflineAudioContext(1, 1, rate); return this.trim(this.mono(await c.decodeAudioData(bytes.slice(0))), rate); },
  // Eingebaute Klaenge, frisch berechnet
  synth(kind, rate) {
    const len = { klingel: 1.7, gong: 2.6, alarm: 2, troete: 1 }[kind] || 1, n = rate * len | 0, y = new Float32Array(n), S = Math.sin, P = 2 * Math.PI, saw = (f, t) => { let v = 0; for (let k = 1; k * f < rate * .42 && k < 14; k++) v += S(P * k * f * t) / k; return v; };
    for (let i = 0; i < n; i++) {
      const t = i / rate; let v = 0;
      if (kind === 'klingel') for (const [f, s] of [[880, 0], [698.5, .55]]) { const u = t - s; if (u > 0) v += (S(P * f * u) + .35 * S(P * 2 * f * u) + .15 * S(P * 3 * f * u)) * Math.exp(-u * 4) * Math.min(1, u * 300); }
      if (kind === 'gong') for (const [r, a, d] of [[1, 1, 1.4], [1.51, .6, 1.9], [2.02, .5, 2.6], [2.74, .35, 3.6], [3.76, .2, 5]]) v += a * S(P * 330 * r * t) * Math.exp(-t * d) * Math.min(1, t * 400);
      if (kind === 'alarm') { const f = 900 + 500 * (t * 2 % 1 < .5 ? 0 : 1); v = saw(f, t) * Math.min(1, (t * 4 % 1) * 60, (1 - t * 4 % 1) * 60); }
      if (kind === 'troete') v = (saw(415, t) + saw(523, t) + saw(622, t)) * Math.min(1, t * 80, (len - t) * 12);
      y[i] = v;
    } return y;
  },
  pcm16(x) { const o = new Int16Array(x.length); for (let i = 0; i < x.length; i++) { const d = (Math.random() - Math.random()) * .5; o[i] = Math.max(-32768, Math.min(32767, Math.round(x[i] * 32767 + d))); } return o; }
};

// Im Hintergrund rechnen, damit das Kamerabild beim Laden langer Samples nicht ruckelt
if (typeof document === 'undefined' && typeof self !== 'undefined') self.onmessage = e => { const { id, hi, lo, db } = e.data, a = PadAudio.chain(hi, 48000, db), b = PadAudio.pcm16(PadAudio.chain(lo, 8000, db)); self.postMessage({ id, hi: a, lo: b }, [a.buffer, b.buffer]); };
else if (typeof Worker !== 'undefined') PadAudio.render = (hi, lo, db) => { if (!PadAudio.w) { PadAudio.w = new Worker('audio.js'); PadAudio.q = new Map(); PadAudio.w.onmessage = e => { PadAudio.q.get(e.data.id)?.(e.data); PadAudio.q.delete(e.data.id); }; } return new Promise(r => { const id = PadAudio.id = (PadAudio.id || 0) + 1; PadAudio.q.set(id, r); PadAudio.w.postMessage({ id, hi, lo, db }); }); };
