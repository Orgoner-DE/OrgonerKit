'use strict';
const $ = (s, r = document) => r.querySelector(s), S = { cams: [], devices: [], settings: {} }; let tab = 'live', focus = null, players = new Map(), tiles = new Map();
function el(tag, a = {}, ...kids) { const e = document.createElement(tag); for (const [k, v] of Object.entries(a)) k.startsWith('on') ? e.addEventListener(k.slice(2), v) : k in e && k !== 'list' ? e[k] = v : e.setAttribute(k, v); e.append(...kids.flat().filter(x => x != null)); return e; }
async function api(p, d, raw) { let r; try { r = await (await fetch('/api/' + p, { method: 'POST', body: raw || JSON.stringify(d || {}) })).json(); } catch { throw Error('Das Programm antwortet nicht. Bitte neu starten.'); } if (r && r.error) throw Error(r.error); return r; }
let tt; function toast(m, bad) { const t = $('#toast'); t.textContent = m; t.className = 'on' + (bad ? ' err' : ''); clearTimeout(tt); tt = setTimeout(() => t.className = '', bad ? 6000 : 3000); }
const run = f => async (...a) => { try { return await f(...a); } catch (e) { toast(e.message, true); } };
const busy = async (b, txt, f) => { const o = b.textContent; b.disabled = true; b.textContent = txt; try { return await f(); } finally { b.disabled = false; b.textContent = o; } };
async function load() { Object.assign(S, await api('state')); showUpd(S.update); }

/* ---------- Live ---------- */
function live() {
  const box = $('#live'); $('#fix').hidden = $('#tvb').hidden = !S.cams.length;
  if (!S.cams.length) { for (const id of [...players.keys()]) drop(id); box.replaceChildren(el('div', { className: 'empty' }, el('h1', {}, 'Noch keine Kamera'), el('p', {}, 'HomeCenter sucht dein WLAN nach Hama- und anderen IP-Kameras ab. Du brauchst nur Benutzername und Passwort der Kamera.'), el('button', { className: 'btn main', onclick: () => camDlg() }, 'Kameras suchen'))); return; }
  let g = $('.grid', box); if (!g) { g = el('div', { className: 'grid' }); box.replaceChildren(g); }
  const ids = S.cams.map(c => c.Id); for (const id of [...tiles.keys()]) if (!ids.includes(id)) drop(id);
  if (focus && !ids.includes(focus)) focus = null;
  const n = S.cams.length, cols = S.settings.Columns || (innerWidth < 700 ? 1 : Math.ceil(Math.sqrt(n))); g.style.gridTemplateColumns = `repeat(${focus ? 1 : Math.min(cols, n)},minmax(0,1fr))`;
  S.cams.forEach(c => { if (!tiles.has(c.Id)) tiles.set(c.Id, tile(c)); const t = tiles.get(c.Id); if (g.children[ids.indexOf(c.Id)] !== t.el) g.insertBefore(t.el, g.children[ids.indexOf(c.Id)] || null); t.el.classList.toggle('foc', focus === c.Id); t.el.hidden = !!focus && focus !== c.Id; t.focBtn.textContent = focus === c.Id ? 'Zurück' : 'Groß'; if (t.ptz) t.ptz.hidden = focus !== c.Id; if (focus !== c.Id) t.zoom(1); });
  sync();
}
function sync() { // nur laufen lassen, was man sieht
  const vis = tab === 'live' && !document.hidden, G = window.Guard;
  for (const c of S.cams) { const see = vis && (!focus || focus === c.Id), on = see || (G && G.on(c.Id)), want = see && (S.settings.Hd || focus === c.Id || S.cams.length < 3) ? 'main' : 'sub', p = players.get(c.Id), t = tiles.get(c.Id); if (!t) continue; if (on && !p) { const np = new Player(c, t.cv, x => t.state(x), want); players.set(c.Id, np); if (t.sound) np.setSound(true); } else if (!on && p) { p.close(); players.delete(c.Id); } else if (p) p.prefer(want); if (G) G.attach(c, players.get(c.Id), t); if (window.Spec) Spec.attach(c, players.get(c.Id), t); if (window.Hud) Hud.attach(c, players.get(c.Id), t); }
}
function drop(id) { players.get(id)?.close(); players.delete(id); tiles.get(id)?.el.remove(); tiles.delete(id); }
function tile(c) {
  const t = { sound: false }; const dot = el('i', { className: 'dot' }), stat = el('span', { className: 'stat' }), rec = el('span', { className: 'rec' }), msg = el('div', { className: 'msg' }, el('p', {}, 'Verbinde …')); t.cv = el('canvas');
  const btn = (x, f, o = {}) => el('button', { className: 'btn', onclick: run(f), ...o }, x);
  const snd = btn('Ton', async () => { t.sound = !t.sound; if (t.sound) for (const o of tiles.values()) if (o !== t && o.sound) o.mute(); players.get(c.Id)?.setSound(t.sound); snd.classList.toggle('on', t.sound); }, { hidden: true, name: 'snd' }); t.mute = () => { t.sound = false; snd.classList.remove('on'); players.get(c.Id)?.setSound(false); };
  const rb = btn('Aufnehmen', async () => { const on = !c.Rec, r = await api('rec', { id: c.Id, on }); c.Rec = on; c.RecSince = Date.now(); t.tick(); if (!on) toast(r.file ? 'Gespeichert: ' + r.file : 'Aufnahme beendet, es kam noch kein Bild an'); }, { name: 'rec' });
  t.focBtn = btn('Groß', () => { focus = focus === c.Id ? null : c.Id; live(); });
  t.el = el('div', { className: 'tile', ondblclick: e => { if (e.target.closest('button')) return; focus = focus === c.Id ? null : c.Id; live(); } }, t.cv, msg,
    el('div', { className: 'hud' }, dot, el('b', {}, c.Name), rec, stat),
    el('div', { className: 'bar' }, t.focBtn, btn('Foto', async () => { if (!players.get(c.Id)?.pic) throw Error('Noch kein Bild da'); const b = await new Promise(r => (t.fxcv || t.cv).toBlob(r, 'image/jpeg', .95)); toast('Foto gespeichert: ' + (await api('snap?name=' + encodeURIComponent(c.Name), 0, b)).file); }, { name: 'foto' }), rb, snd, btn('Spezial', () => Spec.open(c)), btn('Funk-Check', () => radio(c)), btn('Vollbild', () => document.fullscreenElement ? document.exitFullscreen() : t.el.requestFullscreen()), btn('Bearbeiten', () => camDlg(c))));
  if (c.Ptz) { const mv = (x, y, z) => { const go = run(() => api('ptz', { id: c.Id, x, y, z })), stop = run(() => api('ptz', { id: c.Id, x: 0, y: 0, z: 0 })); return { onpointerdown: e => { e.target.setPointerCapture(e.pointerId); go(); }, onpointerup: stop, onpointercancel: stop }; }, b = (s, l, x, y, z) => el('button', { className: 'btn', 'aria-label': l, title: l, ...mv(x, y, z) }, s); t.ptz = el('div', { className: 'ptz', hidden: true }, b('−', 'Zoom raus', 0, 0, -.5), b('▲', 'Hoch', 0, .5, 0), b('+', 'Zoom rein', 0, 0, .5), b('◀', 'Links', -.5, 0, 0), el('span'), b('▶', 'Rechts', .5, 0, 0), el('span'), b('▼', 'Runter', 0, -.5, 0)); t.el.append(t.ptz); }
  // Digitalzoom mit Mausrad in der Einzelansicht
  let z = 1, px = 0, py = 0, dr = null; const app = t.app = () => { const v = z === 1 ? '' : `translate(${px}px,${py}px) scale(${z})`; t.cv.style.transform = v; if (t.fxcv) t.fxcv.style.transform = v; }; t.zoom = v => { z = v; if (z === 1) px = py = 0; app(); };
  t.el.addEventListener('wheel', e => { if (focus !== c.Id) return; const nz = Math.min(8, Math.max(1, z * (e.deltaY < 0 ? 1.25 : .8))), r = t.el.getBoundingClientRect(), mx = e.clientX - r.left - r.width / 2, my = e.clientY - r.top - r.height / 2; px = mx - (mx - px) * nz / z; py = my - (my - py) * nz / z; t.zoom(nz < 1.05 ? 1 : nz); }, { passive: true });
  t.cv.addEventListener('pointerdown', e => { if (z > 1) { dr = [e.clientX - px, e.clientY - py]; t.cv.setPointerCapture(e.pointerId); } }); t.cv.addEventListener('pointermove', e => { if (dr) { px = e.clientX - dr[0]; py = e.clientY - dr[1]; app(); } }); t.cv.addEventListener('pointerup', () => dr = null);
  t.tick = () => { rb.textContent = c.Rec ? 'Stopp' : 'Aufnehmen'; rb.classList.toggle('on', !!c.Rec); if (c.Rec) { const s = Math.max(0, Date.now() - c.RecSince) / 1000 | 0; rec.textContent = `● REC ${s / 60 | 0}:${String(s % 60).padStart(2, '0')}`; } else rec.textContent = ''; };
  t.state = p => {
    const s = p.st, ok = s.state === 'live' && !p.err; dot.className = 'dot ' + (ok ? 'live' : s.state === 'getrennt' || s.state === 'gesperrt' || p.err ? 'bad' : ''); const h = p.cv.height;
    stat.replaceChildren(...(ok && p.pic ? [`${Math.round(p.lat + (s.lag || 0))} ms im PC`, el('span', { className: 'x' }, ` · ${Math.round(s.fps)} B/s · ${h}p · ${(s.kbps / 1000).toFixed(1)} Mbit/s${p.q === 'sub' ? ' · klein' : ''}`)] : []));
    snd.hidden = !p.cfg?.audio; msg.hidden = ok && p.pic; const m = p.err || s.err; msg.replaceChildren(el('p', {}, m || (s.state === 'live' ? 'Warte auf das erste Bild …' : s.state === 'repariert' ? 'Verbindung wird repariert …' : 'Verbinde …')), ...(s.state === 'gesperrt' || s.state === 'getrennt' || p.err ? [el('button', { className: 'btn main', onclick: () => fixCams([c]) }, 'Reparieren')] : []));
    if (s.rec !== undefined && s.q === 'main' && s.rec !== !!c.Rec) { c.Rec = s.rec; c.RecSince = Date.now(); } t.tick();
  };
  t.tick(); return t;
}
const TIP = { stark: 'Die Funkstrecke ist gut. Modus „Automatisch“ oder „Turbo“ passt.', mittel: 'Brauchbar, aber mit Schwankungen. „Automatisch“ schaltet bei Bedarf auf den kleineren Stream.', schwach: 'Zu schwach für ruhiges Bild. Stell die Kamera auf „Weite Strecke“, setz einen WLAN-Repeater auf halben Weg oder richte die Antenne neu aus. Durch Wände trägt 2,4 GHz weiter als 5 GHz.', aus: 'Die Kamera antwortet nicht auf Ping. Entweder ist sie aus, oder sie blockt Pings (dann ist das Ergebnis ohne Aussage).' };
async function radio(c) { const d = $('#dlg'); d.replaceChildren(el('h2', {}, 'Funk-Check: ' + c.Name), el('p', { className: 'mut' }, 'Messe 25 Pakete …')); d.showModal(); try { const r = await api('radio', { id: c.Id }); d.replaceChildren(el('h2', {}, `Funk-Check: ${c.Name}`), el('p', { className: 'note' + (r.grade === 'stark' ? ' ok' : r.grade === 'schwach' || r.grade === 'aus' ? ' err' : '') }, `Verbindung: ${r.grade}\nLaufzeit ${r.avg} ms (max. ${r.max} ms), Schwankung ${r.jitter} ms, Verlust ${r.loss} %`), el('p', {}, TIP[r.grade]), acts(el('button', { className: 'btn', onclick: () => radio(c) }, 'Nochmal messen'), el('button', { className: 'btn main', onclick: () => d.close() }, 'Fertig'))); } catch (e) { d.close(); toast(e.message, true); } }

/* ---------- Reparieren ---------- */
async function fixCams(list) {
  const d = $('#dlg'), body = el('div'), done = el('button', { className: 'btn main', onclick: () => d.close() }, 'Fertig'); done.hidden = true;
  d.replaceChildren(el('h2', {}, 'Verbindung reparieren'), body, acts(done)); if (!d.open) d.showModal();
  for (const c of list) {
    const ul = el('ul', { className: 'steps' }), n = el('p', { className: 'note' }, 'Prüfe Adresse, Login und Bild. Das kann bis zu einer Minute dauern …'), box = el('div', {}, el('h3', { style: 'margin:0 0 6px' }, c.Name), ul, n); body.append(box);
    const go1 = async () => {
      n.className = 'note'; n.textContent = 'Prüfe Adresse, Login und Bild. Das kann bis zu einer Minute dauern …'; box.querySelector('form')?.remove();
      try {
        const p = players.get(c.Id), r = await api('repair', { id: c.Id, noH265: !!(p && p.err && p.cfg && p.cfg.codec === 'h265') }); ul.replaceChildren(...r.steps.map(s => el('li', { className: s.ok ? '' : 'no' }, s.text)));
        n.className = 'note ' + (r.ok ? 'ok' : 'err'); n.textContent = r.ok ? 'Läuft wieder. Name, Passwort und Einstellungen sind unverändert.' : r.info || 'Das ließ sich nicht automatisch beheben.';
        if (r.need === 'pass') { const u = inp(c.User || 'admin'), w = inp('', { type: 'password', autocomplete: 'new-password' }), f = el('form', { onsubmit: async e => { e.preventDefault(); try { await api('cam/login', { id: c.Id, user: u.value, pass: w.value }); c.User = u.value; await go1(); } catch (x) { n.textContent = x.message; } } }, el('div', { className: 'two' }, F('Benutzername', u), F('Passwort', w)), el('button', { className: 'btn main', type: 'submit' }, 'Speichern und reparieren')); box.append(f); w.focus(); }
      } catch (e) { n.className = 'note err'; n.textContent = e.message; }
    };
    await go1();
  }
  done.hidden = false; await run(load)(); for (const c of list) drop(c.Id); live(); if (window.padsRefresh) padsRefresh();
}

/* ---------- Dialoge ---------- */
const acts = (...b) => el('div', { className: 'act' }, b); const F = (l, i) => el('label', { className: 'f' }, el('span', {}, l), i);
const inp = (v = '', o = {}) => el('input', { type: 'text', value: v, spellcheck: false, autocomplete: 'off', ...o }); const sel = (v, m) => { const s = el('select', {}, Object.entries(m).map(([k, t]) => el('option', { value: k }, t))); s.value = v; return s; };
function camDlg(c) {
  const d = $('#dlg'), n = c || { Mode: 'auto', Audio: true }; let extra = { Onvif: n.Onvif || '', Profile: n.Profile || '', Ptz: n.Ptz || '' }, onvifHint = '';
  let h0 = ''; try { const u = new URL(n.Url.replace(/^rtsp/i, 'http')); h0 = u.hostname; } catch { }
  const host = inp(h0, { placeholder: '192.168.178.40' }), user = inp(n.User || '', { placeholder: 'oft admin' }), pass = inp('', { type: 'password', placeholder: n.HasPass ? 'gespeichert' : '', autocomplete: 'new-password' }), name = inp(n.Name || '', { placeholder: 'z. B. Einfahrt' }), url = inp(n.Url || '', { placeholder: 'rtsp://…' }), sub = inp(n.Sub || '', { placeholder: 'optional, für schwaches WLAN' });
  const mode = sel(n.Mode, { auto: 'Automatisch (empfohlen)', turbo: 'Turbo – geringste Verzögerung, gutes WLAN nötig', weit: 'Weite Strecke – kleiner Stream, 0,3 s Puffer' }), aud = el('input', { type: 'checkbox', checked: n.Audio !== false });
  const note = el('p', { className: 'note', hidden: true }), list = el('div', { className: 'list', hidden: true }), say = (m, k) => { note.hidden = !m; note.textContent = m; note.className = 'note ' + (k || ''); };
  const man = el('details', { open: !!c }, el('summary', {}, 'Stream-Adressen'), F('Hauptstream', url), F('Kleiner Stream', sub));
  const scan = el('button', { className: 'btn', onclick: () => busy(scan, 'Suche läuft …', async () => {
    list.hidden = false; list.replaceChildren(el('p', {}, 'Durchsuche dein WLAN, dauert etwa 10 Sekunden …')); try {
      const r = (await api('scan')).filter(x => x.kind === 'cam' || x.smart); if (!d.open) return;
      list.replaceChildren(...(r.length ? r.map(x => { const b = el('button', { onclick: () => { [...list.children].forEach(y => y.classList.remove('on')); b.classList.add('on'); host.value = x.ip; onvifHint = x.onvif; if (!name.value && x.name) name.value = x.name; user.focus(); } }, el('b', {}, x.ip), el('span', {}, x.name), el('span', {}, x.kind === 'cam' ? 'Kamera' : 'Hama Smart / Tuya')); return b; }) : [el('p', {}, 'Keine Kamera gefunden. PC und Kamera müssen im selben WLAN sein (kein Gastnetz). Du kannst die IP auch von Hand eintragen, sie steht in der FRITZ!Box unter Heimnetz.')]));
    } catch (e) { list.replaceChildren(el('p', {}, e.message)); }
  }) }, 'WLAN durchsuchen');
  const probe = el('button', { className: 'btn', onclick: () => busy(probe, 'Prüfe …', async () => {
    say('Teste die bekannten Hama- und ONVIF-Adressen …'); try { const r = await api('probe', { id: c ? c.Id : '', host: host.value, user: user.value, pass: pass.value, onvif: onvifHint }); say(r.info, r.ok ? 'ok' : 'err'); if (r.ok) { url.value = r.main; sub.value = r.sub; extra = { Onvif: r.onvif, Profile: r.profile, Ptz: r.ptz }; if (!name.value) name.value = r.name; man.open = true; return true; } man.open = true; } catch (e) { say(e.message, 'err'); } return false;
  }) }, 'Kamera prüfen');
  const save = el('button', { className: 'btn main', onclick: async () => { try { if (!url.value.trim()) { if (!await probe.onclickRun()) return; } await api('cam/save', { Id: c ? c.Id : '', Name: name.value, Url: url.value, Sub: sub.value, User: user.value, Pass: pass.value, Mode: mode.value, Audio: aud.checked, ...extra }); if (c) drop(c.Id); await load(); d.close(); go('live'); } catch (e) { say(e.message, 'err'); } } }, 'Speichern');
  probe.onclickRun = async () => { probe.click(); while (probe.disabled) await new Promise(r => setTimeout(r, 100)); return !!url.value; };
  const kids = [el('h2', {}, c ? 'Kamera bearbeiten' : 'Kamera hinzufügen'), ...(c ? [] : [el('div', { style: 'margin-bottom:12px' }, scan), list]), F('IP-Adresse', host), el('div', { className: 'two' }, F('Benutzername', user), F('Passwort', pass)), el('div', { style: 'margin-bottom:12px' }, probe), note, man, el('div', { className: 'two' }, F('Name', name), F('Übertragung', mode)), el('label', { style: 'display:flex;gap:10px;align-items:center' }, aud, 'Ton mit übertragen')];
  let sure = 0; const del = c && el('button', { className: 'btn del', onclick: run(async () => { if (!sure) { sure = 1; del.textContent = 'Wirklich entfernen?'; return; } await api('cam/delete', { id: c.Id }); await load(); d.close(); live(); }) }, 'Entfernen');
  const order = c && S.cams.length > 1 ? [el('button', { className: 'btn', onclick: run(async () => { await api('cam/move', { id: c.Id, by: -1 }); await load(); for (const x of S.cams) drop(x.Id); live(); toast('Nach vorn geschoben'); }) }, 'Nach vorn')] : [];
  d.replaceChildren(...kids, acts(...(del ? [del] : []), ...order, el('button', { className: 'btn', onclick: () => d.close() }, 'Abbrechen'), save)); d.showModal(); if (!c) scan.click();
}

/* ---------- Geraete (Hama Smart Home / Tuya) ---------- */
function devs() {
  const w = el('div', { className: 'wrap' }, el('div', { className: 'head' }, el('h1', {}, 'Steckdosen und Lampen'), el('button', { className: 'btn', onclick: () => devDlg() }, 'Gerät hinzufügen')), el('p', { className: 'mut', style: 'margin:0' }, 'Hama-Smart-Home-Geräte direkt im WLAN schalten, ohne Umweg über das Internet. Jedes Gerät braucht einmalig seinen lokalen Schlüssel.'));
  if (!S.devices.length) w.append(el('p', {}, 'Noch kein Gerät eingerichtet.'));
  for (const x of S.devices) {
    const st = el('div', { className: 'dps mut' }, 'Frage Zustand ab …'), ref = async () => { try { const r = (await api('dev/status', { id: x.Id })).dps, set = run(async (dp, val) => { await api('dev/set', { id: x.Id, dp, val }); setTimeout(ref, 300); }); const ks = Object.keys(r).sort((a, b) => a - b), L = { 1: 'Schalter', 20: 'Licht', 2: 'Schalter 2', 3: 'Schalter 3' }, out = [];
      for (const k of ks) { const v = r[k]; if (typeof v === 'boolean') out.push(el('label', {}, el('input', { type: 'checkbox', checked: v, onchange: e => set(k, e.target.checked) }), L[k] || 'Schalter ' + k)); else if ((k === '22' || k === '23') && typeof v === 'number') out.push(el('label', {}, k === '22' ? 'Helligkeit' : 'Lichtfarbe', el('input', { type: 'range', min: k === '22' ? 10 : 0, max: 1000, value: v, onchange: e => set(k, +e.target.value) }))); else if (k === '19' && typeof v === 'number') out.push(el('span', { className: 'mut' }, (v / 10).toFixed(1) + ' W')); }
      st.replaceChildren(...(out.length ? out : ['Gerät meldet keine Schalter'])); st.classList.remove('mut'); } catch (e) { st.replaceChildren(e.message, el('button', { className: 'btn', onclick: ref }, 'Erneut')); } };
    w.append(el('div', { className: 'row' }, el('div', {}, el('b', {}, x.Name), el('div', { className: 'mut' }, `${x.Ip} · Protokoll ${x.Ver}`)), el('button', { className: 'btn', onclick: () => devDlg(x) }, 'Bearbeiten'), st)); ref();
  }
  $('#devs').replaceChildren(w);
}
function devDlg(x) {
  const d = $('#dlg'), n = x || {}, name = inp(n.Name, { placeholder: 'z. B. Stehlampe' }), ip = inp(n.Ip), id = inp(n.Id, { disabled: !!x }), key = inp('', { type: 'password', placeholder: x ? 'gespeichert' : '16 Zeichen', autocomplete: 'new-password' }), ver = sel(n.Ver || '3.3', { '3.3': '3.3 (häufig)', '3.4': '3.4 (neuer)' }), note = el('p', { className: 'note err', hidden: true }), list = el('div', { className: 'list', hidden: true });
  const scan = el('button', { className: 'btn', onclick: () => busy(scan, 'Suche läuft …', async () => { list.hidden = false; list.replaceChildren(el('p', {}, 'Lausche auf Geräte, etwa 10 Sekunden …')); try { const r = (await api('scan')).filter(y => y.smart); list.replaceChildren(...(r.length ? r.map(y => el('button', { onclick: () => { ip.value = y.ip; if (!x && y.devId) id.value = y.devId; if (y.ver === '3.4' || y.ver === '3.3') ver.value = y.ver; } }, el('b', {}, y.ip), el('span', {}, y.ver ? 'Protokoll ' + y.ver + (y.ver === '3.5' ? ' (wird noch nicht unterstützt)' : '') : 'Tuya-Gerät'))) : [el('p', {}, 'Kein Gerät gefunden.')])); } catch (e) { list.replaceChildren(el('p', {}, e.message)); } }) }, 'WLAN durchsuchen');
  let sure = 0; const del = x && el('button', { className: 'btn del', onclick: run(async () => { if (!sure) { sure = 1; del.textContent = 'Wirklich entfernen?'; return; } await api('dev/delete', { id: x.Id }); await load(); d.close(); devs(); }) }, 'Entfernen');
  d.replaceChildren(el('h2', {}, x ? 'Gerät bearbeiten' : 'Gerät hinzufügen'), el('div', { style: 'margin-bottom:12px' }, scan), list, el('div', { className: 'two' }, F('Name', name), F('IP-Adresse', ip), F('Geräte-ID', id), F('Lokaler Schlüssel', key), F('Protokoll', ver)), el('details', {}, el('summary', {}, 'Woher bekomme ich den lokalen Schlüssel?'), el('p', { className: 'mut' }, 'Kostenloses Konto auf der Tuya-Entwicklerseite anlegen, dort ein Cloud-Projekt erstellen und dein App-Konto per QR-Code verknüpfen. In der Geräteliste stehen dann Geräte-ID und „Local Key“. Die Verknüpfung klappt mit den Apps „Smart Life“ und „Tuya Smart“ sicher; wenn die Hama-App den QR-Code nicht annimmt, das Gerät dort anlernen.')), note, acts(...(del ? [del] : []), el('button', { className: 'btn', onclick: () => d.close() }, 'Abbrechen'), el('button', { className: 'btn main', onclick: async () => { try { await api('dev/save', { Id: id.value, Name: name.value, Ip: ip.value, Key: key.value, Ver: ver.value }); await load(); d.close(); devs(); } catch (e) { note.hidden = false; note.textContent = e.message; } } }, 'Speichern'))); d.showModal();
}

/* ---------- Einstellungen + Update ---------- */
function showUpd(u) { const b = $('#upd'); b.hidden = !(u && u.available); if (u && u.available) b.textContent = 'Update ' + u.latest; }
const install = run(async () => { toast('Update wird geladen, HomeCenter startet gleich neu …'); await api('update/install'); });
function sett() {
  const s = S.settings, sw = (k, t, m) => el('label', { className: 'row' }, el('div', {}, t, el('div', { className: 'mut' }, m)), el('input', { type: 'checkbox', checked: s[k], onchange: run(async e => { s[k] = e.target.checked; await api('settings', { [k]: s[k] }); }) }));
  const info = el('div', { className: 'mut' }, S.update ? (S.update.available ? `Version ${S.update.latest} ist da. ${S.update.notes || ''}` : 'Du hast die neueste Version.') : 'Noch nicht geprüft.'), ib = el('button', { className: 'btn hot', hidden: !S.update?.available, onclick: install }, 'Jetzt aktualisieren');
  const cb = el('button', { className: 'btn', onclick: () => busy(cb, 'Prüfe …', run(async () => { const u = S.update = await api('update/check'); showUpd(u); ib.hidden = !u.available; info.textContent = u.available ? `Version ${u.latest} ist da. ${u.notes || ''}` : 'Du hast die neueste Version.'; })) }, 'Nach Updates suchen');
  const cols = sel(String(s.Columns || 0), { 0: 'Automatisch', 1: '1', 2: '2', 3: '3', 4: '4' }); cols.style.width = '150px'; cols.onchange = run(async () => { s.Columns = +cols.value; await api('settings', { Columns: s.Columns }); });
  const fold = (t, p, w) => el('div', { className: 'row' }, el('div', {}, t, el('div', { className: 'mut' }, p)), el('button', { className: 'btn', onclick: run(() => api('open', { what: w })) }, 'Ordner öffnen'));
  $('#set').replaceChildren(el('div', { className: 'wrap' }, el('h1', {}, 'Einstellungen'), el('h2', {}, 'Update'), el('div', { className: 'row' }, el('div', {}, 'Installiert: Version ' + S.version, info), ib, cb), sw('AutoUpdate', 'Beim Start nach Updates suchen', 'Installiert wird erst, wenn du klickst. Kameras und Einstellungen bleiben erhalten.'), el('h2', {}, 'Bild'), sw('Hd', 'Immer beste Auflösung', 'Zeigt jede Kamera in voller Auflösung, auch nebeneinander. Nur wenn die Verbindung stockt, wird kurz der kleine Stream genutzt.'), el('h2', {}, 'Programm'), sw('Tray', 'Beim Schließen im Infobereich weiterlaufen', 'Aufnahmen laufen weiter, die Anzeige wird abgeschaltet.'), sw('Autostart', 'Mit Windows starten', 'Startet unsichtbar im Infobereich.'), el('div', { className: 'row' }, el('div', {}, 'Spalten in der Live-Ansicht'), cols), el('div', { className: 'row' }, el('div', {}, 'Tasten für Sprechen, Infrarot, Foto, Aufnahme und Ton', el('div', { className: 'mut' }, Hud.sum())), el('button', { className: 'btn', onclick: () => Hud.dlg() }, 'Tasten belegen')), el('h2', {}, 'Speicherorte'), fold('Aufnahmen', s.RecDir, 'rec'), fold('Fotos', s.SnapDir, 'snap')));
}

function go(t) { tab = t; if (t !== 'live') Spec.close(); document.querySelectorAll('#nav button').forEach(b => { b.classList.toggle('on', b.dataset.tab === t); }); for (const id of ['live', 'guard', 'devs', 'set']) $('#' + id).hidden = id !== t; if (t === 'guard') Guard.draw(); if (t === 'devs') devs(); if (t === 'set') sett(); live(); }
$('#nav').onclick = e => e.target.dataset.tab && go(e.target.dataset.tab); $('#add').onclick = () => camDlg(); $('#fix').onclick = () => { const bad = S.cams.filter(c => { const p = players.get(c.Id); return !p || p.st.state !== 'live' || p.err || !p.pic; }); fixCams(bad.length ? bad : S.cams); }; $('#upd').onclick = () => go('set');
let ht; document.addEventListener('visibilitychange', () => { clearTimeout(ht); ht = setTimeout(sync, document.hidden ? 2000 : 0); }); let rz; addEventListener('resize', () => { if (tab === 'live' && !rz) rz = requestAnimationFrame(() => { rz = 0; live(); }); });
addEventListener('keydown', e => { if (e.key === 'F11') { e.preventDefault(); document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen(); } if (e.key === 'Escape' && !$('#dlg').open) { if (document.fullscreenElement) document.exitFullscreen(); else if (!$('#spec').hidden) Spec.close(); else if (focus) { focus = null; live(); } } });
let mt; addEventListener('mousemove', () => { const f = $('.tile.foc'); if (!f) return; f.classList.add('act'); clearTimeout(mt); mt = setTimeout(() => f.classList.remove('act'), 2500); });
setInterval(() => { for (const t of tiles.values()) t.tick(); }, 1000);
load().then(async () => { await Guard.init(); await Spec.init(); await Hud.init(); go('live'); padsInit(); if (S.settings.AutoUpdate) api('update/check').then(u => { S.update = u; showUpd(u); }).catch(() => { }); }).catch(e => toast(e.message, true));
