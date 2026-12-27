// SPDX-License-Identifier: AGPL-3.0-only
// Liest G-Code (Bambu Studio, OrcaSlicer, PrusaSlicer) in Zeichenlisten fuer die Vorschau.
self.onmessage = ({ data }) => { try { const r = parse(data); self.postMessage(r, r.transfer); } catch (e) { self.postMessage({ error: String(e?.message ?? e) }); } };
class Grow { constructor(T, n) { this.T = T; this.a = new T(n); this.n = 0; } push(v) { if (this.n === this.a.length) { const b = new this.T(this.a.length * 2); b.set(this.a); this.a = b; } this.a[this.n++] = v; } done() { return this.a.slice(0, this.n); } }
function parse(buf) {
  const pos = new Grow(Float32Array, 6 << 16), role = new Grow(Uint8Array, 1 << 16), tool = new Grow(Uint8Array, 1 << 16), wid = new Grow(Uint8Array, 1 << 16), hei = new Grow(Uint8Array, 1 << 16), spd = new Grow(Uint16Array, 1 << 16), fan = new Grow(Uint8Array, 1 << 16), tmp = new Grow(Uint16Array, 1 << 16), lin = new Grow(Uint32Array, 1 << 16);
  const trav = new Grow(Float32Array, 6 << 14), lineAt = new Grow(Uint32Array, 1 << 17);
  const layerStart = [], travStart = [], layerZ = [], layerLine = [], layerTime = [], roles = ['Custom'], roleLen = [0], tools = new Set(), dec = new TextDecoder();
  let x = 0, y = 0, z = 0, e = 0, f = 1500, absXYZ = true, absE = true, cur = 0, w = 42, ht = 20, tl = 0, fn = 0, te = 0, lh = 0.2, meta = {}, layers = null, tm = 0;
  const N = buf.length; let i = 0, ln = 0; const lo = [1e9, 1e9, 1e9], hi = [-1e9, -1e9, -1e9]; let maxE = 0;
  const roleId = (n) => { let k = roles.indexOf(n); if (k < 0) { k = roles.length; roles.push(n); roleLen.push(0); } return k; };
  const newLayer = () => { if (layerStart.length) layerTime[layerStart.length - 1] = tm; tm = 0; layerStart.push(role.n); travStart.push(trav.n / 6); layerZ.push(z); layerLine.push(ln); };
  const seg = (x0, y0, z0, x1, y1, z1, len) => {
    pos.push(x0); pos.push(y0); pos.push(z0); pos.push(x1); pos.push(y1); pos.push(z1); role.push(cur); tool.push(tl); wid.push(w); hei.push(ht); spd.push(Math.min(65535, Math.round(f / 60))); fan.push(fn); tmp.push(te); lin.push(ln); roleLen[cur] += len;
    if (layerStart.length) for (const [p, q, r] of [[x0, y0, z0], [x1, y1, z1]]) { if (p < lo[0]) lo[0] = p; if (q < lo[1]) lo[1] = q; if (r < lo[2]) lo[2] = r; if (p > hi[0]) hi[0] = p; if (q > hi[1]) hi[1] = q; if (r > hi[2]) hi[2] = r; }
  };
  const numAt = (p, end) => { let s = 1, v = 0, d = 0, c = buf[p]; if (c === 45) { s = -1; c = buf[++p]; } else if (c === 43) c = buf[++p]; while (p < end) { if (c === 46 && !d) d = 1; else if (c >= 48 && c <= 57) { if (d) { d /= 10; v += (c - 48) * d; } else v = v * 10 + c - 48; } else break; c = buf[++p]; } return s * v; };
  while (i < N) {
    let end = buf.indexOf(10, i); if (end < 0) end = N; lineAt.push(i); ln++;
    let p = i; while (p < end && (buf[p] === 32 || buf[p] === 9)) p++;
    const c0 = buf[p];
    if (c0 === 59) { // Kommentar
      if (end - p < 400) {
        const s = dec.decode(buf.subarray(p + 1, buf[end - 1] === 13 ? end - 1 : end)).trim(); let m;
        if (s === 'CHANGE_LAYER' || s === 'LAYER_CHANGE') newLayer();
        else if ((m = /^(?:FEATURE|TYPE):\s*(.+)$/.exec(s))) cur = roleId(m[1]);
        else if ((m = /^(?:Z_HEIGHT|Z):\s*([\d.]+)$/.exec(s))) { if (layerZ.length) layerZ[layerZ.length - 1] = +m[1]; }
        else if ((m = /^(?:LINE_WIDTH|WIDTH):\s*([\d.]+)$/.exec(s))) w = Math.max(1, Math.min(255, Math.round(+m[1] * 100)));
        else if ((m = /^(?:LAYER_HEIGHT|HEIGHT):\s*([\d.]+)$/.exec(s))) { lh = +m[1]; ht = Math.max(1, Math.min(255, Math.round(lh * 100))); }
        else if ((m = /^([\w ;:\-/()\[\]]+?)\s*[:=]\s*(.*)$/.exec(s)) && (ln < 90 || N - i < 120000)) for (const part of s.split(';')) { const k = /^\s*([^:=]+?)\s*[:=]\s*(.*?)\s*$/.exec(part); if (k && !(k[1] in meta)) meta[k[1]] = k[2]; }
      }
    } else if (c0 === 71 || c0 === 77 || c0 === 84) {
      let q = p + 1, code = 0; const cs = q; while (q < end && buf[q] >= 48 && buf[q] <= 57) code = code * 10 + buf[q++] - 48; const sub = buf[q] === 46; const has = q > cs;
      let X = NaN, Y = NaN, Z = NaN, E = NaN, F = NaN, I = 0, J = 0, S = NaN, P = NaN, ij = false;
      if (has && !sub && (c0 === 77 ? code === 106 || code === 107 || code === 104 || code === 109 || code === 82 || code === 83 : c0 === 71)) while (q < end) { const c = buf[q++]; if (c === 59) break; if (c < 65 || c > 90) continue; const v = numAt(q, end); switch (c) { case 88: X = v; break; case 89: Y = v; break; case 90: Z = v; break; case 69: E = v; break; case 70: F = v; break; case 73: I = v; ij = true; break; case 74: J = v; ij = true; break; case 83: S = v; break; case 80: P = v; break; } }
      if (has && !sub && c0 === 71) {
        if (code <= 3) {
          if (F === F) f = F; const nx = X === X ? (absXYZ ? X : x + X) : x, ny = Y === Y ? (absXYZ ? Y : y + Y) : y, nz = Z === Z ? (absXYZ ? Z : z + Z) : z, de = E === E ? (absE ? E - e : E) : 0; if (E === E) e = absE ? E : e + E;
          const dx = nx - x, dy = ny - y, d = Math.hypot(dx, dy); let len = d;
          if (code >= 2 && ij) {
            const cx = x + I, cy = y + J, r = Math.hypot(I, J); let a0 = Math.atan2(y - cy, x - cx), a1 = Math.atan2(ny - cy, nx - cx), da = a1 - a0; if (code === 3) { if (da <= 1e-9) da += 2 * Math.PI; } else if (da >= -1e-9) da -= 2 * Math.PI;
            len = Math.abs(da) * r; const n = Math.max(1, Math.min(180, Math.ceil(Math.abs(da) / Math.max(0.05, 2 * Math.acos(Math.max(0, 1 - 0.03 / Math.max(r, 0.031)))))));
            let px = x, py = y; if (de > 0) for (let k = 1; k <= n; k++) { const a = a0 + (da * k) / n, qx = k === n ? nx : cx + r * Math.cos(a), qy = k === n ? ny : cy + r * Math.sin(a), qz = z + ((nz - z) * k) / n; seg(px, py, z + ((nz - z) * (k - 1)) / n, qx, qy, qz, len / n); px = qx; py = qy; }
          } else if (de > 0 && d > 1e-4) seg(x, y, z, nx, ny, nz, d);
          if (de > 0) { maxE += de; if (len > 1e-4) tools.add(tl); } else if ((d > 1e-3 || nz !== z) && layerStart.length) { trav.push(x); trav.push(y); trav.push(z); trav.push(nx); trav.push(ny); trav.push(nz); }
          if (f > 0) tm += (Math.max(len, Math.abs(nz - z)) / f) * 60; x = nx; y = ny; z = nz;
        } else if (code === 90) absXYZ = true; else if (code === 91) absXYZ = false; else if (code === 92 && E === E) e = E;
      } else if (has && c0 === 77) { if (code === 82) absE = true; else if (code === 83) absE = false; else if (code === 106 && !(P === P && P !== 1)) fn = S === S ? Math.round((Math.min(255, S) / 255) * 100) : 100; else if (code === 107) fn = 0; else if ((code === 104 || code === 109) && S === S && S > 0) te = S; }
      else if (has && c0 === 84 && code < 16) tl = code;
    }
    i = end + 1;
  }
  if (!layerStart.length) { layerStart.push(0); travStart.push(0); layerZ.push(0); layerLine.push(0); }
  layerTime[layerStart.length - 1] = tm;
  const pre = layerStart[0]; layerStart[0] = 0; layerStart.push(role.n); travStart.push(trav.n / 6);
  const r = { positions: pos.done(), role: role.done(), tool: tool.done(), width: wid.done(), height: hei.done(), speed: spd.done(), fan: fan.done(), temp: tmp.done(), line: lin.done(), travels: trav.done(), layerStart: Uint32Array.from(layerStart), travStart: Uint32Array.from(travStart), layerZ: Float32Array.from(layerZ), layerLine: Uint32Array.from(layerLine), layerTime: Float32Array.from(layerTime), lineAt: lineAt.done(), roles, roleLen, tools: [...tools].sort((a, b) => a - b), preamble: pre, count: role.n, bounds: role.n ? { lo, hi } : null, meta, filamentMm: maxE };
  r.transfer = Object.values(r).filter((v) => ArrayBuffer.isView(v)).map((v) => v.buffer); return r;
}
