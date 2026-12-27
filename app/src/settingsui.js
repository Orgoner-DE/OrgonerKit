// SPDX-License-Identifier: AGPL-3.0-only
// Zeichnet OrcaSlicers Einstellungsseiten (Druck, Filament, Drucker, je Modell) aus den Formularen der Engine.
import { h, t, icon, dialog, parseNum, store } from './core.js';
import { S, view, edit, ovOf } from './state.js';

const ui = { scope: 'process', page: {}, q: '' };
export function openAt(scope, slot) { ui.scope = scope; if (slot != null) S.slot = slot; ui.q = ''; }
const lab = (s) => t(s ?? '');
const info = (title, tip, key) => dialog(title, h('div.txt', {}, ...t(tip || 'Keine Beschreibung vorhanden.').split('\n').map((p) => h('p', {}, p)), h('p.dimt', {}, 'Schlüssel: ' + key)), []);

/** Ein Eingabefeld fuer einen Wert. commit(text) speichert. */
function control(op, cell, commit) {
  const v = cell.value ?? '', dis = !!cell.disabled, common = { disabled: dis, 'aria-label': lab(op.label) };
  if (op.control === 'bool') return h('input.tg', { type: 'checkbox', checked: v === '1' || v === 'true', ...common, onchange: (e) => commit(e.target.checked ? '1' : '0') });
  if (op.control === 'enum') { const list = (op.enum ?? []).filter((e) => !cell.choices || cell.choices.includes(e.value)); if (!list.some((e) => e.value === v)) list.unshift({ value: v, label: v || '–' }); return h('select.in', { ...common, onchange: (e) => commit(e.target.value) }, list.map((e) => h('option', { value: e.value, selected: e.value === v }, lab(e.label)))); }
  if (op.control === 'color') return h('span.sw', { style: { background: v || '#888' } }, h('input', { type: 'color', value: /^#[0-9a-f]{6}/i.test(v) ? v.slice(0, 7) : '#888888', ...common, onchange: (e) => commit(e.target.value.toUpperCase()) }));
  if (op.control === 'code' || op.multiline) return h('button.btn.ghost', { disabled: dis, onclick: async () => { const ta = h('textarea.in', { rows: 14, spellcheck: 'false', style: { fontFamily: 'ui-monospace,Consolas,monospace', fontSize: '13px', whiteSpace: 'pre', minHeight: '46vh' } }); ta.value = v; const r = await dialog(lab(op.label), ta, [['Abbrechen', null], ['Übernehmen', () => ({ v: ta.value }), 'main']], { wide: true }); if (r && r.v !== v) commit(r.v); } }, v ? 'Bearbeiten' : 'Leer');
  const numeric = op.control === 'number' || op.control === 'floatOrPercent', show = numeric ? v.replace('.', ',') : v;
  const el = h('input.in', { type: 'text', value: show, inputmode: numeric && op.control === 'number' && !(op.min < 0) ? 'decimal' : null, autocomplete: 'off', spellcheck: 'false', ...common, list: op.control === 'suggest' ? 'dl-' + op.key : null, onfocus: (e) => e.target.select(), onkeydown: (e) => { if (e.key === 'Enter') e.target.blur(); if (e.key === 'Escape') { e.target.value = show; e.target.blur(); } } });
  el.addEventListener('change', () => { let x = el.value.trim(); if (numeric) { const pct = op.control === 'floatOrPercent' && x.endsWith('%'), n = parseNum(x); if (n == null) { el.value = show; return; } let q = n; if (!pct) { if (op.min != null) q = Math.max(op.min, q); if (op.max != null) q = Math.min(op.max, q); } if (op.type?.startsWith('int')) q = Math.round(q); x = String(q) + (pct || (/percent/i.test(op.type) && op.type !== 'floatOrPercent' && v.endsWith('%')) ? '%' : ''); } if (x !== v) commit(x); else el.value = show; });
  return op.control === 'suggest' && op.enum ? h('span', { style: { flex: 1, minWidth: 0 } }, el, h('datalist', { id: 'dl-' + op.key }, op.enum.map((e) => h('option', { value: e.value }, lab(e.label))))) : el;
}
function row(form, fl, line, scope, issues) {
  const cells = line.cells, label = lab(line.label ?? fl.label) || lab(form.options[cells[0].key]?.label), tip = fl.tooltip ?? form.options[cells[0].key]?.tooltip, ov = scope === 'object' ? {} : ovOf(scope), mod = cells.some((c) => c.key in ov);
  const put = (c) => (v) => edit(scope, { set: c.key, value: v, ...(c.index != null ? { index: c.index } : {}) });
  const one = cells.length === 1, c0 = cells[0], op0 = form.options[c0.key]; let ctl;
  if (fl.overrideOf) { const off = c0.value === 'nil'; ctl = [off ? h('span.u', {}, 'wie Drucker (' + (c0.inherited ?? '') + ')') : control(op0, c0, put(c0)), h('input.tg', { type: 'checkbox', checked: !off, disabled: !!line.locked, 'aria-label': label + ' überschreiben', onchange: (e) => put(c0)(e.target.checked ? c0.inherited || '0' : 'nil') })]; }
  else if (one) ctl = [control(op0, c0, put(c0)), op0.unit && op0.control !== 'bool' ? h('span.u', {}, op0.unit.replace(' or ', ' / ')) : null];
  else ctl = cells.map((c, i) => h('label', {}, h('small', {}, lab(c.label ?? fl.options[i]?.label ?? form.options[c.key].label) + (form.options[c.key].unit ? ' (' + form.options[c.key].unit + ')' : '')), control(form.options[c.key], c, put(c))));
  const iss = issues.filter((x) => x.severity !== 'info' && cells.some((c) => c.key === x.key));
  return h('div.f' + (mod ? '.mod' : '') + (one || fl.overrideOf ? '' : '.multi'), {}, h('button.l', { onclick: () => info(label, tip, cells.map((c) => c.key).join(', ')) }, h('span', {}, label), h('span.q', {}, '?')),
    h('div.ctl', {}, ctl, mod ? h('button.rs', { title: 'Auf Profilwert zurücksetzen', 'aria-label': label + ' zurücksetzen', onclick: () => edit(scope, { reset: [...new Set(cells.map((c) => c.key))].map((key) => ({ key })) }) }, icon('reset', 17)) : null),
    iss.map((x) => h('div.issue', {}, t(x.message), x.fix ? h('button', { onclick: () => edit(scope, { apply: x.fix }) }, x.fixLabel ? t(x.fixLabel) : 'Beheben') : null)));
}
// Interne Werte, die auch OrcaSlicer nicht zeigt
const HIDDEN = new Set(['other', 'dependencies']);
let token = 0;
export async function render(root) {
  const my = ++token, scope = ui.scope, scroll = root.scrollTop, keep = root.dataset.scope === scope + S.slot;
  let v; try { v = await view(scope); } catch (e) { console.error(e); if (my === token) root.replaceChildren(h('p.note.bad', {}, 'Die Einstellungen konnten nicht geladen werden: ' + e.message)); return; }
  if (my !== token || !root.isConnected) return; const form = v.form, tab = { ...v.tab, pages: v.tab.pages.filter((p) => !HIDDEN.has(p.page)) }, lines = new Map(form.pages.flatMap((p) => p.groups.flatMap((g) => g.lines.map((l) => [l.id, l]))));
  const cur = tab.pages.find((p) => p.id === ui.page[scope]) ?? tab.pages[0]; ui.page[scope] = cur.id; const q = ui.q.trim().toLowerCase().replace(/^bügel\w*/, 'glätt'), redo = () => render(root);
  const groups = (page, filter) => page.groups.map((g) => { const fg = form.pages.find((p) => p.id === page.page).groups.find((x) => x.id === g.id), rows = g.lines.filter((l) => lines.get(l.id) && (!filter || filter(l, lines.get(l.id)))).map((l) => row(form, lines.get(l.id), l, scope, v.issues)); return rows.length ? [h('h4.grp', {}, (filter ? lab(page.title) + ' › ' : '') + lab(fg?.title ?? '')), rows] : null; });
  const match = (l, fl) => (lab(l.label ?? fl.label) + ' ' + l.cells.map((c) => c.key + ' ' + lab(form.options[c.key]?.label) + ' ' + (form.options[c.key]?.label ?? '')).join(' ')).toLowerCase().includes(q);
  const body = h('div', {}), fill = () => { const ok = q ? tab.pages.flatMap((p) => groups(p, match)).filter(Boolean) : groups(cur); body.replaceChildren(...[ok].flat(9).filter(Boolean)); if (!body.childNodes.length) body.append(h('p.dimt', { style: { padding: '18px 0' } }, 'Nichts gefunden. Stell oben auf „Experte“, dann werden alle Einstellungen durchsucht.')); };
  const search = h('input.in', { type: 'search', placeholder: 'Einstellung suchen', value: ui.q, 'aria-label': 'Einstellung suchen', oninput: (e) => { ui.q = e.target.value; clearTimeout(search.tm); search.tm = setTimeout(async () => { await render(root); const n = root.querySelector('input[type=search]'); n?.focus(); n?.setSelectionRange(n.value.length, n.value.length); }, 220); } });
  root.replaceChildren(...[
    h('div.seg', { style: { marginBottom: '8px' } }, [['process', 'Druck'], ['filament', 'Filament'], ['machine', 'Drucker']].map(([k, l]) => h('button' + (k === scope ? '.on' : ''), { onclick: () => { ui.scope = k; ui.q = ''; root.scrollTop = 0; redo(); } }, l))),
    scope === 'filament' && S.slots.length > 1 ? h('div.chips', {}, S.slots.map((s, i) => h('button' + (i === S.slot ? '.on' : ''), { onclick: () => { S.slot = i; redo(); } }, 'Filament ' + (i + 1)))) : null,
    h('div.seg', { style: { marginBottom: '10px' } }, [['simple', 'Einfach'], ['advanced', 'Erweitert'], ['expert', 'Experte']].map(([k, l]) => h('button' + (k === S.mode ? '.on' : ''), { onclick: () => { S.mode = k; store.set('mode', k); redo(); } }, l))),
    search, q ? null : h('div.chips', { style: { marginTop: '10px' } }, tab.pages.map((p) => h('button' + (p.id === cur.id ? '.on' : ''), { onclick: () => { ui.page[scope] = p.id; root.scrollTop = 0; redo(); } }, lab(p.title), p.issues ? h('i', {}, '!') : null))), body].filter(Boolean));
  fill(); root.dataset.scope = scope + S.slot; if (keep) root.scrollTop = scroll; const on = root.querySelector('.chips .on'); on?.scrollIntoView({ block: 'nearest', inline: 'center' }); if (keep) root.scrollTop = scroll;
}
/** Einstellungen, die nur fuer ein Modell gelten. */
export async function objectSettings(o) {
  const box = h('div', { style: { minHeight: '40vh' } });
  const draw = async () => {
    const v = await view('object', 0, o), f = v.form, rows = v.object.groups.flatMap((g) => g.rows);
    box.replaceChildren(h('p.dimt', { style: { marginBottom: '10px' } }, 'Diese Werte gelten nur für „' + o.name + '“ und überschreiben das Druckprofil.'),
      ...rows.filter((r) => !r.unknown).map((r) => { const op = f.options[r.key]; return h('div.f', {}, h('button.l', { onclick: () => info(lab(op.label), op.tooltip, r.key) }, h('span', {}, lab(r.label ?? op.label)), h('span.q', {}, '?')), h('div.ctl', {}, control(op, { ...r, disabled: !!r.disabled }, async (x) => { await edit('object', { set: r.key, value: x }, 0, o); draw(); }), h('button.rs', { 'aria-label': 'Entfernen', onclick: async () => { await edit('object', { reset: [{ key: r.key }] }, 0, o); draw(); } }, icon('x', 17)))); }),
      h('select.in', { style: { marginTop: '14px' }, 'aria-label': 'Einstellung hinzufügen', onchange: async (e) => { if (e.target.value) { await edit('object', { add: e.target.value }, 0, o); draw(); } } }, h('option', { value: '' }, '+ Einstellung hinzufügen'), v.object.add.map((g) => h('optgroup', { label: lab(g.title) }, g.keys.filter((k) => f.options[k] && !(k in o.config)).map((k) => h('option', { value: k }, lab(f.options[k].label)))))));
  };
  const p = dialog('Eigene Einstellungen', box, [['Fertig', true, 'main']]); draw().catch((e) => box.replaceChildren(h('p.note.bad', {}, e.message))); await p;
}
