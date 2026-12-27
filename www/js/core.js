// Kleine Helfer: Elemente bauen, Zahlen auf Deutsch, Merken im Browser, Hinweise.
/** Zahl und Einheit, „USB-C“ und PIN-Teile nicht am Zeilenende trennen. */
export const nb = (t) => String(t).replace(/USB-C/g, 'USB-\u2060C').replace(/(\d) (%|°C|[KMGT]B|Hz|ms|Min\.|Std\.)/g, '$1\u00a0$2');
export function h(tag, attrs, ...kids) {
  const [, name, id, cls] = /^([\w-]+)?(#[\w-]+)?((?:\.[\w-]+)*)$/.exec(tag), e = document.createElement(name || 'div'); if (id) e.id = id.slice(1); if (cls) e.className = cls.slice(1).replace(/\./g, ' ');
  for (const [k, v] of Object.entries(attrs ?? {})) { if (v == null || v === false) continue; if (k.startsWith('on')) e.addEventListener(k.slice(2), v); else if (k === 'style') Object.assign(e.style, v); else if (k in e && typeof v !== 'string') e[k] = v; else e.setAttribute(k, v === true ? '' : v); }
  e.append(...kids.flat(9).filter((x) => x != null && x !== false).map((x) => (typeof x === 'string' ? nb(x) : x))); return e;
}
export const svg = (html, cls = '') => { const t = document.createElement('template'); t.innerHTML = html.trim(); const e = t.content.firstChild; if (cls) e.setAttribute('class', cls); e.setAttribute('aria-hidden', 'true'); return e; };
export const fill = (e, ...k) => { e.replaceChildren(...k.flat(9).filter((x) => x != null && x !== false)); return e; };
/** Text nur anfassen, wenn er sich aendert: spart Arbeit im Sekundentakt. */
export const text = (e, t) => { t = nb(t); if (e.textContent !== t) e.textContent = t; };
export const num = (v, d = 0) => (v == null || Number.isNaN(v) ? '–' : v.toLocaleString('de-DE', { minimumFractionDigits: d, maximumFractionDigits: d }));
export const gb = (b, d = b < 1e11 ? 1 : 0) => (b == null ? '–' : b >= 1e12 ? num(b / 1099511627776, 1) + ' TB' : num(b / 1073741824, d) + ' GB');
export const mem = (b) => (b >= 1073741824 ? num(b / 1073741824, 1) + ' GB' : num(b / 1048576) + ' MB');
export const speed = (b) => (b == null ? '–' : b < 1000 ? '0 KB/s' : b < 1e6 ? num(b / 1e3) + ' KB/s' : num(b / 1e6, b < 1e8 ? 1 : 0) + ' MB/s');
export const lasts = (s) => { const d = Math.floor(s / 86400), hh = Math.floor(s / 3600) % 24, m = Math.floor(s / 60) % 60; return d ? d + (d === 1 ? ' Tag ' : ' Tagen ') + hh + ' Std.' : hh ? hh + ' Std. ' + m + ' Min.' : m + ' Min.'; };
export const clock = (t) => new Date(t).toLocaleTimeString('de-DE', { hour: '2-digit', minute: '2-digit' });
export const store = { get(k, d) { try { const v = localStorage.getItem('db.' + k); return v == null ? d : JSON.parse(v); } catch { return d; } }, set(k, v) { try { localStorage.setItem('db.' + k, JSON.stringify(v)); } catch { /* privat */ } } };
let toastT; export function toast(msg, kind = 'ok', ms = 4200) { let t = document.getElementById('toast'); if (!t) document.body.append((t = h('div#toast', { role: 'status' }))); t.className = kind; t.textContent = msg; t.hidden = false; clearTimeout(toastT); toastT = setTimeout(() => (t.hidden = true), ms); }
/** Knopf, der waehrend der Arbeit gesperrt ist und Fehler als Hinweis zeigt. */
export const btn = (label, fn, cls = '') => { const b = h('button.btn' + (cls ? '.' + cls : ''), { type: 'button', onclick: async () => { if (b.disabled) return; b.disabled = true; try { await fn(b); } catch (e) { toast(e.message, 'bad', 7000); } finally { b.disabled = false; } } }, label); return b; };
export const toggle = (label, hint, on, fn) => { const i = h('input', { type: 'checkbox', checked: !!on, onchange: async () => { i.disabled = true; try { await fn(i.checked); } catch (e) { i.checked = !i.checked; toast(e.message, 'bad', 7000); } finally { i.disabled = false; } } }); return h('label.row.sw', {}, h('span', {}, h('b', {}, label), hint ? h('small', {}, hint) : null), i); };
