// Eine Oberflaeche, drei Huellen: Windows-Programm, Android-App, Browser im Heimnetz.
import { VERSION } from './version.js';
export const kind = window.dbWin ? 'windows' : window.DBAndroid ? 'android' : 'browser';
export const APP = { version: VERSION, repo: 'Orgoner-DE/OrgonerKit', tagPrefix: 'deskblick-v' };
const L = new Map(); export const on = (n, f) => { if (!L.has(n)) L.set(n, new Set()); L.get(n).add(f); return () => L.get(n).delete(f); }; export const emit = (n, d) => { for (const f of L.get(n) ?? []) f(d); };
let nr = 0; const open = new Map();
if (kind === 'windows') window.dbWin.on(emit);
if (kind === 'android') { window.__dbReply = (id, ok, v) => { const p = open.get(id); open.delete(id); if (p) ok ? p[0](v) : p[1](new Error(v)); }; window.__dbEvent = emit; }
export const call = (n, ...a) => (kind === 'windows' ? window.dbWin.call(n, ...a) : kind === 'android' ? new Promise((res, rej) => { const id = String(++nr); open.set(id, [res, rej]); window.DBAndroid.call(id, n, JSON.stringify(a[0] ?? null)); }) : Promise.reject(new Error('Das geht nur in der DeskBlick-App.')));
const b64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
/** Anfrage an den HP. Antwort: {status, json} oder {status, bytes} */
export async function request(host, path, { method = 'GET', body, timeout = 8000 } = {}) {
  if (kind === 'browser') {
    let r; try { r = await fetch(path, { method, cache: 'no-store', signal: AbortSignal.timeout(timeout), headers: { ...(host.token ? { Authorization: 'Bearer ' + host.token } : {}), ...(body ? { 'Content-Type': 'application/json' } : {}) }, body: body ? JSON.stringify(body) : undefined }); } catch { throw new Error('Der HP ist nicht erreichbar.'); }
    return /json/.test(r.headers.get('content-type') ?? '') ? { status: r.status, json: await r.json() } : { status: r.status, bytes: new Uint8Array(await r.arrayBuffer()) };
  }
  const r = await call('request', { ip: host.ip, port: host.port, token: host.token, method, path, body: body ?? undefined, timeout }); return kind === 'android' && typeof r.bytes === 'string' ? { ...r, bytes: b64(r.bytes) } : r;
}
export const discover = () => (kind === 'browser' ? Promise.resolve([]) : call('discover'));
export const openUrl = (u) => (kind === 'browser' ? void window.open(u, '_blank', 'noopener') : call('open-url', u));
export const deviceName = () => { const u = navigator.userAgent; return kind === 'android' ? (window.DBAndroid.model?.() || 'Android-Handy') : kind === 'windows' ? 'Windows-PC' : /iPhone/.test(u) ? 'iPhone' : /iPad/.test(u) ? 'iPad' : /Android/.test(u) ? 'Android-Handy' : /Windows/.test(u) ? 'Windows-PC' : /Mac/.test(u) ? 'Mac' : 'Browser'; };
