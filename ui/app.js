/* 2H4Y // BLAUZAHN – Oberflaeche. Laeuft unveraendert in Android, Windows, auf dem ESP32 und im Browser. */
'use strict';
const VERSION = '1.0.1';
const SITE = 'https://orgoner-de.github.io/blauzahn/', FEED = SITE + 'version.json', FLASH = SITE + 'flash.html';
const $ = s => document.querySelector(s), esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';');
const ico = n => '<svg aria-hidden="true"><use href="#i-' + n + '"/></svg>';
const now = () => Date.now();

/* ---------- Einstellungen (bleiben bei Updates erhalten) ---------- */
const store = { get(k, d) { try { const v = JSON.parse(localStorage.getItem('bz.' + k)); return v == null ? d : v; } catch (e) { return d; } }, set(k, v) { try { localStorage.setItem('bz.' + k, JSON.stringify(v)); } catch (e) { } } };
const S = Object.assign({ le: true, br: true, anon: true, awake: true, autoUpd: true, sound: true, sort: 'sig', port: '' }, store.get('cfg', {}));
const save = () => store.set('cfg', S);
const nick = store.get('nick', {});

/* ---------- Verbindung zum Programm ---------- */
const H = {
  kind: window.BZ ? 'android' : window.chrome && chrome.webview ? 'windows' : window.BZ_ESP ? 'esp' : 'web',
  ready: false, bt: null, scanning: false, name: '',
  call(cmd, o) { const j = Object.assign({ cmd }, o); if (this.kind === 'android') BZ.call(JSON.stringify(j)); else if (this.kind === 'windows') chrome.webview.postMessage(j); },
  get native() { return this.kind === 'android' || this.kind === 'windows'; }
};
const ME = { android: 'Handy', windows: 'PC', esp: 'ESP32', web: 'Browser' }[H.kind];
let wanted = false, demo = null, ports = [];

window.onHost = m => {
  if (typeof m === 'string') m = JSON.parse(m);
  switch (m.ev) {
    case 'hello': H.ready = true; H.name = m.name || ''; H.version = m.version; H.bt = m.bt; showBt(); break;
    case 'bt': H.bt = m.bt; showBt(); break;
    case 'state': H.scanning = !!m.on; if (m.err) notice(m.err, m.fix ? m.fixLabel : '', () => H.call(m.fix)); paintScan(); break;
    case 'seen': for (const d of m.d) ingest('me', d); break;
    case 'ports': ports = m.l || []; if (dlgKind === 'esp') espDialog(); break;
    case 'esp': esp.status(m); break;
    case 'espLines': for (const l of m.l) esp.line(l); break;
    case 'pair': toast(m.ok ? 'Gekoppelt' : 'Koppeln hat nicht geklappt. ' + (m.msg || '')); { const d = devs.get(m.a); if (d && m.ok) { d.bonded = true; paintDetail(true); } } break;
    case 'saved': toast(m.ok ? 'Gespeichert' : m.msg || 'Nicht gespeichert'); break;
    case 'update': updProgress(m); break;
    case 'toast': toast(m.msg); break;
    case 'pause': radarOn = false; break;
    case 'resume': radarOn = true; kick(); break;
  }
};
if (H.kind === 'windows') chrome.webview.addEventListener('message', e => onHost(e.data));

function showBt() {
  const b = H.bt; if (!b) return hideNotice('bt');
  if (!b.has) return notice('Dieses Gerät hat kein Bluetooth. Du kannst trotzdem über einen ESP32 suchen.', 'ESP32 verbinden', openEsp, 'bt');
  if (!b.on) return notice('Bluetooth ist aus.', 'Einschalten', () => H.call('btOn'), 'bt');
  if (b.perm === false) return notice('Zum Suchen fehlt die Berechtigung für Geräte in der Nähe.', 'Erlauben', () => H.call('perm'), 'bt');
  if (b.loc === false) return notice('Android zeigt Bluetooth-Geräte nur, wenn der Standort eingeschaltet ist.', 'Standort einschalten', () => H.call('locOn'), 'bt');
  hideNotice('bt');
}

/* ---------- Geraete ---------- */
const devs = new Map(); let dirty = true, sel = null, filter = 'all', query = '';
const KEEP = 360, FRESH = 8000, GONE = 60000;
const fmtA = a => { a = String(a || '').replace(/[^0-9a-f]/gi, '').toUpperCase(); return a.length === 12 ? a.match(/../g).join(':') : ''; };

function ingest(src, m) {
  const a = fmtA(m.a); if (!a) return; const t = now(); let d = devs.get(a), nu = false;
  if (!d) {
    if (m.t === 'r') return; // Kurzmeldung ohne bekanntes Geraet
    if (devs.size > 1500) prune(t); let h = 2166136261; for (let i = 0; i < a.length; i++) h = Math.imul(h ^ a.charCodeAt(i), 16777619); // fester Winkel je Adresse
    d = { a, name: '', le: false, br: false, first: t, last: 0, n: 0, sm: -100, rs: {}, hist: [], ad: BT.parseAD(''), info: null, ang: ((h >>> 0) % 3600) / 3600 * Math.PI * 2, at: null, cod: 0 }; devs.set(a, d); nu = true;
  }
  let re = nu; if (m.k === 'br') { if (!d.br) { d.br = true; re = true; } } else if (m.k === 'le' && !d.le) { d.le = true; re = true; }
  if (m.at != null && m.at >= 0 && d.at !== m.at) { d.at = m.at; re = true; }
  if (m.c && m.c !== d.cod) { d.cod = m.c; re = true; }
  if (m.cn != null) d.cn = !!m.cn; if (m.b != null && d.bonded !== !!m.b) { d.bonded = !!m.b; }
  if (m.p && m.p !== d.p) { // neue Rohdaten: Namen und Dienste nie wieder verlieren
    d.p = m.p; const x = BT.parseAD(m.p), o = d.ad; if (!x.name) x.name = o.name; for (const u of o.u) if (x.u.indexOf(u) < 0 && x.u.length < 40) x.u.push(u); if (x.tx == null) x.tx = o.tx; if (x.app == null) x.app = o.app; if (!x.mfr.length) x.mfr = o.mfr; if (!x.sd.length) x.sd = o.sd; d.ad = x; re = true;
  }
  const nm = m.n || (m.nx ? BT.parseAD((1 + m.nx.length / 2).toString(16).padStart(2, '0') + '09' + m.nx).name : '') || d.ad.name; if (nm && nm !== d.name) { d.name = nm; re = true; }
  if (re) { d.info = BT.classify(d); d.find = (d.name + ' ' + (nick[a] || '') + ' ' + a + ' ' + d.info.ven + ' ' + d.info.what).toLowerCase(); }
  if (m.r > 20) { d.last = t; d.n++; d.unk = !Object.keys(d.rs).some(k => t - d.rs[k].t < 15000); } // 127 heisst: empfangen, aber ohne Staerke. Dann keinen Wert erfinden
  else if (m.r != null && m.r > -128) { d.unk = false;
    const q = d.rs[src] || (d.rs[src] = { r: m.r, t: 0 }); q.r = t - q.t > 6000 ? m.r : q.r + (m.r - q.r) * .3; q.t = t; d.last = t; d.n++;
    let best = -200; for (const k in d.rs) if (t - d.rs[k].t < 6000 && d.rs[k].r > best) best = d.rs[k].r; d.sm = best;
    const L = d.hist; if (!L.length || t - L[L.length - 1][0] > 400) { L.push([t, d.sm]); if (L.length > KEEP) L.splice(0, 60); }
  } else if (!d.last) d.last = 0;
  dirty = true; if (finder === d) finderHit();
}
function prune(t) { for (const [a, d] of devs) if (d !== sel && t - (d.last || d.first) > GONE) devs.delete(a); }
const title = d => nick[d.a] || d.name || '';
const label = d => title(d) || (d.info.what || d.info.ven || 'Unbekanntes Gerät');
const ago = t => { if (!t) return 'nicht in Reichweite'; const s = Math.round((now() - t) / 1000); return s < 9 ? 'gerade eben' : s < 60 ? 'vor ' + s + ' s' : s < 3600 ? 'vor ' + Math.floor(s / 60) + ' min' : 'vor ' + Math.floor(s / 3600) + ' h'; };
const vis = d => { if (!S.anon && !title(d) && d.info.cat !== 'tracker') return false; return filter === 'all' || (filter === 'le' ? d.le : filter === 'br' ? d.br : d.info.cat === filter); };

/* ---------- Liste: Zeilen werden wiederverwendet, umsortiert wird hoechstens alle 1,5 s ---------- */
const list = $('#list'), rows = new Map(); let lastSort = 0, hover = false;
list.addEventListener('pointerenter', e => { if (e.pointerType === 'mouse') hover = true; }); list.addEventListener('pointerleave', () => { hover = false; });
list.addEventListener('click', e => { const b = e.target.closest('.row'); if (b) open(devs.get(b.dataset.a)); });
function row(d) {
  let r = rows.get(d.a); if (r) return r; const li = document.createElement('li'); li.innerHTML = '<button class="row" data-a="' + d.a + '"><svg aria-hidden="true"><use/></svg><span><span class="n"></span><span class="s"></span></span><span class="sig"><b></b><i></i></span></button>';
  const b = li.firstChild; r = { li, b, use: b.querySelector('use'), n: b.querySelector('.n'), s: b.querySelector('.s'), v: b.querySelector('b'), i: b.querySelector('i'), c: {} }; rows.set(d.a, r); return r;
}
const put = (r, k, v, f) => { if (r.c[k] !== v) { r.c[k] = v; f(v); } };
const db = r => String(Math.round(r)).replace('-', '−');
const pct = r => Math.max(.03, Math.min(1, (r + 100) / 65));
function paintRow(d, t) {
  const r = row(d), old = t - d.last > FRESH, i = d.info, nm = title(d);
  put(r, 'cls', 'row' + (i.cat === 'tracker' ? ' tracker' : d.br ? ' br' : '') + (old ? ' old' : '') + (d === sel ? ' sel' : ''), v => r.b.className = v);
  put(r, 'use', '#i-' + i.cat, v => r.use.setAttribute('href', v));
  put(r, 'n', nm || label(d), v => r.n.textContent = v); put(r, 'an', !nm, v => r.n.classList.toggle('anon', v));
  const sub = nm ? [i.what, i.ven] : [i.ven && i.ven !== label(d) ? i.ven : '', d.a]; put(r, 's', (old && d.last ? 'zuletzt ' + ago(d.last) + ', ' : '') + (d.bonded ? 'gekoppelt, ' : '') + (sub.filter(Boolean).join(', ') || d.a), v => r.s.textContent = v);
  put(r, 'v', !d.last ? 'weg' : d.unk ? 'empfangen' : db(d.sm) + ' dBm', v => r.v.textContent = v); put(r, 'i', d.last && !old && !d.unk ? pct(d.sm).toFixed(2) : '0', v => r.i.style.setProperty('--v', v));
}
function paintList(force) {
  const t = now(); if (!force && !dirty && t - lastSort < 2500) return;
  const sortNow = force || t - lastSort > 1500, hold = hover && !force; // Maus ueber der Liste: Reihenfolge bleibt stehen, Neue kommen unten dazu
  let all = 0, sh = []; const cnt = { all: 0, le: 0, br: 0 };
  for (const d of devs.values()) { all++; if (!S.anon && !title(d) && d.info.cat !== 'tracker') continue; cnt.all++; if (d.le) cnt.le++; if (d.br) cnt.br++; cnt[d.info.cat] = (cnt[d.info.cat] || 0) + 1; if (vis(d) && (!query || d.find.indexOf(query) >= 0)) sh.push(d); }
  if (sortNow) {
    lastSort = t; const g = d => t - d.last > FRESH ? 1 : 0;
    sh.sort(S.sort === 'name' ? (a, b) => (title(a) ? 0 : 1) - (title(b) ? 0 : 1) || label(a).localeCompare(label(b), 'de') : S.sort === 'new' ? (a, b) => b.first - a.first : (a, b) => g(a) - g(b) || (Math.abs(b.sm - a.sm) > 3 ? b.sm - a.sm : a.first - b.first)); sh.length = Math.min(sh.length, 300); if (hold) { const o = new Map(); let k = 0; for (const li of list.children) o.set(li.firstChild.dataset.a, k++); sh.sort((a, b) => (o.has(a.a) ? o.get(a.a) : 1e6) - (o.has(b.a) ? o.get(b.a) : 1e6)); }
    let p = list.firstChild; const keep = new Set(); for (const d of sh) { paintRow(d, t); const li = rows.get(d.a).li; keep.add(li); if (li === p) p = p.nextSibling; else list.insertBefore(li, p); }
    while (p) { const n = p.nextSibling; if (!keep.has(p)) p.remove(); p = n; } if (rows.size > 600) for (const [a, r] of rows) if (!r.li.isConnected) rows.delete(a);
  } else for (const d of sh) if (rows.has(d.a) && rows.get(d.a).li.isConnected) paintRow(d, t);
  dirty = false; document.body.classList.toggle('has', !!all); let live = 0; for (const d of devs.values()) if (t - d.last < FRESH) live++;
  $('#count').innerHTML = !all ? 'Noch keine Geräte' : (cnt.all === 1 ? '1 Gerät' : cnt.all + ' Geräte') + ' <small>' + (all > cnt.all ? all - cnt.all + ' ohne Namen ausgeblendet, ' : '') + live + ' gerade in Reichweite</small>';
  chips(cnt); empty(all, sh.length);
}
let chipKey = '';
function chips(c) {
  const L = [['all', 'Alle'], ['le', 'Bluetooth LE'], ['br', 'Klassisch'], ...Object.entries(BT.CATS)].filter(([k]) => c[k] || k === 'all' || k === filter), key = filter + L.map(([k]) => k + (c[k] || 0)).join(); if (key === chipKey) return; chipKey = key;
  const box = $('#chips'), f = document.activeElement && document.activeElement.dataset ? document.activeElement.dataset.f : null; box.hidden = !c.all; box.innerHTML = L.map(([k, n]) => '<button data-f="' + k + '" aria-pressed="' + (k === filter) + '">' + n + '<b>' + (c[k] || 0) + '</b></button>').join(''); if (f) { const b = box.querySelector('[data-f="' + f + '"]'); if (b) b.focus(); }
}
$('#chips').addEventListener('click', e => { const b = e.target.closest('button'); if (b) { filter = b.dataset.f; paintList(true); list.scrollTop = 0; } });
let emptyKey = '';
function empty(all, shown) {
  const on = active(), k = shown ? 'none' : all ? 'filter' : on ? 'run' : H.kind === 'web' && !esp.on ? 'web' : 'idle'; if (k === emptyKey) return; emptyKey = k; const E = $('#empty'); E.hidden = k === 'none';
  E.innerHTML = k === 'filter' ? '<h2>Kein Treffer</h2><p>Zu Suche und Filter passt gerade nichts.</p><button class="plain" data-x="reset">Suche zurücksetzen</button>' :
    k === 'run' ? '<h2>Suche läuft</h2><p>Die ersten Geräte erscheinen meist nach wenigen Sekunden. Kopfhörer und Lautsprecher zeigen sich oft nur im Kopplungsmodus.</p>' :
      k === 'web' ? '<h2>Im Browser geht nur der ESP32</h2><p>Webseiten dürfen Bluetooth nicht frei durchsuchen. Verbinde einen ESP32 per USB oder nimm die App für Android oder Windows.</p><button class="plain" data-x="demo">Mit Beispielgeräten ansehen</button>' :
        k === 'idle' ? '<h2>Was funkt hier?</h2><p>Tippe auf „Scan starten“. Blauzahn hört auf Bluetooth LE und klassisches Bluetooth und sortiert die Geräte nach Nähe.</p><button class="plain" data-x="demo">Mit Beispielgeräten ansehen</button>' : '';
}
$('#empty').addEventListener('click', e => { const x = e.target.dataset.x; if (x === 'reset') { query = $('#q').value = ''; filter = 'all'; S.anon = true; save(); paintList(true); } else if (x === 'demo') startDemo(); });
$('#q').addEventListener('input', e => { query = e.target.value.trim().toLowerCase(); paintList(true); });
$('#sort').value = S.sort; $('#sort').addEventListener('change', e => { S.sort = e.target.value; save(); paintList(true); });

/* ---------- Radar: logarithmische Ringe, 30 Bilder/s nur waehrend der Suche ---------- */
const cv = $('#radar'), cx = cv.getContext('2d'), calm = matchMedia('(prefers-reduced-motion:reduce)').matches; let W = 0, Hh = 0, dpr = 1, radarOn = true, raf = 0, lastF = 0, hits = [];
new ResizeObserver(() => { dpr = Math.min(2, devicePixelRatio || 1); const b = cv.getBoundingClientRect(); W = b.width; Hh = b.height; cv.width = W * dpr; cv.height = Hh * dpr; draw(now()); }).observe(cv);
const RM = [1, 3, 10, 30], rad = m => Math.log(1 + m * 2.2) / Math.log(1 + 45 * 2.2);
function draw(t) {
  if (!W) return; const c = cx, X = W / 2, Y = Hh / 2, rx = X - 14, ry = Y - 14, R = Math.min(rx, ry), kx = Math.min(rx / R, 1.55), ky = Math.min(ry / R, 1.25); c.setTransform(dpr, 0, 0, dpr, 0, 0); c.clearRect(0, 0, W, Hh);
  const on = active(); if (on && !calm) { const a = t / 3200 * Math.PI * 2 % (Math.PI * 2); c.save(); c.translate(X, Y); c.scale(kx, ky); const g = c.createConicGradient ? c.createConicGradient(a - 1.1, 0, 0) : null; if (g) { g.addColorStop(0, 'rgba(31,224,255,0)'); g.addColorStop(.174, 'rgba(31,224,255,.24)'); g.addColorStop(.1751, 'rgba(31,224,255,0)'); c.fillStyle = g; c.beginPath(); c.arc(0, 0, R, 0, 7); c.fill(); } c.restore(); }
  c.lineWidth = 1; c.font = '500 13px Saira,"Segoe UI",sans-serif'; c.textBaseline = 'middle';
  for (const m of RM) { const r = rad(m) * R; c.strokeStyle = '#2d387c'; c.beginPath(); c.ellipse(X, Y, r * kx, r * ky, 0, 0, 7); c.stroke(); }
  c.strokeStyle = '#1f2860'; c.beginPath(); c.moveTo(X - R * kx, Y); c.lineTo(X + R * kx, Y); c.moveTo(X, Y - R * ky); c.lineTo(X, Y + R * ky); c.stroke();
  c.textAlign = 'center'; for (const m of RM) { const y = Y - rad(m) * R * ky; c.fillStyle = '#0b0f2a'; c.fillRect(X - 17, y - 8, 34, 16); c.fillStyle = '#a3adde'; c.fillText(m + ' m', X, y); }
  hits = []; const L = []; for (const d of devs.values()) if (d.last && !d.unk && t - d.last < GONE && vis(d) && (!query || d.find.indexOf(query) >= 0)) L.push(d); L.sort((a, b) => a.sm - b.sm);
  const boxes = []; for (const m of RM) boxes.push([X - 17, Y - rad(m) * R * ky, 34]); for (const d of L) {
    const goal = Math.min(1, rad(BT.meters(d.sm, d))); d.rr = d.rr == null ? goal : d.rr + (goal - d.rr) * .12; const r = d.rr * R, x = X + Math.cos(d.ang) * r * kx, y = Y + Math.sin(d.ang) * r * ky, al = Math.max(.18, 1 - Math.max(0, t - d.last - 4000) / GONE * 1.4), tr = d.info.cat === 'tracker'; hits.push([x, y, d]);
    c.globalAlpha = al; c.fillStyle = tr ? '#ffc640' : d.br ? '#ff4fc0' : '#1fe0ff'; const z = d === sel ? 8 : d.sm > -60 ? 6 : 4.5; c.beginPath(); if (tr) { c.moveTo(x, y - z * 1.3); c.lineTo(x + z * 1.3, y); c.lineTo(x, y + z * 1.3); c.lineTo(x - z * 1.3, y); } else c.arc(x, y, z, 0, 7); c.fill(); boxes.push([x - z, y, z * 2, d]);
    const age = t - d.first; if (age < 1600 && !calm) { c.globalAlpha = 1 - age / 1600; c.strokeStyle = c.fillStyle; c.lineWidth = 2; c.beginPath(); c.arc(x, y, z + age / 45, 0, 7); c.stroke(); }
    if (d === sel) { c.globalAlpha = 1; c.strokeStyle = '#edf0ff'; c.lineWidth = 2; c.beginPath(); c.arc(x, y, z + 5, 0, 7); c.stroke(); }
  }
  c.font = '500 14px Saira,"Segoe UI",sans-serif'; let k = 0; const Z = L.slice().reverse(); if (sel && Z.indexOf(sel) > 0) { Z.splice(Z.indexOf(sel), 1); Z.unshift(sel); }
  for (const d of Z) { if (k >= (W < 420 ? 6 : 14)) break; const n = title(d) || (d === sel || d.info.cat === 'tracker' ? label(d) : ''); if (!n) continue; const r = d.rr * R, x = X + Math.cos(d.ang) * r * kx, y = Y + Math.sin(d.ang) * r * ky, s = n.length > 20 ? n.slice(0, 19) + '…' : n, w = c.measureText(s).width, right = x + 12 + w < W - 4, bx = right ? x + 11 : x - 11 - w; if (bx < 2 || boxes.some(b => b[3] !== d && bx < b[0] + b[2] && bx + w > b[0] && Math.abs(y - b[1]) < 17)) continue; boxes.push([bx, y, w]); k++; c.globalAlpha = Math.max(.4, 1 - Math.max(0, t - d.last - 4000) / GONE); c.textAlign = 'left'; c.lineWidth = 4; c.strokeStyle = '#0b0f2a'; c.strokeText(s, bx, y); c.fillStyle = '#edf0ff'; c.fillText(s, bx, y); }
  c.globalAlpha = 1; c.fillStyle = '#edf0ff'; c.beginPath(); c.arc(X, Y, 3.5, 0, 7); c.fill();
}
function loop() { raf = 0; const t = now(); if (t - lastF > 32) { lastF = t; draw(t); } if (radarOn && !document.hidden && !finder && active()) raf = requestAnimationFrame(loop); }
const kick = () => { if (!raf) raf = requestAnimationFrame(loop); };
document.addEventListener('visibilitychange', kick);
cv.addEventListener('click', e => { const b = cv.getBoundingClientRect(), x = e.clientX - b.left, y = e.clientY - b.top; let m = 26, h = null; for (const [hx, hy, d] of hits) { const q = Math.hypot(hx - x, hy - y); if (q < m) { m = q; h = d; } } if (h) open(h); });
cv.addEventListener('pointermove', e => { const b = cv.getBoundingClientRect(), x = e.clientX - b.left, y = e.clientY - b.top; cv.style.cursor = hits.some(h => Math.hypot(h[0] - x, h[1] - y) < 16) ? 'pointer' : 'default'; });

/* ---------- Details ---------- */
const D = $('#detail'); let back = null;
function open(d) { if (!d) return; if (!sel) back = document.activeElement; sel = d; D.hidden = false; D.scrollTop = 0; dkey = ''; paintDetail(true); D.focus({ preventScroll: true }); dirty = true; paintList(true); if (!active()) draw(now()); if (H.kind === 'android') H.call('back', { on: true }); }
function close() { sel = null; D.hidden = true; paintList(true); draw(now()); if (back && back.isConnected) back.focus({ preventScroll: true }); if (H.kind === 'android') H.call('back', { on: false }); }
window.onBack = () => { if (finder) stopFinder(); else if ($('#dlg').open) $('#dlg').close(); else if (sel) close(); };
let dkey = '';
function paintDetail(force) {
  const d = sel; if (!d) return; const i = d.info, ad = d.ad, key = [d.a, d.p, d.name, nick[d.a], d.bonded, d.le, d.br, i.what, i.ven].join('|');
  if (key !== dkey || force) {
    if (D.contains(document.activeElement) && document.activeElement.id === 'nick' && !force) return; dkey = key;
    const kind = d.le && d.br ? 'Bluetooth LE und klassisch' : d.br ? 'Klassisches Bluetooth' : 'Bluetooth LE', R = [];
    R.push(['Adresse', d.a], ['Adressart', BT.addrKind(d)], ['Funkart', kind + (d.cn === false ? ', nur Sender' : '')]);
    if (i.ven) R.push(['Hersteller', esc(i.ven)]); if (ad.tx != null) R.push(['Sendeleistung', ad.tx + ' dBm']);
    if (i.beacon) R.push(['Funkbake', 'Major ' + i.beacon.major + ', Minor ' + i.beacon.minor + '<br><span class="hex">' + i.beacon.uuid + '</span>']);
    if (ad.u.length) R.push(['Dienste', '<ul>' + ad.u.map(u => { const n = BT.service(u), c = typeof u === 'string' ? u : '0x' + u.toString(16).padStart(4, '0').toUpperCase(); return '<li>' + (n ? esc(n) + ' <span class="hex">' + c + '</span>' : '<span class="hex">' + c + '</span>') + '</li>'; }).join('') + '</ul>']);
    if (d.cod) R.push(['Geräteklasse', '<span class="hex">0x' + d.cod.toString(16).padStart(6, '0') + '</span>']);
    for (const m of ad.mfr) R.push(['Herstellerdaten', esc(BT.company(m.id) || 'Kennung unbekannt') + ' <span class="hex">0x' + m.id.toString(16).padStart(4, '0').toUpperCase() + '<br>' + (m.d.match(/../g) || []).join(' ') + '</span>']);
    if (d.p) R.push(['Rohdaten', '<span class="hex">' + d.p.match(/.{1,2}/g).join(' ') + '</span>']);
    D.innerHTML = '<div class="dh"><div><h2>' + esc(label(d)) + '</h2><p>' + esc(title(d) && i.what ? i.what : BT.CATS[i.cat]) + (d.bonded ? ', gekoppelt' : '') + '</p></div><button class="x" data-x="close" aria-label="Schließen">' + ico('x') + '</button></div>' +
      (i.cat === 'tracker' ? '<div class="alert">Ein Schlüsselfinder oder Tracker in deiner Nähe. Gehört er nicht dir und taucht er an mehreren Orten auf, suche ihn mit „Orten“.</div>' : i.flags.length ? '<div class="alert">' + esc(i.flags.join('. ')) + '</div>' : '') +
      '<div class="big"><b id="dR"></b><span id="dM"></span></div><canvas id="spark"></canvas><p class="hint" id="dT"></p>' +
      '<div class="acts"><button class="go" data-x="find">Orten</button>' + (H.native && !d.bonded && (d.br || d.cn !== false) && !demo ? '<button class="plain" data-x="pair">' + (H.kind === 'windows' ? 'In Windows koppeln' : 'Koppeln') + '</button>' : '') + '<button class="plain" data-x="nick">' + (nick[d.a] ? 'Namen ändern' : 'Eigenen Namen geben') + '</button><button class="plain" data-x="copy">Adresse kopieren</button></div>' +
      '<form id="nf" hidden class="bar" style="padding:8px 0"><input id="nick" maxlength="40" aria-label="Eigener Name" placeholder="Zum Beispiel Küchenbox"><button class="go">Speichern</button></form><dl>' + R.map(r => '<dt>' + r[0] + '</dt><dd>' + r[1] + '</dd>').join('') + '</dl>';
  }
  const live = now() - d.last < FRESH; $('#dR').textContent = !d.last ? 'Kein Signal' : d.unk ? 'Empfangen' : db(d.sm) + ' dBm'; $('#dM').textContent = !d.last ? (d.bonded ? 'gekoppelt, aber nicht in Reichweite' : 'nicht in Reichweite') : d.unk ? 'Signalstärke unbekannt, deshalb nicht auf dem Radar' : live ? BT.near(BT.meters(d.sm, d)) : 'zuletzt ' + ago(d.last);
  const src = Object.keys(d.rs).filter(k => now() - d.rs[k].t < 10000); $('#dT').textContent = d.last ? 'Erstmals gesehen ' + new Date(d.first).toLocaleTimeString('de-DE') + ', ' + d.n + ' Pakete' + (src.length > 1 ? '. ' + ME + ' ' + db(d.rs.me.r) + ' dBm, ESP32 ' + db(d.rs.esp.r) + ' dBm' : src[0] === 'esp' && H.kind !== 'esp' ? ', empfangen vom ESP32' : '') : ''; spark(d);
}
function spark(d) {
  const c = $('#spark'); if (!c) return; const b = c.getBoundingClientRect(), r = Math.min(2, devicePixelRatio || 1); if (c.width !== Math.round(b.width * r)) { c.width = Math.round(b.width * r); c.height = Math.round(b.height * r); }
  const g = c.getContext('2d'), w = b.width, h = b.height, t = now(), span = 90000, y = v => 6 + (h - 12) * (1 - Math.max(0, Math.min(1, (v + 100) / 70))); g.setTransform(r, 0, 0, r, 0, 0); g.clearRect(0, 0, w, h); g.font = '500 12.5px Saira,sans-serif'; g.lineWidth = 1; for (const v of [-40, -60, -80]) { g.strokeStyle = '#1f2860'; g.beginPath(); g.moveTo(30, y(v)); g.lineTo(w, y(v)); g.stroke(); g.fillStyle = '#a3adde'; g.fillText(db(v), 0, y(v) + 4); }
  g.strokeStyle = d.info.cat === 'tracker' ? '#ffc640' : d.br ? '#ff4fc0' : '#1fe0ff'; g.lineWidth = 2; g.lineJoin = 'round'; g.beginPath(); let p = 0; for (const [q, v] of d.hist) { const x = 30 + (w - 30) * (1 - (t - q) / span); if (x < 30) continue; if (p && q - p < 9000) g.lineTo(x, y(v)); else g.moveTo(x, y(v)); p = q; } g.stroke();
}
D.addEventListener('click', e => {
  const b = e.target.closest('[data-x]'), d = sel; if (!b) return; const x = b.dataset.x;
  if (x === 'close') close(); else if (x === 'find') startFinder(d); else if (x === 'pair') H.call('pair', { a: d.a, k: d.br ? 'br' : 'le' }); else if (x === 'copy') copy(d.a);
  else if (x === 'nick') { $('#nf').hidden = false; $('#nick').value = nick[d.a] || d.name; $('#nick').focus(); $('#nick').select(); }
});
D.addEventListener('submit', e => { e.preventDefault(); const v = $('#nick').value.trim(); if (v) nick[sel.a] = v; else delete nick[sel.a]; store.set('nick', nick); sel.find += ' ' + v.toLowerCase(); paintDetail(true); paintList(true); toast(v ? 'Name gespeichert' : 'Name entfernt'); });
function copy(s) { const ok = () => toast('Kopiert'); if (navigator.clipboard && isSecureContext) navigator.clipboard.writeText(s).then(ok, old); else old(); function old() { const t = document.createElement('textarea'); t.value = s; document.body.append(t); t.select(); document.execCommand('copy'); t.remove(); ok(); } }

/* ---------- Orten: naeher = groesser, heller Ton, schneller ---------- */
let finder = null, fEl = null, ac = null, fTimer = 0, fBest = -200, fPrev = [];
function startFinder(d) {
  finder = d; fBest = -200; fPrev = []; fEl = document.createElement('div'); fEl.className = 'finder'; fEl.style.setProperty('--c', d.info.cat === 'tracker' ? 'var(--warn)' : d.br ? 'var(--br)' : 'var(--le)');
  fEl.innerHTML = '<h2>' + esc(label(d)) + '</h2><div class="orb"><b></b></div><p></p><div class="acts"><button class="plain" data-x="snd"></button><button class="go" data-x="end">Fertig</button></div>'; document.body.append(fEl); const snd = fEl.querySelector('[data-x=snd]'), sl = () => snd.textContent = S.sound ? 'Ton aus' : 'Ton an'; sl();
  fEl.addEventListener('click', e => { const x = e.target.dataset.x; if (x === 'end') stopFinder(); if (x === 'snd') { S.sound = !S.sound; save(); sl(); } }); fEl.querySelector('.go').focus();
  try { ac = ac || new (window.AudioContext || window.webkitAudioContext)(); ac.resume(); } catch (e) { } if (!active()) toggle(true); tickF(); finderHit();
}
function finderHit() { const d = finder, v = d.sm; fEl.querySelector('b').textContent = d.last && !d.unk ? db(v) : '–'; fEl.querySelector('.orb').style.setProperty('--v', pct(v).toFixed(2)); if (v > fBest) fBest = v; fPrev.push([now(), v]); while (fPrev.length && now() - fPrev[0][0] > 3500) fPrev.shift(); }
function tickF() {
  if (!finder) return; const d = finder, gone = now() - d.last > FRESH, k = pct(d.sm), dv = fPrev.length > 3 ? fPrev[fPrev.length - 1][1] - fPrev[0][1] : 0;
  fEl.querySelector('p').textContent = d.unk ? 'Dieses Gerät meldet gerade keine Signalstärke. Orten geht erst, wenn eine ankommt.' : gone ? 'Kein Signal. Geh ein Stück weiter und warte kurz.' : d.sm > -45 ? 'Ganz nah. Es liegt direkt vor dir.' : dv > 2.5 ? 'Wärmer, ' + BT.near(BT.meters(d.sm, d)) : dv < -2.5 ? 'Kälter, ' + BT.near(BT.meters(d.sm, d)) : 'Langsam bewegen, ' + BT.near(BT.meters(d.sm, d));
  if (!gone && !d.unk && S.sound && ac && ac.state === 'running') { const o = ac.createOscillator(), g = ac.createGain(), t = ac.currentTime; o.frequency.value = 420 + 900 * k; g.gain.setValueAtTime(.0001, t); g.gain.linearRampToValueAtTime(.18, t + .005); g.gain.exponentialRampToValueAtTime(.0001, t + .07); o.connect(g).connect(ac.destination); o.start(t); o.stop(t + .08); }
  fTimer = setTimeout(tickF, gone ? 1000 : 1150 - 1030 * k);
}
function stopFinder() { clearTimeout(fTimer); finder = null; if (fEl) fEl.remove(); fEl = null; if (ac) ac.suspend(); kick(); }

/* ---------- ESP32 als zweiter Empfaenger ---------- */
const esp = {
  on: false, via: '', info: null, busy: '', port: null, seq: 0, boot: 0,
  status(m) { this.busy = m.state === 'connecting' ? m.via || 'x' : ''; if (m.state === 'open') { this.on = true; this.via = m.via; this.quiet = setTimeout(() => { if (this.on && !this.info) toast('Verbunden, aber der ESP32 antwortet nicht. Ist die Blauzahn-Firmware drauf?'); }, 5000); if (!wanted && !demo) wanted = true; this.send({ cmd: 'hello' }); this.scan(wanted); } else if (m.state === 'closed') { this.on = false; this.info = null; clearTimeout(this.quiet); if (m.msg) toast(m.msg); if (!H.scanning) wanted = false; } paintEsp(); paintScan(); },
  line(l) { if (typeof l === 'string') { l = l.trim(); if (l[0] !== '{') return; try { l = JSON.parse(l); } catch (e) { return; } } if (l.t === 'd' || l.t === 'r') { if (wanted && !demo) ingest('esp', l); } else if (l.t === 'hi') { this.info = Object.assign(this.info || {}, l); clearTimeout(this.quiet); paintEsp(); if (dlgKind === 'esp') espDialog(); } else if (l.t === 'err') toast('ESP32: ' + l.m); },
  send(o) { const s = JSON.stringify(o); if (this.via === 'serial' && this.w) this.w.write(new TextEncoder().encode(s + '\n')).catch(() => { }); else if (this.via === 'self') fetch('/api/cmd', { method: 'POST', body: s }).then(r => r.json()).then(l => this.line(l)).catch(() => { }); else if (H.native) H.call('espSend', { line: s }); },
  scan(on) { this.send({ cmd: 'scan', on: on ? 1 : 0, le: S.le ? 1 : 0, br: S.br ? 1 : 0 }); },
  async serial() { // USB im Browser (Chrome, Edge)
    try {
      const p = this.port = await navigator.serial.requestPort(); this.status({ state: 'connecting', via: 'serial' }); await p.open({ baudRate: 115200, bufferSize: 16384 }); await p.setSignals({ dataTerminalReady: false, requestToSend: false }).catch(() => { }); this.w = p.writable.getWriter(); this.status({ state: 'open', via: 'serial' }); setTimeout(() => { this.send({ cmd: 'hello' }); if (wanted) this.scan(true); }, 1500);
      const rd = this.rd = p.readable.getReader(), td = new TextDecoder(); let buf = ''; for (; ;) { const { value, done } = await rd.read(); if (done) break; buf += td.decode(value, { stream: true }); let i; while ((i = buf.indexOf('\n')) >= 0) { this.line(buf.slice(0, i)); buf = buf.slice(i + 1); } if (buf.length > 9000) buf = ''; }
      this.status({ state: 'closed' });
    } catch (e) { if (e.name !== 'NotFoundError') this.status({ state: 'closed', msg: this.on ? 'USB-Verbindung getrennt' : 'Der Anschluss ließ sich nicht öffnen. Läuft noch ein anderes Programm darauf?' }); else { this.busy = ''; paintEsp(); } }
    finally { try { this.rd && this.rd.releaseLock(); this.w && this.w.releaseLock(); await this.port.close(); } catch (e) { } this.w = this.rd = null; }
  },
  async self() { // Oberflaeche kommt direkt vom ESP32
    let fail = 0; this.status({ state: 'open', via: 'self' }); wanted = true; this.scan(true); for (; ;) { try { const r = await fetch('/api/poll?s=' + this.seq, { cache: 'no-store' }), j = await r.json(); if (j.boot !== this.boot) { this.boot = j.boot; this.seq = 0; if (fail) this.scan(wanted); } else this.seq = j.seq; for (const l of j.l) this.line(l); if (fail > 3) hideNotice('net'); fail = 0; } catch (e) { if (++fail === 4) notice('Keine Verbindung zum ESP32. Bist du noch in seinem WLAN?', '', null, 'net'); } await new Promise(r => setTimeout(r, fail ? 1500 : 600)); }
  },
  close() { if (this.via === 'serial') { try { this.rd.cancel(); } catch (e) { } } else H.call('espClose'); }
};
function paintEsp() { const b = $('#bEsp'); b.classList.toggle('on', esp.on); $('#espLbl').textContent = esp.on ? (esp.info && fwNew(esp.info) ? 'ESP32 aktiv, Update da' : 'ESP32 aktiv') : esp.busy ? 'Verbinde …' : 'ESP32 verbinden'; b.setAttribute('aria-label', $('#espLbl').textContent); if (dlgKind === 'esp') espDialog(); emptyKey = ''; dirty = true; }
const fwNew = i => { const w = [VERSION, store.get('fw', '0')].reduce((a, b) => newer(b, a) ? b : a); return i.fw && newer(w, i.fw) ? w : ''; };
const openEsp = () => { if (H.native) H.call('ports'); espDialog(); };
$('#bEsp').addEventListener('click', openEsp);
function espDialog() {
  const i = esp.info; if (dlgKind === 'esp' && $('#dlgIn').contains(document.activeElement) && document.activeElement.tagName === 'INPUT') return;
  const head = '<p>Ein ESP32 ist ein zweiter Empfänger. Stell ihn in einen anderen Raum oder nutze ihn, wenn dein ' + (H.kind === 'windows' ? 'PC kein Bluetooth hat' : 'Gerät schlecht empfängt') + '.</p>'; let h = '';
  if (esp.on) {
    h = '<p><b>Verbunden</b> per ' + (esp.via === 'wifi' || esp.via === 'self' ? 'WLAN' : 'USB') + (i ? '. Chip ' + esc(i.chip) + ', Firmware ' + esc(i.fw) + (i.br ? '. Hört Bluetooth LE und klassisches Bluetooth.' : '. Dieser Chip hört nur Bluetooth LE.') : '. Warte auf Antwort …') + '</p>';
    if (i && fwNew(i)) h += '<p class="fw"><b>Firmware ' + esc(fwNew(i)) + ' ist da.</b> Spiel sie am PC über die Flash-Seite auf und lösche dabei nichts, dann bleiben deine WLAN-Daten erhalten.</p><div class="acts"><button class="plain" data-e="flash">Flash-Seite öffnen</button></div>';
    if (i && i.ssid) h += '<h3>WLAN des ESP32</h3><p>' + (i.wifi ? 'Netz „' + esc(i.ssid) + '“, im Browser erreichbar unter http://192.168.4.1' : 'Ausgeschaltet. Das spart Strom und verbessert den Empfang.') + '</p>' + (esp.via === 'usb' || esp.via === 'serial' ? '<div class="pair"><label>Netzname<input id="ws" maxlength="31" value="' + esc(i.ssid) + '"></label><label>Neues Passwort<input id="wp" maxlength="63" placeholder="mindestens 8 Zeichen" autocomplete="off"></label></div><div class="acts"><button class="plain" data-e="ap">WLAN-Daten speichern</button><button class="plain" data-e="wifi">' + (i.wifi ? 'WLAN ausschalten' : 'WLAN einschalten') + '</button></div>' : '');
    if (esp.via !== 'self') h += '<div class="acts"><button class="plain" data-e="off">Verbindung trennen</button></div>';
  } else {
    h = head + '<h3>Per USB</h3>';
    if (H.native) h += '<div class="ports">' + (ports.length ? ports.map(p => '<button class="plain" data-p="' + esc(p.id) + '"' + (esp.busy ? ' disabled' : '') + '><span>' + esc(p.name) + '</span><small>' + (p.esp ? 'wahrscheinlich ESP32' : esc(p.id)) + '</small></button>').join('') : '<p>Kein USB-Gerät gefunden. ' + (H.kind === 'android' ? 'Schließ den ESP32 mit einem OTG-Adapter an.' : 'Steck den ESP32 mit einem Datenkabel an.') + '</p>') + '</div><div class="acts"><button class="plain" data-e="ports">Neu suchen</button></div><h3>Per WLAN</h3><p>Verbinde dein Gerät mit dem Netz „BLAUZAHN-…“ (Passwort zuerst „blauzahn777“).</p><div class="acts"><button class="plain" data-e="net"' + (esp.busy ? ' disabled' : '') + '>Über WLAN verbinden</button></div>';
    else h += navigator.serial ? '<div class="acts"><button class="go" data-e="ser">USB-Anschluss wählen</button></div>' : '<p>Dieser Browser kann nicht auf USB zugreifen. Nimm Chrome oder Edge am PC oder die App.</p>';
    h += '<h3>Noch keine Firmware drauf?</h3><p>Die Flash-Seite spielt sie am PC in Chrome oder Edge auf, ohne Zusatzprogramm.</p><div class="acts"><button class="plain" data-e="flash">Flash-Seite öffnen</button></div>';
  }
  dialog('esp', 'ESP32 als Funk-Sensor', h);
}
function link(u) { if (H.native) H.call('open', { url: u }); else window.open(u, '_blank', 'noopener'); }

/* ---------- Dialoge ---------- */
let dlgKind = ''; const dlg = $('#dlg');
function dialog(k, t, h) { dlgKind = k; $('#dlgIn').innerHTML = '<div class="dh"><div><h2>' + t + '</h2></div><button class="x" data-e="close" aria-label="Schließen">' + ico('x') + '</button></div>' + h; if (!dlg.open) { dlg.showModal(); if (H.kind === 'android') H.call('back', { on: true }); } }
dlg.addEventListener('close', () => { dlgKind = ''; if (H.kind === 'android') H.call('back', { on: !!sel }); });
dlg.addEventListener('click', e => {
  if (e.target === dlg) return dlg.close(); const b = e.target.closest('button'); if (!b) return; if (b.dataset.p) { S.port = b.dataset.p; save(); return H.call('espOpen', { id: b.dataset.p }); }
  switch (b.dataset.e) {
    case 'close': dlg.close(); break; case 'ports': H.call('ports'); break; case 'net': H.call('espWifi'); break; case 'ser': esp.serial(); break; case 'off': esp.close(); break; case 'flash': link(FLASH); break;
    case 'wifi': esp.send({ cmd: 'wifi', on: esp.info.wifi ? 0 : 1 }); break;
    case 'ap': { const s = $('#ws').value.trim(), p = $('#wp').value; if (!s || /["\\]/.test(s + p) || p.length < 8 || /[^\x20-\x7e]/.test(s + p)) return toast('Name und Passwort brauchen einfache Zeichen, das Passwort mindestens 8.'); document.activeElement.blur(); esp.send({ cmd: 'ap', ssid: s, pass: p }); toast('WLAN-Daten gespeichert'); break; }
    case 'csv': exportCsv(); break; case 'json': exportJson(); break; case 'clear': devs.clear(); rows.clear(); list.textContent = ''; close(); dlg.close(); toast('Liste geleert'); break;
    case 'upd': checkUpdate(true); break; case 'doUpd': startUpdate(); break; case 'site': link(SITE); break; case 'demo': dlg.close(); demo ? stopDemo() : startDemo(); break;
  }
});
dlg.addEventListener('change', e => { const k = e.target.dataset.s; if (!k) return; S[k] = e.target.checked; save(); if (k === 'awake') H.call('awake', { on: S.awake }); if ((k === 'le' || k === 'br')) { if (!S.le && !S.br) { S[k === 'le' ? 'br' : 'le'] = true; save(); settings(); } if (wanted) toggle(true); } paintList(true); });
const sw = (k, t, d) => '<label class="sw"><span>' + t + (d ? '<small>' + d + '</small>' : '') + '</span><input type="checkbox" data-s="' + k + '"' + (S[k] ? ' checked' : '') + '></label>';
function settings() {
  dialog('set', 'Einstellungen', sw('le', 'Bluetooth LE suchen', 'Uhren, Tracker, Sensoren, Handys') + sw('br', 'Klassisches Bluetooth suchen', 'Lautsprecher, Kopfhörer, Autoradios, PCs') + sw('anon', 'Geräte ohne Namen zeigen', 'Tracker erscheinen immer') + (H.kind === 'android' ? sw('awake', 'Bildschirm beim Suchen anlassen') : '') + (H.kind !== 'esp' ? sw('autoUpd', 'Beim Start nach neuer Version sehen') : '') +
    '<h3>Geräteliste</h3><div class="acts"><button class="plain" data-e="csv">Als CSV speichern</button><button class="plain" data-e="json">Als JSON speichern</button><button class="plain" data-e="clear">Liste leeren</button></div>' +
    (H.kind !== 'esp' ? '<h3>Version ' + VERSION + '</h3><div id="upd">' + updHtml() + '</div>' : '<h3>Version ' + VERSION + '</h3><p>Neue Firmware kommt über die Flash-Seite: orgoner-de.github.io/blauzahn</p>') + '<div class="acts"><button class="plain" data-e="demo">' + (demo ? 'Beispielgeräte beenden' : 'Beispielgeräte zeigen') + '</button></div><p class="made">Hergestellt von 2h4ycompany</p>');
}
$('#bSet').addEventListener('click', settings);

/* ---------- Update ---------- */
let upd = { state: 'idle' }; const newer = (a, b) => { a = String(a).split('.').map(Number); b = String(b).split('.').map(Number); for (let i = 0; i < 3; i++) if ((a[i] || 0) !== (b[i] || 0)) return (a[i] || 0) > (b[i] || 0); return false; };
function updHtml() {
  const u = upd; if (u.state === 'check') return '<p>Suche nach neuer Version …</p>'; if (u.state === 'load') return '<p>Lade Version ' + esc(u.f.version) + ' …</p><progress max="100" value="' + (u.pct || 0) + '"></progress>';
  if (u.state === 'new') return '<p><b>Version ' + esc(u.f.version) + ' ist da.</b> ' + esc((u.f.notes || []).join(' ')) + '</p><div class="acts"><button class="go" data-e="doUpd">' + (H.native ? 'Jetzt aktualisieren' : 'Seite neu laden') + '</button></div><p>Einstellungen und eigene Namen bleiben erhalten.</p>';
  return (u.msg ? '<p>' + esc(u.msg) + '</p>' : '') + '<div class="acts"><button class="plain" data-e="upd">Nach Update suchen</button><button class="plain" data-e="site">Projektseite öffnen</button></div>';
}
function setUpd(u) { upd = u; $('#updDot').hidden = u.state !== 'new'; const e = $('#upd'); if (e && dlgKind === 'set') e.innerHTML = updHtml(); }
async function checkUpdate(manual) {
  if (upd.state === 'load') return; setUpd({ state: 'check' });
  try { const r = await fetch(FEED + '?t=' + now(), { cache: 'no-store' }); if (!r.ok) throw 0; const f = await r.json(); store.set('updAt', now()); if (/^[\d.]+$/.test(f.firmware)) store.set('fw', f.firmware); if (newer(f.version, H.version || VERSION)) { setUpd({ state: 'new', f }); if (!manual && $('#notice').hidden) notice('Version ' + f.version + ' ist da.', 'Ansehen', () => { settings(); hideNotice('upd'); }, 'upd'); } else setUpd({ state: 'idle', msg: 'Du hast die neueste Version.' }); }
  catch (e) { setUpd({ state: 'idle', msg: manual ? 'Keine Verbindung zum Update-Server. Prüfe dein Internet.' : '' }); }
}
function startUpdate() { const f = upd.f, p = f[H.kind]; if (!H.native) return location.reload(); if (!p) return link(SITE); setUpd({ state: 'load', f, pct: 0 }); H.call('update', { url: p.url, sha256: p.sha256, version: f.version }); }
function updProgress(m) { if (upd.state !== 'load') return; if (m.err) { const f = upd.f; setUpd({ state: 'new', f }); toast(m.err); } else if (m.done) { const f = upd.f; setUpd({ state: 'new', f }); } else { upd.pct = m.pct; const p = document.querySelector('#upd progress'); if (p) p.value = m.pct; } }

/* ---------- Speichern ---------- */
const stamp = () => { const d = new Date(), z = n => String(n).padStart(2, '0'); return d.getFullYear() + '-' + z(d.getMonth() + 1) + '-' + z(d.getDate()) + '_' + z(d.getHours()) + z(d.getMinutes()); };
function saveFile(name, mime, text) { if (!devs.size) return toast('Es gibt noch nichts zu speichern'); if (H.native) return H.call('save', { name, mime, text }); const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([text], { type: mime })); a.download = name; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 5000); }
const flat = d => ({ adresse: d.a, name: title(d), art: d.info.what || BT.CATS[d.info.cat], hersteller: d.info.ven, funk: d.le && d.br ? 'LE+Klassisch' : d.br ? 'Klassisch' : 'LE', signal_dbm: d.last && !d.unk ? Math.round(d.sm) : '', entfernung_ca_m: d.last && !d.unk ? +BT.meters(d.sm, d).toFixed(1) : '', zuerst: new Date(d.first).toISOString(), zuletzt: d.last ? new Date(d.last).toISOString() : '', pakete: d.n, gekoppelt: d.bonded ? 'ja' : 'nein', dienste: d.ad.u.map(u => typeof u === 'string' ? u : '0x' + u.toString(16)).join(' '), rohdaten: d.p || '' });
function exportCsv() { const L = [...devs.values()].map(flat); if (!L.length) return toast('Es gibt noch nichts zu speichern'); const q = v => { v = String(v); if (/^[=+@\t\r]/.test(v) || (/^-/.test(v) && isNaN(v))) v = "'" + v; return '"' + v.replace(/"/g, '""') + '"'; }; saveFile('blauzahn_' + stamp() + '.csv', 'text/csv', '\ufeff' + [Object.keys(L[0]).join(';'), ...L.map(o => Object.values(o).map(q).join(';'))].join('\r\n')); }
function exportJson() { saveFile('blauzahn_' + stamp() + '.json', 'application/json', JSON.stringify([...devs.values()].map(flat), null, 1)); }

/* ---------- Beispielgeraete ---------- */
const DEMO = [['41:42:9E:1B:77:01', 'BT SPEAKER', 'br', -48, { c: 0x240414 }], ['41:42:5B:10:44:A1', 'JBL Flip 5', 'br', -61, { c: 0x240414 }], ['5A:11:09:C3:2D:7E', '', 'le', -66, { at: 1, p: '02011a0bff4c001006031e2ab4c718' }], ['D4:8A:3B:55:90:12', '', 'le', -72, { at: 1, cn: 1, p: '1eff4c00121910' + 'a7'.repeat(22) + '0100' }], ['F0:99:19:22:AB:03', 'Mi Smart Band 7', 'le', -55, { at: 1, cn: 1, p: '02010603020d180bff5701020304050607' }], ['A4:C1:38:0B:7F:21', 'ATC_0B7F21', 'le', -78, { at: 0, p: '0201060302' + '1a18' }], ['AC:80:0A:71:09:5B', 'WH-1000XM5', 'br', -70, { c: 0x240418 }], ['C8:47:8C:00:12:AA', 'LE-Bose QC', 'le', -69, { at: 1, p: '0303befe05ff9e000142' }], ['3C:71:BF:4E:5D:60', 'ESP32-Werkstatt', 'le', -41, { at: 0, cn: 1, p: '020106' }], ['8C:79:F5:91:C2:0F', '[TV] Wohnzimmer', 'br', -76, { c: 0x08043c }], ['41:72:0C:D9:E1:88', '', 'le', -84, { at: 1, p: '1eff0600010920027c' + '5e'.repeat(22) }], ['E1:5B:90:3A:77:14', '', 'le', -88, { at: 1, p: '03035afd' }]];
function startDemo() { if (demo) return; if (active()) toggle(false); devs.clear(); rows.clear(); list.textContent = ''; const t0 = now(); demo = setInterval(() => { const t = (now() - t0) / 1000; DEMO.forEach(([a, n, k, r, o], i) => { if (t > i * .45 && Math.random() < .6) ingest('me', Object.assign({ a, n, k, r: Math.round(r + 6 * Math.sin(t / 5 + i * 2) + Math.random() * 5 - 2.5) }, o)); }); }, 260); notice('Das sind erfundene Beispielgeräte.', 'Beenden', stopDemo, 'demo'); paintScan(); }
function stopDemo() { clearInterval(demo); demo = null; devs.clear(); rows.clear(); list.textContent = ''; if (sel) close(); hideNotice('demo'); paintScan(); paintList(true); draw(now()); }

/* ---------- Start/Stopp ---------- */
const active = () => !!demo || H.scanning || (wanted && esp.on);
function toggle(on) {
  if (on && demo) stopDemo(); if (on && !H.native && !esp.on) return openEsp(); wanted = on;
  if (H.native) { if (on) H.call('scan', { on: true, le: S.le, br: S.br }); else H.call('scan', { on: false }); } if (esp.on) esp.scan(on); paintScan();
}
$('#bScan').addEventListener('click', () => { if (demo) stopDemo(); else toggle(!active()); });
function paintScan() { const a = active(), b = $('#bScan'); b.textContent = a ? 'Scan stoppen' : 'Scan starten'; b.classList.toggle('on', a); emptyKey = ''; dirty = true; paintList(true); kick(); }
let nKey = '', nFn = null; function notice(t, b, fn, k) { nKey = k || 'x'; nFn = fn; const n = $('#notice'); n.hidden = false; n.firstElementChild.textContent = t; n.lastElementChild.textContent = b || 'OK'; }
function hideNotice(k) { if (!k || nKey === k) { $('#notice').hidden = true; nKey = ''; } }
$('#notice button').addEventListener('click', () => { const f = nFn, k = nKey; if (!f || k === 'x') hideNotice(); if (f) f(); });
let tT = 0; function toast(m) { const t = $('#toast'); t.textContent = m; if (t.showPopover) { try { t.hidePopover(); } catch (e) { } try { t.popover = 'manual'; t.showPopover(); } catch (e) { } } t.classList.add('on'); clearTimeout(tT); tT = setTimeout(() => t.classList.remove('on'), 3200); }
document.addEventListener('keydown', e => { if (e.key === 'Escape' && !dlg.open) onBack(); else if (e.key === '/' && !/INPUT|SELECT|TEXTAREA/.test(document.activeElement.tagName)) { e.preventDefault(); $('#q').focus(); } });
setInterval(() => { if (document.hidden) return; paintList(); if (sel && !finder) paintDetail(); }, 500);
window.onOui = () => { for (const d of devs.values()) d.info = BT.classify(d); dirty = true; };
if (H.kind !== 'esp') setTimeout(() => { const s = document.createElement('script'); s.src = 'data/oui.js'; document.body.append(s); }, 300);

paintScan(); paintEsp(); if (document.fonts) document.fonts.ready.then(() => draw(now()));
if (H.native) { H.call('hello'); H.call('awake', { on: S.awake }); } if (H.kind === 'esp') esp.self();
if (S.autoUpd && H.kind !== 'esp' && now() - store.get('updAt', 0) > 6 * 3600e3) setTimeout(() => checkUpdate(false), 2500);
