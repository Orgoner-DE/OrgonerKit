// SPDX-License-Identifier: AGPL-3.0-only
// Update ueber GitHub-Releases: pruefen, Neuerungen zeigen, laden, Pruefsumme vergleichen, installieren.
import { APP, h, dialog, toast, store, emit, on } from './core.js';
import * as pf from './platform.js';
const newer = (a, b) => { const x = a.split('.').map(Number), y = b.split('.').map(Number); for (let i = 0; i < 3; i++) if ((x[i] || 0) !== (y[i] || 0)) return (x[i] || 0) > (y[i] || 0); return false; };
export let latest = null;
export async function check(manual) {
  try {
    const r = await fetch(`https://api.github.com/repos/${APP.repo}/releases?per_page=100`, { headers: { Accept: 'application/vnd.github+json' }, cache: 'no-store' });
    if (!r.ok) throw new Error(r.status === 403 ? 'GitHub nimmt gerade keine Anfragen mehr an. Bitte in einer Stunde noch mal versuchen.' : 'GitHub antwortet mit Fehler ' + r.status + '.');
    const list = (await r.json()).filter((x) => x.tag_name.startsWith(APP.tagPrefix) && !x.draft && !x.prerelease).map((x) => ({ version: x.tag_name.slice(APP.tagPrefix.length), notes: x.body ?? '', url: x.html_url, assets: x.assets })).filter((x) => /^\d+\.\d+\.\d+$/.test(x.version)).sort((a, b) => (newer(a.version, b.version) ? -1 : 1));
    store.set('updAt', Date.now()); latest = list[0] && newer(list[0].version, APP.version) ? list[0] : null; emit('update'); if (manual && !latest) toast('Du hast die neueste Version (' + APP.version + ').', 'ok'); return latest;
  } catch (e) { if (manual) toast(/fetch/i.test(e.message) ? 'Keine Verbindung zu GitHub.' : e.message, 'warn'); return null; }
}
export function autoCheck() { if (store.get('autoUpd', true) && Date.now() - store.get('updAt', 0) > 20 * 3600e3) setTimeout(() => check(false), 6000); }
export async function show() {
  const u = latest ?? (await check(true)); if (!u) return; const pat = pf.kind === 'windows' ? /Setup.*\.exe$/i : /\.apk$/i, a = u.assets.find((x) => pat.test(x.name)), direct = pf.canInstall() && a && /^sha256:[0-9a-f]{64}$/.test(a.digest ?? '');
  const go = await dialog('Version ' + u.version + ' ist da', h('div.txt', {}, h('p.dimt', {}, 'Installiert: ' + APP.version), ...u.notes.split('\n').filter((l) => l.trim()).map((l) => h('p', {}, l.replace(/^#+\s*/, '').replace(/^[-*]\s+/, '• ').replace(/\*\*/g, ''))), h('p.dimt', {}, 'Einstellungen und eigene Profile bleiben erhalten.')), [['Später', null], [direct ? 'Jetzt aktualisieren' : 'Download öffnen', true, 'main']]);
  if (!go) return; if (!direct) return pf.openUrl(a?.browser_download_url ?? u.url);
  const bar = h('i', {}), txt = h('p', {}, 'Wird geladen …'), box = h('div#busy', { style: { position: 'static', background: 'none' } }, h('div.bx', {}, h('div.bar', {}, bar), txt)); let shut; dialog('Update wird geladen', box, [], { ready: (c) => (shut = c) });
  const step = (p) => { if (p?.total) { bar.style.width = (p.done / p.total) * 100 + '%'; txt.textContent = Math.round(p.done / 1e6) + ' von ' + Math.round(p.total / 1e6) + ' MB'; } }; on('native:download', step);
  try { await pf.install({ url: a.browser_download_url, sha256: a.digest.slice(7), name: a.name, size: a.size }); txt.textContent = 'Installation startet …'; setTimeout(() => shut?.(), 2500); } catch (e) { shut?.(); toast('Update fehlgeschlagen: ' + e.message, 'bad', 8000); }
}
