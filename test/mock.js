// Test-Attrappe der Android-Brücke window.FX mit simuliertem Dateisystem (nur für Browser-Tests, nicht Teil der APK).
(() => {
  const now = Date.now();
  const T = { '/': { d: true, k: {} } };
  const add = (p, o) => { T[p] = o; const par = p.slice(0, p.lastIndexOf('/')) || '/'; T[par].k[p.split('/').pop()] = 1; };
  const dir = p => add(p, { d: true, k: {}, m: now - 86400000 });
  const file = (p, s, text) => add(p, { d: false, s: s ?? (text ? text.length : 1000), m: now - 3600000, text });
  dir('/storage'); dir('/storage/emulated'); dir('/storage/emulated/0'); dir('/storage/ABCD-1234');
  const I = '/storage/emulated/0';
  ['Download', 'DCIM', 'DCIM/Camera', 'Documents', 'Music', 'Pictures', '.thumbnails'].forEach(x => dir(I + '/' + x));
  for (let i = 1; i <= 12; i++) file(`${I}/DCIM/Camera/IMG_${1000 + i}.jpg`, 2_400_000 + i * 1000);
  file(I + '/Download/setup.apk', 18_000_000); file(I + '/Download/archiv.zip', 4_000_000);
  file(I + '/Download/notiz.txt', null, 'Hallo Welt\nZeile 2'); file(I + '/Download/bericht.pdf', 800_000);
  file(I + '/Music/track.mp3', 7_000_000); file(I + '/.versteckt.cfg', null, 'x=1');
  dir('/storage/ABCD-1234/Filme'); file('/storage/ABCD-1234/Filme/drift.mp4', 900_000_000);
  for (let i = 0; i < 450; i++) file(`${I}/Documents/datei_${i}.txt`, null, 'text ' + i);
  window.__mockTree = T;
  const name = p => p.split('/').pop() || p;
  const parent = p => p.slice(0, p.lastIndexOf('/')) || '/';
  const entry = p => { const n = T[p]; const e = { n: name(p), p, d: n.d, s: n.d ? 0 : n.s, m: n.m || now, h: name(p).startsWith('.'), r: true, w: !p.startsWith('/system') }; if (n.d) e.c = Object.keys(n.k).length; return e; };
  const J = o => JSON.stringify(o);
  const kids = p => Object.keys(T[p].k).map(k => (p === '/' ? '' : p) + '/' + k);
  const walk = p => [p, ...(T[p].d ? kids(p).flatMap(walk) : [])];
  const uniq = (d, n) => { let t = d + '/' + n; if (!T[t]) return t; const i = n.lastIndexOf('.'); const b = i > 0 ? n.slice(0, i) : n, x = i > 0 ? n.slice(i) : ''; for (let k = 1; ; k++) { t = `${d}/${b} (${k})${x}`; if (!T[t]) return t; } };
  const rm = p => { for (const q of walk(p).reverse()) { delete T[q]; } delete T[parent(p)].k[name(p)]; };
  const cp = (s, t) => { const n = T[s]; add(t, n.d ? { d: true, k: {}, m: n.m } : { ...n }); if (n.d) for (const k of kids(s)) cp(k, t + '/' + name(k)); };
  const emit = e => setTimeout(() => window.__fxEvent && window.__fxEvent(e), 0);
  let seq = 1; const cancels = {};
  window.__calls = [];
  window.FX = {
    info: () => J({ ok: true, version: '1.0.0', sdk: 34, access: true, model: 'Test Gerät' }),
    hasAccess: () => window.__access !== false,
    requestAccess: () => { window.__calls.push(['requestAccess']); window.__access = true; emit({ ev: 'access', ok: true }); },
    volumes: () => J({ ok: true, vols: [
      { name: 'Interner Speicher', path: I, kind: 'intern', state: 'mounted', removable: false, total: 128e9, free: 40e9, r: true },
      { name: 'SD-Karte', path: '/storage/ABCD-1234', kind: 'sd', state: 'mounted', removable: true, total: 64e9, free: 61e9, r: true },
      { name: 'System (nur lesen)', path: '/', kind: 'system', state: 'mounted', removable: false, total: 0, free: 0, r: true }],
      quick: [{ name: 'Downloads', path: I + '/Download' }, { name: 'Kamera', path: I + '/DCIM' }] }),
    list: (p, hidden) => { if (!T[p] || !T[p].d) return J({ ok: false, err: 'Ordner existiert nicht: ' + p });
      return J({ ok: true, path: p, parent: parent(p), w: p !== '/', items: kids(p).filter(k => hidden || !name(k).startsWith('.')).map(entry) }); },
    stat: p => T[p] ? J({ ok: true, e: entry(p), canon: p }) : J({ ok: false, err: 'Nicht gefunden' }),
    readText: p => T[p] && T[p].text != null ? J({ ok: true, text: T[p].text }) : J({ ok: false, err: 'Binärdatei – kann nicht als Text geöffnet werden' }),
    writeText: (p, t) => { T[p].text = t; T[p].s = t.length; T[p].m = Date.now(); return J({ ok: true, e: entry(p) }); },
    mkdir: (par, n) => { n = n.trim(); if (!n) return J({ ok: false, err: 'Name darf nicht leer sein' }); if (n.includes('/')) return J({ ok: false, err: 'Name darf kein „/“ enthalten' }); const p = par + '/' + n; if (T[p]) return J({ ok: false, err: `„${n}“ gibt es schon` }); dir(p); return J({ ok: true, e: entry(p) }); },
    mkfile: (par, n) => { n = n.trim(); const p = par + '/' + n; if (T[p]) return J({ ok: false, err: `„${n}“ gibt es schon` }); file(p, 0, ''); T[p].text = ''; return J({ ok: true, e: entry(p) }); },
    rename: (p, n) => { n = n.trim(); const t = parent(p) + '/' + n; if (T[t]) return J({ ok: false, err: `„${n}“ gibt es schon` }); cp(p, t); rm(p); return J({ ok: true, e: entry(t) }); },
    task: (kind, a, b, c) => {
      const id = 't' + seq++; const paths = a.split('\n').filter(Boolean); window.__calls.push(['task', kind, paths, b, c]);
      setTimeout(() => {
        emit({ ev: 'task', id, type: 'progress', db: 1, tb: 2, di: 1, ti: 2, cur: 'x' });
        let res = { ok: true, done: 1, total: 1, errors: [] };
        if (cancels[id]) res = { ok: false, cancelled: true, err: 'Abgebrochen' };
        else if (kind === 'copy' || kind === 'move') { for (const p of paths) { if (kind === 'move' && parent(p) === b) continue; const t = uniq(b, name(p)); cp(p, t); if (kind === 'move') rm(p); } }
        else if (kind === 'delete') paths.forEach(rm);
        else if (kind === 'zip') file(b, 12345);
        else if (kind === 'unzip') dir(uniq(b, name(paths[0]).replace(/\.zip$/i, '')));
        else if (kind === 'size') { const all = walk(paths[0]); res = { ok: true, files: all.filter(x => !T[x].d).length, dirs: all.filter(x => T[x].d).length - 1, bytes: all.reduce((s, x) => s + (T[x].d ? 0 : T[x].s), 0) }; }
        else if (kind === 'search') { const terms = c.toLowerCase().split(/\s+/); let hits = 0; for (const p of walk(b).slice(1)) { const n = name(p).toLowerCase(); if ((paths[0] === '1' || !n.startsWith('.')) && terms.every(t => n.includes(t))) { hits++; emit({ ev: 'task', id, type: 'found', e: entry(p) }); } } res = { ok: true, hits, scanned: 1 }; }
        emit({ ev: 'task', id, type: 'done', res });
      }, 30);
      return id;
    },
    cancel: id => { cancels[id] = true; },
    thumb: (p, s) => { window.__calls.push(['thumb', p]); emit({ ev: 'thumb', p, src: 'data:image/svg+xml,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><rect width="10" height="10" fill="#4fc3f7"/></svg>') }); },
    open: (p, ch) => { window.__calls.push(['open', p, ch]); return J({ ok: true }); },
    share: ps => window.__calls.push(['share', ps]),
    copyText: t => window.__calls.push(['copyText', t]),
    toast: m => {},
    mime: p => /\.jpg$/.test(p) ? 'image/jpeg' : /\.txt$/.test(p) ? 'text/plain' : '*/*'
  };
})();
