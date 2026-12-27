// Update ueber GitHub-Releases: pruefen, Neuerungen zeigen, laden, Pruefsumme vergleichen, installieren. Einstellungen bleiben.
import { h, fill, btn, toast, store } from './core.js';
import * as pf from './platform.js';
export const newer = (a, b) => { const x = a.split('.').map(Number), y = b.split('.').map(Number); for (let i = 0; i < 3; i++) if ((x[i] || 0) !== (y[i] || 0)) return (x[i] || 0) > (y[i] || 0); return false; };
/** Aus der Release-Liste das neueste passende heraussuchen. */
export function pick(list, version, prefix = pf.APP.tagPrefix) { const l = list.filter((x) => x.tag_name.startsWith(prefix) && !x.draft && !x.prerelease).map((x) => ({ version: x.tag_name.slice(prefix.length), notes: x.body ?? '', url: x.html_url, assets: x.assets ?? [] })).filter((x) => /^\d+\.\d+\.\d+$/.test(x.version)).sort((a, b) => (newer(a.version, b.version) ? -1 : 1)); return l[0] && newer(l[0].version, version) ? l[0] : null; }
export let latest = null;
export async function check(manual) {
  if (pf.kind === 'browser') return null;
  try {
    const r = await fetch('https://api.github.com/repos/' + pf.APP.repo + '/releases?per_page=100', { headers: { Accept: 'application/vnd.github+json' }, cache: 'no-store' }); if (!r.ok) throw new Error(r.status === 403 ? 'GitHub nimmt gerade keine Anfragen mehr an. Bitte in einer Stunde noch mal versuchen.' : 'GitHub antwortet mit Fehler ' + r.status + '.');
    latest = pick(await r.json(), pf.APP.version); store.set('updAt', Date.now()); pf.emit('update', latest); return latest;
  } catch (e) { if (manual) throw /fetch/i.test(e.message) ? new Error('Keine Verbindung zu GitHub.') : e; return null; }
}
export const auto = () => { const go = () => { if (store.get('autoUpd', true) && Date.now() - store.get('updAt', 0) > 20 * 3600e3) check(false); }; setTimeout(go, 8000); setInterval(go, 3600e3); };
export function panel() {
  const box = h('div.upd'), draw = (msg) => {
    const u = latest; if (!u) return fill(box, h('p', {}, h('b', {}, 'Version ' + pf.APP.version), msg ? ' ' + msg : ''), btn('Nach Updates suchen', async () => { const x = await check(true); if (!x) draw('Das ist die neueste.'); }));
    const a = u.assets.find((x) => (pf.kind === 'windows' ? /Setup.*\.exe$/i : /\.apk$/i).test(x.name)), sum = /^sha256:([0-9a-f]{64})$/.exec(a?.digest ?? '')?.[1], bar = h('i'), prog = h('div.prog', { hidden: true }, bar), txt = h('p.dim', { hidden: true });
    fill(box, h('p', {}, h('b', {}, 'Version ' + u.version + ' ist da.'), ' Installiert ist ' + pf.APP.version + '. Einstellungen und angemeldete Geräte bleiben erhalten.'), h('ul.notes', {}, u.notes.split('\n').map((l) => l.trim()).filter((l) => /^[-*]\s/.test(l)).slice(0, 8).map((l) => h('li', {}, l.replace(/^[-*]\s+/, '').replace(/\*\*/g, '')))), prog, txt, btn(sum ? 'Jetzt aktualisieren' : 'Download öffnen', async () => {
      if (!sum) return pf.openUrl(a?.browser_download_url ?? u.url); prog.hidden = txt.hidden = false; txt.textContent = 'Wird geladen …'; const off = pf.on('download', (p) => { if (p?.total) { bar.style.width = (p.done / p.total) * 100 + '%'; txt.textContent = Math.round(p.done / 1e6) + ' von ' + Math.round(p.total / 1e6) + ' MB'; } });
      try { await pf.call('install', { url: a.browser_download_url, sha256: sum, size: a.size, version: u.version }); txt.textContent = pf.kind === 'windows' ? 'Wird installiert, DeskBlick startet gleich neu.' : 'Bitte die Installation bestätigen.'; } catch (e) { prog.hidden = txt.hidden = true; throw e; } finally { off(); }
    }, 'main'));
  }; draw(); const off = pf.on('update', () => { if (box.isConnected) draw(); else off(); }); return box;
}
pf.on('updated', (v) => toast('DeskBlick ist jetzt auf Version ' + v + '.'));
