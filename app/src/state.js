// SPDX-License-Identifier: AGPL-3.0-only
// Projektzustand: Drucker, Profile, Aenderungen, Modelle - und wie daraus ein Slice-Auftrag wird.
import { store, emit, t, toast, dialog, h } from './core.js';
import { settingsClient } from './engine.js';
import * as P from './profiles.js';
import { View } from './scene.js';

export const S = { printer: '', vendor: 'BBL', process: '', processName: '', bedType: 'Textured PEI Plate', slots: [], ov: { process: {}, machine: {} }, objects: [], sel: null, tower: null, result: null, mode: store.get('mode', 'simple'), slot: 0, gap: store.get('gap', 6) };
const COLORS = ['#19c8e6', '#ff2e97', '#f5f5f5', '#ffc21a', '#3be38c', '#8a5cff', '#ff7a1a', '#20242e'];
export const cfgOf = (type, slot = S.slot) => (type === 'process' ? P.flat('process', S.process, S.vendor) : type === 'machine' ? P.flat('machine', S.printer, S.vendor) : P.flat('filament', S.slots[slot].base, S.vendor));
export const ovOf = (scope, slot = S.slot) => (scope === 'filament' ? S.slots[slot].ov : S.ov[scope]);
export const val = (scope, key, slot) => ovOf(scope, slot)[key] ?? P.joined(cfgOf(scope, slot)[key]);
export const colors = () => S.slots.map((s) => s.color);
export function bed() {
  const m = cfgOf('machine'), pts = [m.printable_area].flat().join(',').split(',').map((p) => p.split('x').map(Number)), xs = pts.map((p) => p[0]), ys = pts.map((p) => p[1]);
  const ex = [m.bed_exclude_area ?? []].flat().join(',').split(',').filter(Boolean).map((p) => p.split('x').map(Number)), polys = []; for (let i = 0; i + 3 < ex.length; i += 4) { const q = ex.slice(i, i + 4); if (new Set(q.map(String)).size > 2) polys.push(q); }
  return { w: Math.max(...xs) - Math.min(...xs), d: Math.max(...ys) - Math.min(...ys), h: +P.first(val('machine', 'printable_height') ?? 180), exclude: polys };
}
export function persist() { store.set('setup', { printer: S.printer, process: S.process, processName: S.processName, bedType: S.bedType, slots: S.slots, ov: S.ov, tower: S.tower }); }
export function touch() { persist(); S.result && (S.result.stale = true); emit('change'); }
// ---- Drucker und Profile waehlen
const known = (type, name) => { const c = P.compatible(S.printer, type); return c.sys.includes(name) || c.mine.includes(name); };
export function setPrinter(name, keep) {
  S.printer = name; S.vendor = P.vendorOf(name); const m = cfgOf('machine'), md = P.modelOf(name);
  const proc = P.compatible(name, 'process'), want = P.first(m.default_print_profile);
  S.ov.machine = keep?.ov?.machine ?? {}; S.ov.process = keep?.ov?.process ?? {}; S.processName = keep?.processName ?? '';
  S.process = keep && proc.sys.includes(keep.process) ? keep.process : proc.sys.includes(want) ? want : proc.sys.find((p) => /^0\.20mm/.test(p)) ?? proc.sys[0];
  const fil = P.compatible(name, 'filament').sys, wf = P.first(m.default_filament_profile), def = fil.includes(wf) ? wf : fil.find((f) => /^Generic PLA @/.test(f)) ?? fil.find((f) => /PLA/.test(f)) ?? fil[0];
  const old = keep?.slots ?? S.slots;
  S.slots = (old.length ? old : [{}]).map((s, i) => { const same = s.base && (fil.includes(s.base) ? s.base : fil.find((f) => P.shortName(f) === P.shortName(s.base))); return { base: same || def, name: same ? s.name ?? '' : '', ov: same ? s.ov ?? {} : {}, color: s.color ?? COLORS[i % 8] }; });
  S.slot = 0; const db = P.first(md.default_bed_type) || P.first(m.default_bed_type) || 'High Temp Plate'; // wie OrcaSlicer: ohne Angabe die PEI-Werte
   S.bedType = keep?.bedType && S.vendor === 'BBL' && bedTypes().some(([v]) => v === keep.bedType) ? keep.bedType : db; S.tower = keep?.tower ?? null; persist(); emit('printer'); emit('change');
}
export const nozzleOffset = () => String(P.first(cfgOf('machine').extruder_offset) ?? '0x0').split(',')[0].split('x').map(Number);
export function restore() { const s = store.get('setup', null), all = P.printers().flatMap((m) => m.printers.map((p) => p.name)); const ok = s && all.includes(s.printer); setPrinter(ok ? s.printer : 'Bambu Lab A1 mini 0.4 nozzle', ok ? s : null); }
export function bedTypes() {
  const no = String(P.modelOf(S.printer).not_support_bed_type ?? '').split(';');
  return [['Textured PEI Plate', 'Strukturierte PEI-Platte'], ['High Temp Plate', 'Glatte PEI-Platte / High-Temp'], ['Cool Plate', 'Cool Plate (PLA)'], ['Supertack Plate', 'Cool Plate SuperTack'], ['Textured Cool Plate', 'Strukturierte Cool Plate'], ['Engineering Plate', 'Engineering Plate']].filter(([v]) => !no.includes(v) && !(v === 'Cool Plate' && no.includes('Smooth Cool Plate')));
}
export function pickPreset(type, name, slot = S.slot) {
  const mine = P.userPresets.all().find((p) => p.type === type && p.name === name), base = mine?.base ?? name, ov = structuredClone(mine?.overrides ?? {});
  if (type === 'process') { S.process = base; S.processName = mine ? name : ''; S.ov.process = ov; } else { const s = S.slots[slot]; s.base = base; s.name = mine ? name : ''; s.ov = ov; } touch();
}
export function savePreset(type, name, slot = S.slot) {
  const base = type === 'process' ? S.process : S.slots[slot].base, overrides = structuredClone(ovOf(type, slot)), list = P.userPresets.all().filter((p) => !(p.type === type && p.name === name)); list.push({ type, name, base, overrides }); P.userPresets.save(list);
  if (type === 'process') S.processName = name; else S.slots[slot].name = name; touch();
}
export const deletePreset = (type, name) => { P.userPresets.save(P.userPresets.all().filter((p) => !(p.type === type && p.name === name))); if (type === 'process' && S.processName === name) S.processName = ''; for (const s of S.slots) if (type === 'filament' && s.name === name) s.name = ''; touch(); };
export function addSlot() { if (S.slots.length >= 4) return; const l = S.slots.at(-1); S.slots.push({ base: l.base, name: l.name, ov: structuredClone(l.ov), color: COLORS.find((c) => !S.slots.some((s) => s.color === c)) }); touch(); }
export function removeSlot(i) { if (S.slots.length < 2) return; S.slots.splice(i, 1); for (const o of S.objects) if (o.filament >= S.slots.length || o.filament > i) o.filament = Math.max(0, o.filament - 1); S.slot = 0; touch(); }
// ---- Einstellungen ueber OrcaSlicers Regelwerk
const input = (slot, extra = {}) => ({ presets: { machine: cfgOf('machine'), process: cfgOf('process'), filament: cfgOf('filament', slot) }, overrides: { process: S.ov.process, machine: S.ov.machine, filament: S.slots[slot].ov }, plate: { curr_bed_type: S.bedType }, env: { mode: S.mode === 'simple' ? 'simple' : S.mode, vendor: S.vendor, filamentCount: S.slots.length, bedType: { default: S.bedType, selectable: true } }, ...extra });
export async function view(scope, slot = S.slot, object) { const c = await settingsClient(); return c.view({ ...input(slot, object ? { object: object.config } : {}), scope, values: true }); }
let queue = Promise.resolve();
export function edit(scope, e, slot = S.slot, object = null) {
  const run = async () => {
    const c = await settingsClient(), r = await c.edit({ ...input(slot, object ? { object: object.config } : {}), scope, edit: e }), target = object ? object.config : ovOf(scope, slot);
    const write = (w) => { for (const [k, v] of Object.entries(w)) v == null ? delete target[k] : (target[k] = v); };
    write(r.writes); r.notices.forEach((n) => toast(t(n), 'warn'));
    for (const p of r.prompts) { const i = await dialog('Kurze Rückfrage', t(p.message), p.choices.map((ch, k) => [t(ch.label), k, k === 0 ? 'main' : '']).reverse()); const ch = p.choices[i ?? (p.blocking ? p.choices.length - 1 : 0)]; if (Object.keys(ch.values).length) write((await c.edit({ ...input(slot, object ? { object: object.config } : {}), scope, edit: { apply: ch.values } })).writes); }
    touch();
  };
  return (queue = queue.then(run, run).catch((err) => { console.error(err); toast(t(err.message), 'warn'); emit('change'); }));
}
export const setOpt = (key, value, scope = 'process') => edit(scope, { set: key, value: String(value) });
// ---- Modelle
let uid = 1; const undo = [], redo = []; const snap = () => ({ sel: S.sel, objects: S.objects.map((o) => ({ ...o, pos: o.pos.slice(), quat: o.quat.slice(), scale: o.scale.slice(), config: { ...o.config } })) });
export function mark() { undo.push(snap()); if (undo.length > 60) undo.shift(); redo.length = 0; }
const back = (a, b) => { const s = a.pop(); if (!s) return; b.push(snap()); S.objects = s.objects; S.sel = s.sel; touch(); }; export const doUndo = () => back(undo, redo), doRedo = () => back(redo, undo), canUndo = () => undo.length > 0, canRedo = () => redo.length > 0;
export const selected = () => S.objects.find((o) => o.id === S.sel) ?? null;
export function make(name, positions, extra = {}) { const o = { id: uid++, name, positions, pos: [0, 0, 0], quat: [0, 0, 0, 1], scale: [1, 1, 1], filament: 0, config: {}, ...extra }; o.pos[2] = View.drop(o); return o; }
export function clone(o) { return { ...o, id: uid++, pos: o.pos.slice(), quat: o.quat.slice(), scale: o.scale.slice(), config: { ...o.config } }; }
export function settle(o) { o.pos[2] = View.drop(o); o.ext = null; }
export const extent = (o) => { const e = (o.ext ??= (() => { const x = View.extent({ ...o, pos: [0, 0, o.pos[2]] }); return x; })()); return { lo: [e.lo[0] + o.pos[0], e.lo[1] + o.pos[1], e.lo[2]], hi: [e.hi[0] + o.pos[0], e.hi[1] + o.pos[1], e.hi[2]] }; };
export function checkBounds() { const b = bed(); let bad = 0; for (const o of S.objects) { const e = extent(o); o.bad = e.lo[0] < -0.01 || e.lo[1] < -0.01 || e.hi[0] > b.w + 0.01 || e.hi[1] > b.d + 0.01 || e.hi[2] > b.h + 0.01; if (o.bad) bad++; } return bad; }
export const multi = () => new Set(S.objects.map((o) => o.filament)).size > 1;
export function towerBox() { if (!multi() || val('process', 'enable_prime_tower') === '0') return null; const b = bed(), w = +val('process', 'prime_tower_width') || 35; S.tower ??= { x: Math.round(b.w - w - 12), y: Math.round(b.d - w - 12) }; const hgt = Math.max(5, ...S.objects.map((o) => extent(o).hi[2])); return { ...S.tower, w, d: Math.min(w, 32), h: hgt }; }
/** Modelle verteilen: jedes moeglichst nah an die Plattenmitte, mit Abstand. `only` = nur diese bewegen. */
export function arrange(only = null) {
  const b = bed(), tw = towerBox(), gap = S.gap, rects = tw ? [[tw.x - 4, tw.y - 4, tw.x + tw.w + 4, tw.y + tw.d + 4]] : [], move = [], out = []; for (const poly of b.exclude) rects.push([Math.min(...poly.map((p) => p[0])), Math.min(...poly.map((p) => p[1])), Math.max(...poly.map((p) => p[0])), Math.max(...poly.map((p) => p[1]))]);
  for (const o of S.objects) if (only && !only.includes(o)) { const e = extent(o); rects.push([e.lo[0] - gap, e.lo[1] - gap, e.hi[0] + gap, e.hi[1] + gap]); } else move.push(o);
  const size = (o) => { const e = extent(o); return [e.hi[0] - e.lo[0], e.hi[1] - e.lo[1]]; }; move.sort((p, q) => { const a = size(p), c = size(q); return c[0] * c[1] - a[0] * a[1]; });
  for (const o of move) {
    const e = extent(o), [w, d] = size(o), ox = o.pos[0] - e.lo[0], oy = o.pos[1] - e.lo[1]; let best = null; const step = Math.max(1, Math.min(b.w, b.d) / 90), xs = [(b.w - w) / 2], ys = [(b.d - d) / 2]; for (const r of rects) { xs.push(r[2], r[0] - w); ys.push(r[3], r[1] - d); } for (let x = 0; x <= b.w - w; x += step) xs.push(x); for (let y = 0; y <= b.d - d; y += step) ys.push(y);
    if (w <= b.w && d <= b.d) for (const x of xs) { if (x < 0 || x + w > b.w) continue; for (const y of ys) { if (y < 0 || y + d > b.d) continue; const s = (x + w / 2 - b.w / 2) ** 2 + (y + d / 2 - b.d / 2) ** 2; if (best && s >= best[2]) continue; if (rects.some((r) => x < r[2] - 1e-6 && x + w > r[0] + 1e-6 && y < r[3] - 1e-6 && y + d > r[1] + 1e-6)) continue; best = [x, y, s]; } }
    if (!best) { out.push(o); best = [b.w + 12, out.length * 8 - 8]; } o.pos[0] = best[0] + ox; o.pos[1] = best[1] + oy; rects.push([best[0] - gap, best[1] - gap, best[0] + w + gap, best[1] + d + gap]);
  } return out;
}
// ---- Slice-Auftrag
export function job() {
  const mk = (type, slot) => { const c = { ...cfgOf(type, slot) }; for (const [k, v] of Object.entries(ovOf(type, slot))) c[k] = v; return c; };
  const machine = mk('machine'), process = mk('process'), tw = towerBox(); process.curr_bed_type = S.bedType; if (tw) { process.wipe_tower_x = [String(tw.x)]; process.wipe_tower_y = [String(tw.y)]; }
  const filaments = S.slots.map((s, i) => ({ ...mk('filament', i), filament_colour: [s.color.toUpperCase()] })), names = new Map();
  return { configs: { machine, process, filaments }, objects: S.objects.map((o) => { let n = o.name.replace(/[\r\n"]/g, ' ') || 'Modell', k = names.get(n) ?? 0; names.set(n, k + 1); if (k) n += '_' + (k + 1); return { name: n, mesh: { positions: View.world(o) }, config: { ...o.config, ...(S.slots.length > 1 ? { extruder: String(o.filament + 1) } : {}) } }; }), output: { toolpaths: false, toolpathExtras: false } };
}
export function mergedConfig(j) { // wie project_settings.config: Filamentwerte je Slot hintereinander
  const out = {}, skip = new Set(['inherits', 'from', 'type', 'name', 'instantiation', 'setting_id', 'compatible_printers', 'compatible_prints']); for (const c of [j.configs.machine, j.configs.process]) for (const [k, v] of Object.entries(c)) if (!skip.has(k)) out[k] = v;
  for (const k of Object.keys(j.configs.filaments[0])) if (!skip.has(k) && k !== 'filament_id') out[k] = j.configs.filaments.flatMap((f) => f[k] ?? []);
  out.filament_ids = j.configs.filaments.map((f) => (S.vendor === 'BBL' ? P.bambuId(f.filament_id) : f.filament_id ?? '')); out.filament_settings_id = S.slots.map((s) => s.name || s.base); out.printer_settings_id = S.printer; out.print_settings_id = S.processName || S.process; out.name = 'project_settings'; out.from = 'project'; out.version = '02.08.01.55'; return out;
}
