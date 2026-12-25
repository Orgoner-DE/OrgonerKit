'use strict';
// 16 Pads: Samples laden, antippen, Ton kommt aus der Kamera (oder aus dem PC)
const PD = { bank: { Pads: [], Boost: 6, Target: '' }, raw: new Map(), out: new Map(), edit: false, ready: {}, live: new Map() }; const KEYS = ['1', '2', '3', '4', '5', '6', '7', '8', 'Q', 'W', 'E', 'R', 'T', 'Z', 'U', 'I'];
let pctx; const padBox = $('#pads');
async function padsInit() { PD.bank = await api('pads'); $('#padb').onclick = run(() => padsShow(padBox.hidden)); if (PD.bank.Open) padsShow(true, true); }
async function padsShow(on, quiet) { padBox.hidden = !on; $('#padb').setAttribute('aria-expanded', on); $('#padb').textContent = on ? 'Pads zu' : 'Pads'; if (!quiet) api('pads/set', { Open: on }).catch(() => { }); if (on) { padsDraw(); warm(); for (const p of PD.bank.Pads) prep(p).catch(() => { }); } }
window.padsRefresh = () => { PD.ready = {}; if (!padBox.hidden) { padsDraw(); warm(); } };
const pad = n => PD.bank.Pads.find(p => p.N === n);
function target() { let t = PD.bank.Target; if (t !== 'pc' && !S.cams.some(c => c.Id === t)) t = S.cams.length ? S.cams[0].Id : 'pc'; return t; }
// Kanal zur Kamera vorab oeffnen, damit der erste Druck sofort kommt
async function warm() { const t = target(); if (t === 'pc') return say(''); say('Öffne Kameralautsprecher …'); try { await api('talk/open', { id: t }); PD.ready[t] = 1; say('Kameralautsprecher bereit'); } catch (e) { PD.ready[t] = 0; say(e.message, true); } }
function say(m, bad) { const s = $('.say', padBox); if (s) { s.textContent = m; s.className = 'say' + (bad ? ' err' : ''); } }
async function prep(p) {
  if (!PD.raw.has(p.N)) {
    let v; if (p.Built) v = { hi: PadAudio.synth(p.Built, 48000), lo: PadAudio.synth(p.Built, 8000) };
    else { const r = await fetch('/pad/' + p.N); if (!r.ok) throw Error('Sample fehlt, bitte neu laden'); const b = await r.arrayBuffer(); v = { hi: await PadAudio.decode(b, 48000), lo: await PadAudio.decode(b, 8000) }; } PD.raw.set(p.N, v);
  }
  const k = p.N + '|' + (PD.bank.Boost + p.Db); let o = PD.out.get(p.N); if (!o || o.k !== k) { const v = PD.raw.get(p.N), db = PD.bank.Boost + p.Db; o = { k, hi: PadAudio.chain(v.hi, 48000, db), lo: PadAudio.pcm16(PadAudio.chain(v.lo, 8000, db)) }; PD.out.set(p.N, o); } return o;
}
let src; function stopPc() { try { src?.stop(); } catch { } src = null; }
const hit = run(async n => {
  const p = pad(n); if (!p) return pick(n); if (PD.edit) return padDlg(p); const o = await prep(p), t = target(); stopPc();
  if (t === 'pc') { pctx ??= new AudioContext({ latencyHint: 'interactive', sampleRate: 48000 }); await pctx.resume(); const b = pctx.createBuffer(1, o.hi.length, 48000); b.copyToChannel(o.hi, 0); src = pctx.createBufferSource(); src.buffer = b; src.connect(pctx.destination); src.start(); }
  else try { await api('talk?id=' + t, 0, o.lo.buffer); if (!PD.ready[t]) { PD.ready[t] = 1; say('Kameralautsprecher bereit'); } } catch (e) { PD.ready[t] = 0; say(e.message, true); throw Error(e.message + '. Du kannst oben „PC-Lautsprecher“ wählen.'); }
  glow(n, o.lo.length / 8);
});
function glow(n, ms) { for (const [k, t] of PD.live) { clearTimeout(t); $(`[data-n="${k}"]`, padBox)?.classList.remove('on'); } PD.live.clear(); if (!n) return; $(`[data-n="${n}"]`, padBox)?.classList.add('on'); PD.live.set(n, setTimeout(() => { $(`[data-n="${n}"]`, padBox)?.classList.remove('on'); PD.live.delete(n); }, ms)); }
function pick(n) { const i = el('input', { type: 'file', accept: 'audio/*,video/mp4,.mp3,.wav,.ogg,.m4a,.flac,.opus', multiple: true }); i.onchange = () => loadFiles(n, [...i.files]); i.click(); }
const loadFiles = run(async (n, files) => {
  let ok = 0; for (const f of files) {
    while (ok && n <= 16 && pad(n)) n++; if (n > 16) { toast('Alle 16 Pads sind belegt', true); break; } if (f.size > 40e6) throw Error(f.name + ' ist zu groß (max. 40 MB)');
    const b = await f.arrayBuffer(); try { const t = await PadAudio.decode(b, 8000); if (!t.length) throw 0; } catch { throw Error('„' + f.name + '“ ist keine lesbare Audiodatei'); }
    await api(`pad/load?n=${n}&name=${encodeURIComponent(f.name.replace(/\.[^.]+$/, '').slice(0, 40))}`, 0, b); PD.raw.delete(n); PD.out.delete(n); ok++; PD.bank = await api('pads'); n++;
  } padsDraw(); for (const p of PD.bank.Pads) prep(p).catch(() => { }); if (ok) toast(ok === 1 ? 'Sample geladen' : ok + ' Samples geladen');
});
function padDlg(p) {
  const d = $('#dlg'), name = inp(p.Name), v = el('output', {}, ''), db = el('input', { type: 'range', min: -12, max: 12, step: 1, value: p.Db, oninput: () => show() }), show = () => v.textContent = (db.value > 0 ? '+' : '') + db.value + ' dB'; show();
  const again = run(async () => { PD.bank = await api('pads'); padsDraw(); });
  d.replaceChildren(el('h2', {}, 'Pad ' + p.N), F('Name', name), F('Lautstärke dieses Pads', el('div', { style: 'display:flex;gap:12px;align-items:center' }, db, v)), acts(el('button', { className: 'btn del', onclick: run(async () => { await api('pad/clear', { n: p.N }); PD.raw.delete(p.N); PD.out.delete(p.N); d.close(); await again(); }) }, 'Pad leeren'), el('button', { className: 'btn', onclick: () => { d.close(); pick(p.N); } }, 'Anderes Sample'), el('button', { className: 'btn main', onclick: run(async () => { await api('pad/edit', { n: p.N, name: name.value, db: +db.value }); d.close(); await again(); }) }, 'Speichern'))); d.showModal();
}
function padsDraw() {
  const t = target(), out = el('select', { onchange: run(async e => { PD.bank.Target = e.target.value; await api('pads/set', { Target: e.target.value }); warm(); }) }, S.cams.map(c => el('option', { value: c.Id }, 'Kamera: ' + c.Name)), el('option', { value: 'pc' }, 'PC-Lautsprecher')); out.value = t;
  const o = el('output', {}, '+' + PD.bank.Boost + ' dB'); let bt; const boost = el('input', { type: 'range', min: 0, max: 18, step: 1, value: PD.bank.Boost, oninput: e => { PD.bank.Boost = +e.target.value; o.textContent = '+' + PD.bank.Boost + ' dB'; clearTimeout(bt); bt = setTimeout(run(async () => { await api('pads/set', { Boost: PD.bank.Boost }); for (const p of PD.bank.Pads) prep(p).catch(() => { }); }), 250); } });
  const ed = el('button', { className: 'btn' + (PD.edit ? ' hot' : ''), onclick: () => { PD.edit = !PD.edit; padsDraw(); } }, PD.edit ? 'Fertig' : 'Pads bearbeiten');
  const old = $('.say', padBox), msg = el('span', { className: old ? old.className : 'say', role: 'status' }, old ? old.textContent : '');
  const g = el('div', { className: 'pgrid' }, KEYS.map((k, i) => { const n = i + 1, p = pad(n), b = el('button', { className: 'pad ' + (p ? 'full' : 'none'), title: p ? p.Name : 'Sample laden', onpointerdown: e => { if (p && !PD.edit && e.button === 0) { b.done = true; hit(n); } }, onclick: () => { if (b.done) { b.done = false; return; } hit(n); }, oncontextmenu: e => { e.preventDefault(); if (p) padDlg(p); }, ondragover: e => { e.preventDefault(); b.classList.add('drop'); }, ondragleave: () => b.classList.remove('drop'), ondrop: e => { e.preventDefault(); e.stopPropagation(); b.classList.remove('drop'); loadFiles(n, [...e.dataTransfer.files]); } }, el('small', {}, k), el('span', {}, p ? p.Name : 'Laden')); b.dataset.n = n; return b; }));
  padBox.className = PD.edit ? 'pads-edit' : ''; padBox.replaceChildren(el('div', { className: 'pctl' }, el('label', {}, 'Ausgabe', out), el('label', {}, 'Boost', boost, o), el('button', { className: 'btn', onclick: run(async () => { stopPc(); glow(0); const x = target(); if (x !== 'pc') await api('talk/stop', { id: x }); }) }, 'Stopp'), ed, msg), g);
}
addEventListener('dragover', e => e.preventDefault()); addEventListener('drop', e => { e.preventDefault(); if (!padBox.hidden && padBox.contains(e.target)) { let n = 1; while (n < 16 && pad(n)) n++; loadFiles(n, [...e.dataTransfer.files]); } });
addEventListener('keydown', e => { if (padBox.hidden || e.repeat || e.ctrlKey || e.altKey || e.metaKey || $('#dlg').open || /INPUT|SELECT|TEXTAREA/.test(e.target.tagName) && e.target.type !== 'range') return; const i = KEYS.indexOf(e.key.toUpperCase()); if (i >= 0 && pad(i + 1)) { e.preventDefault(); if (!PD.edit) hit(i + 1); } });
