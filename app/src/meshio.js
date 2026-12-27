// SPDX-License-Identifier: AGPL-3.0-only
// Modelle lesen: STL, OBJ, 3MF (auch Bambu-/Orca-Projekte) und STEP. Ergebnis: Dreiecksliste (9 Zahlen je Dreieck, mm).
import { unzipSync, strFromU8, zipSync, strToU8 } from 'fflate';

export async function readModel(file) {
  const buf = new Uint8Array(await file.arrayBuffer()), name = file.name.replace(/\.[^.]*$/, ''), ext = /\.([^.]*)$/.exec(file.name)?.[1].toLowerCase();
  if (ext === 'stl') return [{ name, positions: stl(buf) }];
  if (ext === 'obj') return [{ name, positions: obj(new TextDecoder().decode(buf)) }];
  if (ext === '3mf') return threeMf(buf, name);
  if (ext === 'step' || ext === 'stp') return step(buf, name);
  throw new Error('Format „.' + ext + '“ kann ich nicht lesen. Möglich sind STL, 3MF, OBJ und STEP.');
}
export function stl(buf) {
  const dv = new DataView(buf.buffer, buf.byteOffset, buf.byteLength);
  const n = buf.length >= 84 ? dv.getUint32(80, true) : 0;
  if (n > 0 && 84 + n * 50 <= buf.length + 1) {
    const out = new Float32Array(n * 9);
    for (let i = 0, o = 84, k = 0; i < n; i++, o += 50) for (let j = 12; j < 48; j += 4) out[k++] = dv.getFloat32(o + j, true);
    return check(out);
  }
  const txt = new TextDecoder().decode(buf), out = [], re = /vertex\s+(\S+)\s+(\S+)\s+(\S+)/g; let m;
  while ((m = re.exec(txt))) out.push(+m[1], +m[2], +m[3]);
  if (!out.length || out.length % 9) throw new Error('Die STL-Datei ist beschädigt oder leer.');
  return check(new Float32Array(out));
}
function check(p) {
  if (!p.length) throw new Error('Das Modell enthält keine Flächen.');
  for (let i = 0; i < p.length; i++) if (!Number.isFinite(p[i])) throw new Error('Das Modell enthält ungültige Koordinaten.');
  return p;
}
function obj(txt) {
  const v = [], out = [];
  for (const line of txt.split('\n')) {
    if (line.startsWith('v ')) { const a = line.trim().split(/\s+/); v.push([+a[1], +a[2], +a[3]]); }
    else if (line.startsWith('f ')) {
      const idx = line.trim().split(/\s+/).slice(1).map((s) => { const i = parseInt(s, 10); return i < 0 ? v.length + i : i - 1; });
      for (let i = 1; i + 1 < idx.length; i++) for (const k of [idx[0], idx[i], idx[i + 1]]) { if (!v[k]) throw new Error('Die OBJ-Datei verweist auf fehlende Punkte.'); out.push(...v[k]); }
    }
  }
  return check(new Float32Array(out));
}
// ---- 3MF ------------------------------------------------------------------------------------------
const UNIT = { micron: 0.001, millimeter: 1, centimeter: 10, inch: 25.4, foot: 304.8, meter: 1000 };
const attr = (s, k) => new RegExp('(?:^|\\s)' + k + '\\s*=\\s*"([^"]*)"').exec(s)?.[1];
const unxml = (s) => s?.replace(/&(lt|gt|quot|apos|amp|#\d+|#x[\da-f]+);/gi, (m, c) => ({ lt: '<', gt: '>', quot: '"', apos: "'", amp: '&' })[c] ?? String.fromCodePoint(c[1] === 'x' ? parseInt(c.slice(2), 16) : +c.slice(1)));
const mat = (s) => (s ? s.trim().split(/\s+/).map(Number) : [1, 0, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0]);
const mul = (a, b) => { const r = new Array(12); for (let i = 0; i < 4; i++) for (let j = 0; j < 3; j++) r[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j] + (i === 3 ? b[9 + j] : 0); return r; };
function threeMf(buf, fallback) {
  let zip; try { zip = unzipSync(buf); } catch { throw new Error('Die 3MF-Datei lässt sich nicht öffnen (kein gültiges Archiv).'); }
  if (zip['Metadata/schichtwerk.json']) { const p = JSON.parse(strFromU8(zip['Metadata/schichtwerk.json'])); return Object.assign(objects3mf(zip, fallback), { project: p }); }
  const list = objects3mf(zip, fallback);
  if (!list.length && Object.keys(zip).some((k) => /plate_\d+\.gcode$/.test(k))) throw Object.assign(new Error('Diese Datei enthält nur fertigen G-Code.'), { gcodeOnly: true });
  return list;
}
function objects3mf(zip, fallback) {
  const models = new Map();
  const load = (path) => {
    path = path.replace(/^\//, ''); if (models.has(path)) return models.get(path);
    const raw = zip[path] ?? zip[Object.keys(zip).find((k) => k.toLowerCase() === path.toLowerCase())]; if (!raw) return null;
    const xml = strFromU8(raw), m = { objs: new Map(), items: [], unit: UNIT[attr(/<model\b[^>]*>/.exec(xml)?.[0] ?? '', 'unit')] ?? 1 }; models.set(path, m);
    const re = /<object\b([^>]*?)(\/?)>/g; let o;
    while ((o = re.exec(xml))) {
      if (o[2]) continue;
      const end = xml.indexOf('</object>', o.index), body = [o.index + o[0].length, end];
      const ob = { name: unxml(attr(o[1], 'name')), type: attr(o[1], 'type') ?? 'model', comps: [], xml, body };
      const cs = xml.lastIndexOf('<components', end); 
      if (cs > o.index) for (const c of xml.slice(cs, end).matchAll(/<component\b([^>]*)>/g)) ob.comps.push({ id: attr(c[1], 'objectid'), path: /\w+:path\s*=\s*"([^"]*)"/.exec(c[1])?.[1], t: mat(attr(c[1], 'transform')) });
      m.objs.set(attr(o[1], 'id'), ob); re.lastIndex = end;
    }
    const b = xml.lastIndexOf('<build'); if (b >= 0) for (const i of xml.slice(b).matchAll(/<item\b([^>]*)>/g)) m.items.push({ id: attr(i[1], 'objectid'), t: mat(attr(i[1], 'transform')), on: attr(i[1], 'printable') !== '0' });
    return m;
  };
  const rels = zip['_rels/.rels'] ? strFromU8(zip['_rels/.rels']) : '';
  const root = /Target="([^"]+\.model)"/.exec(rels)?.[1] ?? '3D/3dmodel.model', main = load(root);
  if (!main) throw new Error('In der 3MF-Datei steckt kein Modell.');
  // Bambu/Orca: Namen, Filament je Objekt, und welche Teile echte Druckteile sind
  const meta = new Map(), cfg = zip['Metadata/model_settings.config'] ? strFromU8(zip['Metadata/model_settings.config']) : '';
  for (const o of cfg.matchAll(/<object id="(\d+)">([\s\S]*?)<\/object>/g)) {
    const head = o[2].split('<part')[0], kv = (s, k) => unxml(new RegExp('key="' + k + '" value="([^"]*)"').exec(s)?.[1]), skip = new Set();
    for (const p of o[2].matchAll(/<part id="(\d+)" subtype="([^"]*)"/g)) if (p[2] !== 'normal_part') skip.add(p[1]);
    meta.set(o[1], { name: kv(head, 'name'), extruder: +(kv(head, 'extruder') ?? 0), skip });
  }
  const tris = (m, path, id, t, out, skip, depth = 0) => {
    const ob = m?.objs.get(id); if (!ob || depth > 8 || ob.type === 'support' || ob.type === 'surface') return;
    for (const c of ob.comps) { if (skip?.has(c.id)) { out.skipped = true; continue; } tris(c.path ? load(c.path) : m, c.path ?? path, c.id, mul(c.t, t), out, null, depth + 1); }
    if (ob.comps.length) return;
    const xml = ob.xml, vs = [], vre = /<vertex\b([^>]*)>/g, tre = /<triangle\b([^>]*)>/g; vre.lastIndex = tre.lastIndex = ob.body[0]; let q;
    const g = (s, k) => { const i = s.indexOf(k + '="'); return parseFloat(s.slice(i + k.length + 2, i + k.length + 34)); };
    while ((q = vre.exec(xml)) && q.index < ob.body[1]) { const x = g(q[1], ' x'), y = g(q[1], ' y'), z = g(q[1], ' z'); vs.push(x * t[0] + y * t[3] + z * t[6] + t[9], x * t[1] + y * t[4] + z * t[7] + t[10], x * t[2] + y * t[5] + z * t[8] + t[11]); }
    const flip = t[0] * (t[4] * t[8] - t[5] * t[7]) - t[1] * (t[3] * t[8] - t[5] * t[6]) + t[2] * (t[3] * t[7] - t[4] * t[6]) < 0;
    while ((q = tre.exec(xml)) && q.index < ob.body[1]) { const a = g(q[1], ' v1') * 3, b = g(q[1], ' v2') * 3, c = g(q[1], ' v3') * 3; for (const k of flip ? [a, c, b] : [a, b, c]) out.push(vs[k] * m.unit, vs[k + 1] * m.unit, vs[k + 2] * m.unit); }
  };
  const res = [];
  for (const it of main.items) {
    if (!it.on) continue; const out = [], md = meta.get(it.id); tris(main, root, it.id, it.t, out, md?.skip);
    if (out.length) res.push({ name: md?.name || main.objs.get(it.id)?.name || fallback, positions: check(new Float32Array(out)), filament: Math.max(0, (md?.extruder || 1) - 1), placed: true, note: out.skipped ? 'Modifikator-Körper wurden ausgelassen.' : '' });
  }
  return res;
}
// ---- STEP (OpenCascade, wird nur bei Bedarf geladen) -----------------------------------------------
function step(buf, name) {
  return new Promise((resolve, reject) => {
    const w = new Worker('vendor/occt/step-worker.js');
    w.onmessage = ({ data }) => { w.terminate(); data.error ? reject(new Error(data.error)) : resolve([{ name, positions: check(data.positions) }]); };
    w.onerror = () => { w.terminate(); reject(new Error('Der STEP-Leser ließ sich nicht starten.')); };
    w.postMessage(buf, [buf.buffer]);
  });
}
// ---- Projekt speichern -------------------------------------------------------------------------------
const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);
export function writeProject(objects, project) {
  const parts = ['<?xml version="1.0" encoding="UTF-8"?>\n<model unit="millimeter" xml:lang="de" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02">\n <metadata name="Application">SchichtWerk</metadata>\n <resources>\n'];
  objects.forEach((o, i) => {
    const map = new Map(), v = [], f = [], p = o.positions;
    for (let k = 0; k < p.length; k += 9) { const id = []; for (let c = 0; c < 9; c += 3) { const key = p[k + c] + ' ' + p[k + c + 1] + ' ' + p[k + c + 2]; let n = map.get(key); if (n === undefined) { n = v.length; map.set(key, n); v.push(`<vertex x="${p[k + c]}" y="${p[k + c + 1]}" z="${p[k + c + 2]}"/>`); } id.push(n); } if (id[0] !== id[1] && id[1] !== id[2] && id[0] !== id[2]) f.push(`<triangle v1="${id[0]}" v2="${id[1]}" v3="${id[2]}"/>`); }
    parts.push(`  <object id="${i + 1}" type="model" name="${esc(o.name)}"><mesh><vertices>${v.join('')}</vertices><triangles>${f.join('')}</triangles></mesh></object>\n`);
  });
  parts.push(' </resources>\n <build>\n', ...objects.map((o, i) => `  <item objectid="${i + 1}" transform="${o.matrix.map((x) => +x.toFixed(6)).join(' ')}"/>\n`), ' </build>\n</model>');
  return zipSync({
    '[Content_Types].xml': strToU8('<?xml version="1.0" encoding="UTF-8"?>\n<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/><Default Extension="json" ContentType="application/json"/></Types>'),
    '_rels/.rels': strToU8('<?xml version="1.0" encoding="UTF-8"?>\n<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Target="/3D/3dmodel.model" Id="rel0" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/></Relationships>'),
    '3D/3dmodel.model': strToU8(parts.join('')), 'Metadata/schichtwerk.json': strToU8(JSON.stringify(project)),
  }, { level: 6 });
}
