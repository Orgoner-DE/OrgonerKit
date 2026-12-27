// SPDX-License-Identifier: AGPL-3.0-only
// Bruecke zu Windows (Electron) und Android (WebView). Im Browser gibt es einfache Ersatzwege.
import { emit } from './core.js';
const E = window.swDesktop, A = window.SWAndroid;
export const kind = E ? 'windows' : A ? 'android' : 'web';
let next = 1; const waiting = new Map();
window.__swReply = (id, ok, data) => { const w = waiting.get(id); if (!w) return; waiting.delete(id); ok ? w.res(data) : w.rej(new Error(typeof data === 'string' ? data : data?.message ?? 'Fehler')); };
window.__swEvent = (name, data) => emit('native:' + name, data);
const call = (method, args = {}) => new Promise((res, rej) => { const id = next++; waiting.set(id, { res, rej }); A.call(id, method, JSON.stringify(args)); });
E?.onEvent((name, data) => emit('native:' + name, data));
async function push(bytes, name) {
  const token = A.begin(name), CH = 384 * 1024;
  for (let i = 0; i < bytes.length; i += CH) { const part = bytes.subarray(i, i + CH); let s = ''; for (let k = 0; k < part.length; k += 8190) s += String.fromCharCode.apply(null, part.subarray(k, k + 8190)); if (!A.chunk(token, btoa(s))) throw new Error('Zu wenig Speicherplatz.'); if (i % (CH * 8) === 0) await new Promise((r) => setTimeout(r)); }
  return token;
}
const safe = (n) => n.normalize('NFC').replace(/[^\p{L}\p{N} ._()-]+/gu, '_').replace(/^[. ]+/, '').slice(0, 90) || 'Druck';
/** Speichert eine Datei; liefert den Ort als Text oder null bei Abbruch. */
export async function save(name, bytes, mime = 'application/octet-stream') {
  name = safe(name);
  if (E) return E.save(name, bytes);
  if (A) return (await call('save', { token: await push(bytes, name), name, mime })).place;
  const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([bytes], { type: mime })); a.download = name; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 60000); return 'Downloads';
}
export const canShare = () => !!A;
export const share = async (name, bytes, mime) => call('share', { token: await push(bytes, safe(name)), name: safe(name), mime });
export const canLan = () => !!(E || A);
export const discover = () => (E ? E.discover() : call('discover'));
export async function send(job, bytes) { job.file = safe(job.file); return E ? E.send(job, bytes) : call('send', { ...job, token: await push(bytes, job.file) }); }
export const canInstall = () => !!(E || A);
export const install = (info) => (E ? E.install(info) : call('install', info));
export const openUrl = (url) => { if (E) E.openUrl(url); else if (A) call('open', { url }); else open(url, '_blank', 'noopener'); };
export const ready = () => { if (E) E.ready(); if (A) call('ready').catch(() => {}); };
export const keepAwake = (on) => { if (A) call('awake', { on }).catch(() => {}); };
