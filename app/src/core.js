// SPDX-License-Identifier: AGPL-3.0-only
// Zustand, Speicher, Texte und kleine Helfer.
export const APP = { name: 'SchichtWerk', version: __VERSION__, repo: 'Orgoner-DE/OrgonerKit', branch: 'schichtwerk', tagPrefix: 'schichtwerk-v' };

const listeners = new Map();
export const on = (ev, fn) => { (listeners.get(ev) ?? listeners.set(ev, new Set()).get(ev)).add(fn); };
export const emit = (ev, data) => { for (const fn of listeners.get(ev) ?? []) fn(data); };

export const store = {
  get(key, fallback) { try { const v = localStorage.getItem('sw.' + key); return v == null ? fallback : JSON.parse(v); } catch { return fallback; } },
  set(key, value) { try { localStorage.setItem('sw.' + key, JSON.stringify(value)); } catch { /* voll oder gesperrt */ } },
};

export const $ = (sel, root = document) => root.querySelector(sel);
/** h('div.cls#id', {attr, onclick}, ...kinder) */
export function h(tag, props, ...kids) {
  const [, name, rest] = /^([a-z0-9]*)(.*)$/i.exec(tag);
  const el = document.createElement(name || 'div');
  for (const m of rest.matchAll(/([.#])([\w-]+)/g)) m[1] === '.' ? el.classList.add(m[2]) : (el.id = m[2]);
  for (const [k, v] of Object.entries(props ?? {})) {
    if (v == null || v === false) continue;
    if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'style' && typeof v === 'object') for (const [p, x] of Object.entries(v)) p.startsWith('--') ? el.style.setProperty(p, x) : (el.style[p] = x);
    else if (k === 'value' || k === 'checked' || k === 'disabled' || k === 'selected') el[k] = v;
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const kid of kids.flat(9)) if (kid != null && kid !== false) el.append(kid.nodeType ? kid : String(kid));
  return el;
}
const ICONS = {
  plus: 'M12 5v14M5 12h14', cube: 'M12 3l8 4.5v9L12 21l-8-4.5v-9zM4 7.5l8 4.5 8-4.5M12 12v9', layers: 'M12 3l9 5-9 5-9-5zM3 12.5l9 5 9-5M3 17l9 5 9-5',
  sliders: 'M4 7h9M17 7h3M4 17h3M11 17h9M15 4.5v5M9 14.5v5', list: 'M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01', code: 'M8 7l-5 5 5 5M16 7l5 5-5 5M13.5 5l-3 14',
  dots: 'M12 5h.01M12 12h.01M12 19h.01', x: 'M6 6l12 12M18 6L6 18', trash: 'M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v6M14 11v6', copy: 'M9 9h11v11H9zM5 15H4V4h11v1',
  undo: 'M8 5L3 10l5 5M3 10h11a6 6 0 010 12h-3', redo: 'M16 5l5 5-5 5M21 10H10a6 6 0 000 12h3', arrange: 'M4 4h7v7H4zM13 4h7v4h-7zM13 11h7v9h-7zM4 14h7v6H4z', rotate: 'M20 11a8 8 0 10-2.3 6.3M20 4v7h-7',
  scale: 'M4 20l16-16M13 4h7v7M11 20H4v-7', down: 'M12 4v12M6 11l6 6 6-6M4 21h16', send: 'M3 11l18-8-8 18-2.5-7.5z', eye: 'M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12zM12 9a3 3 0 100 6 3 3 0 000-6z',
  fit: 'M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5', reset: 'M4 12a8 8 0 108-8 8 8 0 00-6 2.7M4 3v5h5', save: 'M5 3h11l4 4v14H4V4zM8 3v6h7V3M8 21v-7h8v7', search: 'M11 4a7 7 0 100 14 7 7 0 000-14zM16 16l5 5',
  laydown: 'M3 20h18M7 16l10-4-3-8-10 4zM12 20v-3', wand: 'M5 19L16 8M14 4v3M19 9h3M18.5 4.5l-2 2M8 5v2M4 9h2', chev: 'M6 9l6 6 6-6', check: 'M5 12.5l4.5 4.5L19 7.5', warn: 'M12 3l10 18H2zM12 10v5M12 18h.01', wifi: 'M2 9a15 15 0 0120 0M5.5 12.5a10 10 0 0113 0M9 16a5 5 0 016 0M12 19.5h.01',
  mirror: 'M12 3v18M8 7l-5 10h5zM16 7l5 10h-5z', travel: 'M4 19L10 7l4 8 6-11', update: 'M12 3v10M8 9l4 4 4-4M5 14v5h14v-5', file: 'M6 3h8l5 5v13H6zM14 3v5h5', stop: 'M6 6h12v12H6z', info: 'M12 3a9 9 0 100 18 9 9 0 000-18zM12 11v5M12 8h.01', nozzle: 'M7 3h10v7l-3 4v3h-4v-3l-3-4zM12 17v4',
};
export function icon(name, size = 20) {
  const s = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  s.setAttribute('viewBox', '0 0 24 24'); s.setAttribute('width', size); s.setAttribute('height', size); s.setAttribute('class', 'ic'); s.setAttribute('aria-hidden', 'true');
  const p = document.createElementNS('http://www.w3.org/2000/svg', 'path'); p.setAttribute('d', ICONS[name] ?? ICONS.info); s.append(p); return s;
}

// ---- Texte: OrcaSlicers eigene deutsche Uebersetzung -------------------------------------------------
let DE = { text: {}, format: {} }, patterns = null;
const EXTRA = {
  'Inner wall': 'Innenwand', 'Outer wall': 'Außenwand', 'Overhang wall': 'Überhang', 'Sparse infill': 'Füllung', 'Internal solid infill': 'Massive Füllung', 'Top surface': 'Deckfläche', 'Bottom surface': 'Bodenfläche',
  Ironing: 'Glätten (Bügeln)', Bridge: 'Brücke', 'Internal Bridge': 'Innere Brücke', 'Gap infill': 'Lückenfüllung', Skirt: 'Umrandung', Brim: 'Rand (Brim)', Support: 'Stützen', 'Support interface': 'Stütz-Kontakt', 'Support transition': 'Stütz-Übergang',
  'Prime tower': 'Reinigungsturm', Custom: 'Start / Ende', 'Floating vertical shell': 'Freie Wand', Undefined: 'Sonstiges', Quality: 'Qualität', Strength: 'Struktur', Speed: 'Tempo', Multimaterial: 'Mehrfarbig', Others: 'Sonstiges', Other: 'Sonstiges',
  Filament: 'Filament', Cooling: 'Kühlung', 'Setting Overrides': 'Rückzug & Overrides', Advanced: 'Erweitert', Notes: 'Notizen', 'Basic information': 'Grunddaten', 'Machine G-code': 'Drucker-G-Code', 'Motion ability': 'Bewegung', Extruder: 'Extruder', Frequent: 'Häufig',
  'Checking the plate': 'Platte wird geprüft', 'Generating G-code': 'G-Code wird erzeugt', 'Exporting G-code': 'G-Code wird geschrieben', 'Slicing mesh': 'Modell wird geschnitten', 'Generating walls': 'Wände werden berechnet', 'Generating infill regions': 'Füllbereiche werden berechnet',
  'Generating infill toolpath': 'Füllung wird berechnet', 'Generating support': 'Stützen werden berechnet', 'Generating skirt & brim': 'Rand wird berechnet', 'Optimizing toolpath': 'Wege werden optimiert', 'Detect overhangs for auto-lift': 'Überhänge werden gesucht', 'Done': 'Fertig',
};
export async function loadTexts() { try { DE = await (await fetch('i18n/de.json')).json(); } catch { /* dann eben Englisch */ } }
export function t(s) {
  if (!s) return s ?? '';
  s = s.replace(' has floating cantilever', ' has a floating cantilever');
  const hit = EXTRA[s] ?? DE.text[s] ?? DE.text[s.replace(/\.$/, '')] ?? DE.text[s + '.']; if (hit) return hit;
  if (s.length < 14 || s.length > 1500) return s;
  patterns ??= Object.entries(DE.format).map(([k, v]) => {
    const order = []; let n = 0;
    const src = k.replace(/[.*+?^${}()|[\]\\]/g, '\\$&').replace(/%(\d)%|%(?:\\\.\d+|\d\\\.\d+)?[sdfl]+/g, (m, i) => { order.push(i ? +i : ++n); return '([\\s\\S]+?)'; }).replace(/%%/g, '%');
    try { return { re: new RegExp('^' + src + '$'), order, v }; } catch { return null; }
  }).filter(Boolean);
  for (const p of patterns) {
    const m = p.re.exec(s); if (!m) continue;
    const vals = {}; p.order.forEach((o, i) => (vals[o] = m[i + 1])); let n = 0;
    return p.v.replace(/%(\d)%|%(?:\.\d+|\d\.\d+)?[sdfl]+/g, (x, i) => vals[i ? +i : ++n] ?? x).replace(/%%/g, '%');
  }
  const lines = s.split('\n'); if (lines.length > 1) return lines.map(t).join('\n');
  return s;
}

// ---- Kleine Oberflaechen-Bausteine ----------------------------------------------------------------
export function toast(text, kind = 'info', ms = 4200) {
  const el = h('div.toast.' + kind, { role: 'status', onclick: () => el.remove() }, icon(kind === 'ok' ? 'check' : kind === 'info' ? 'info' : 'warn', 18), h('span', {}, text));
  $('#toasts').append(el); setTimeout(() => el.classList.add('out'), ms); setTimeout(() => el.remove(), ms + 300);
}
/** Dialog; loest mit dem Wert des gedrueckten Knopfes auf (null bei Abbruch). */
export function dialog(title, body, buttons = [['OK', true, 'main']], opts = {}) {
  return new Promise((resolve) => {
    const close = (v) => { wrap.remove(); removeEventListener('keydown', key); resolve(v); };
    const key = (e) => { if (e.key === 'Escape') { e.stopPropagation(); close(null); } };
    const box = h('div.dlg' + (opts.wide ? '.wide' : ''), { role: 'dialog', 'aria-modal': 'true', 'aria-label': title },
      h('header', {}, h('h2', {}, title), h('button.ib', { 'aria-label': 'Schließen', onclick: () => close(null) }, icon('x'))),
      h('div.dbody', {}, typeof body === 'string' ? body.split('\n').map((p) => h('p', {}, p)) : body),
      buttons.length ? h('footer', {}, buttons.map(([label, value, kind]) => h('button.btn' + (kind ? '.' + kind : ''), { onclick: () => close(typeof value === 'function' ? value() : value) }, label))) : null);
    const wrap = h('div.dwrap', { onpointerdown: (e) => { if (e.target === wrap) close(null); } }, box);
    document.body.append(wrap); addEventListener('keydown', key); opts.ready?.(close, box); (box.querySelector('footer .main') ?? box.querySelector('input'))?.focus?.({ preventScroll: true });
  });
}
export const num = (v, d = 2) => Number(v).toLocaleString('de-DE', { maximumFractionDigits: d });
export const parseNum = (s) => { const v = parseFloat(String(s).replace(/\s/g, '').replace(',', '.')); return Number.isFinite(v) ? v : null; };
export function duration(sec) {
  if (sec == null) return '–'; const m = Math.round(sec / 60), d = Math.floor(m / 1440), st = Math.floor((m % 1440) / 60), mi = m % 60;
  return (d ? d + ' T ' : '') + (st || d ? st + ' Std ' : '') + mi + ' Min';
}
export const isPhone = () => matchMedia('(max-width: 860px)').matches;
