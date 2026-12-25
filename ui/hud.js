'use strict';
// Knoepfe im Kamerabild: Infrarot an/aus und Sprechen (Taste halten). Tasten frei belegbar.
const Hud = {
  A: { ptt: 'Sprechen (halten)', ir: 'Infrarot an/aus', foto: 'Foto', rec: 'Aufnahme', snd: 'Ton' }, DEF: { ptt: { c: 'KeyV', l: 'V' }, ir: { c: 'KeyN', l: 'N' }, foto: null, rec: null, snd: null }, keys: {}, st: new Map(), hover: null, on: null,
  async init() { const r = await api('hud'); this.keys = { ...this.DEF, ...(r.keys || {}) }; this.seen = r.seen; },
  lab(a) { return this.keys[a]?.l || ''; }, sum() { return Object.keys(this.A).filter(a => this.keys[a]).map(a => `${this.lab(a)} = ${this.A[a]}`).join(', ') || 'Keine Taste belegt'; },
  attach(c, p, t) {
    if (!t.hb) {
      const kb = a => el('kbd', {}), menu = a => e => { e.preventDefault(); e.stopPropagation(); this.dlg(a); };
      t.ptt = el('button', { className: 'hb', title: 'Gedrückt halten und sprechen. Rechtsklick: Taste belegen', oncontextmenu: menu('ptt'), onpointerdown: e => { if (e.button) return; t.ptt.setPointerCapture(e.pointerId); this.talk(c.Id, 'maus'); }, onpointerup: () => this.end('maus'), onpointercancel: () => this.end('maus') }, el('span', {}, 'Sprechen'), t.k1 = kb());
      t.ir = el('button', { className: 'hb off', title: 'Infrarot an/aus. Rechtsklick: Taste belegen', oncontextmenu: menu('ir'), onclick: () => this.ir(c.Id) }, t.irt = el('span', {}, 'Infrarot'), t.k2 = kb());
      t.hb = el('div', { className: 'hbtns' }, t.ptt, t.ir); t.el.append(t.hb); t.el.addEventListener('pointerenter', () => this.hover = c.Id); this.paint(t);
      if (this.st.has(c.Id)) this.irShow(c.Id); else this.queue(c.Id);
    }
    this.hintShow();
  },
  paint(t) { for (const [k, a] of [[t.k1, 'ptt'], [t.k2, 'ir']]) { k.textContent = this.lab(a); k.hidden = !this.lab(a); } },
  // Infrarot-Zustand einmal je Kamera abfragen, nacheinander und erst wenn das Bild steht
  queue(id) { this.q = (this.q || Promise.resolve()).then(() => new Promise(r => setTimeout(r, 1500))).then(async () => { if (this.st.has(id) || !tiles.has(id)) return; try { this.st.set(id, (await api('ir', { id })).state); } catch { return; } this.irShow(id); }); },
  irShow(id) { const t = tiles.get(id), s = this.st.get(id); if (!t?.ir) return; t.irt.textContent = 'Infrarot ' + ({ on: 'an', off: 'aus', auto: 'Auto' }[s] || ''); t.ir.classList.toggle('on', s === 'on'); t.ir.classList.toggle('off', s !== 'on'); },
  ir: run(async id => {
    const t = tiles.get(id); if (!t?.ir || t.ir.disabled) return; if (Hud.st.get(id) === undefined) { t.irt.textContent = 'Infrarot …'; Hud.st.set(id, (await api('ir', { id })).state); }
    if (Hud.st.get(id) === 'none') { Hud.irShow(id); Hud.st.delete(id); throw Error('Diese Kamera lässt Infrarot nicht vom PC schalten. Klick einmal auf „Reparieren“, danach geht es, wenn die Kamera ONVIF anbietet.'); }
    const on = Hud.st.get(id) !== 'on'; t.ir.disabled = true; t.irt.textContent = 'Infrarot …'; try { Hud.st.set(id, (await api('ir/set', { id, on })).state); toast(on ? 'Infrarot ist an' : 'Infrarot ist aus'); } finally { t.ir.disabled = false; Hud.irShow(id); }
  }),
  /* ---- Sprechen ---- */
  async talk(id, by) {
    if (this.on || !tiles.has(id)) return; const me = this.on = { id, by }, t = tiles.get(id), p = players.get(id); t.ptt.classList.add('on'); me.box = el('div', { className: 'talk' }, el('span', {}, 'Einen Moment …'), me.bar = el('i')); t.el.append(me.box); if (p) p.mute = true; // eigene Kamera stumm, sonst pfeift es
    try {
      clearTimeout(this.mt); await this.micOpen(); if (this.on !== me) return; const w = me.ws = new WebSocket(`ws://${location.host}/mic?id=${id}`); w.binaryType = 'arraybuffer';
      await new Promise((ok, no) => { w.onmessage = e => { const j = JSON.parse(e.data); if (j.ready) { me.live = true; me.box.firstChild.textContent = 'Du sprichst über „' + (S.cams.find(c => c.Id === id)?.Name || '') + '“'; ok(); } else { no(Error(j.err)); if (me.live) { toast(j.err, true); this.end(); } } }; w.onclose = () => { no(Error('Der Sprechkanal wurde beendet')); if (me.live && this.on === me) this.end(); }; });
    } catch (e) { if (this.on === me) { this.end(); toast(e.message, true); } }
  },
  end(by) {
    const me = this.on; if (!me || (by && me.by !== by)) return; this.on = null; const t = tiles.get(me.id), p = players.get(me.id); t?.ptt.classList.remove('on'); me.box.remove(); const w = me.ws; if (w) setTimeout(() => w.close(), 120); if (p) setTimeout(() => { if (!this.on) p.mute = false; }, 600);
    clearTimeout(this.mt); this.mt = setTimeout(() => this.micClose(), 45000);
  },
  async micOpen() {
    if (this.ms?.getAudioTracks()[0]?.readyState === 'live') { await this.mc.resume(); return; } this.micClose();
    try { this.ms = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true, channelCount: 1 } }); }
    catch (e) { throw Error(e.name === 'NotFoundError' ? 'Kein Mikrofon am PC gefunden' : e.name === 'NotAllowedError' ? 'Windows sperrt das Mikrofon. Einstellungen, Datenschutz, Mikrofon: „Desktop-Apps den Zugriff erlauben“ einschalten' : 'Das Mikrofon lässt sich nicht öffnen. Nutzt es gerade ein anderes Programm?'); }
    this.mc = new AudioContext({ sampleRate: 8000, latencyHint: 'interactive' }); await this.mc.audioWorklet.addModule('mic.js'); const n = new AudioWorkletNode(this.mc, 'mic', { numberOfOutputs: 1 }); this.mc.createMediaStreamSource(this.ms).connect(n); n.connect(this.mc.destination); // Ausgang bleibt still, haelt nur den Takt
    n.port.onmessage = e => { const me = this.on; if (!me || !me.live || me.ws.readyState !== 1) return; me.ws.send(e.data.b); me.bar.style.transform = `scaleX(${Math.min(1, e.data.p)})`; }; await this.mc.resume();
  },
  micClose() { this.ms?.getTracks().forEach(t => t.stop()); this.mc?.close().catch(() => { }); this.ms = this.mc = null; },
  /* ---- Tasten ---- */
  target() { return focus || (tiles.has(this.hover) ? this.hover : null) || S.cams[0]?.Id; },
  act(a, src) { const id = this.target(); if (!id) return; if (a === 'ptt') this.talk(id, src); else if (a === 'ir') this.ir(id); else tiles.get(id)?.el.querySelector(`button[name=${a}]:not([hidden])`)?.click(); },
  find(c) { return Object.keys(this.A).find(a => this.keys[a]?.c === c); },
  dlg(first) {
    this.end(); const d = $('#dlg'), box = el('div', { className: 'keys' }), note = el('p', { className: 'note err', hidden: true }); let wait = null;
    const save = async () => { await api('hud/set', { keys: this.keys, seen: true }); this.seen = true; for (const t of tiles.values()) if (t.hb) this.paint(t); draw(); if (tab === 'set') sett(); };
    const set = run(async (a, c, l) => { note.hidden = true; const o = this.find(c); if (/^(Escape|F11|Tab|Enter|NumpadEnter)$/.test(c) || KEYS.includes(l.toUpperCase())) { note.hidden = false; note.textContent = KEYS.includes(l.toUpperCase()) ? `„${l}“ gehört schon zu den Sample-Pads. Nimm eine andere Taste.` : 'Diese Taste ist fest vergeben. Nimm eine andere.'; return; } if (o && o !== a) this.keys[o] = null; this.keys[a] = { c, l }; wait = null; await save(); });
    const draw = () => box.replaceChildren(...Object.entries(this.A).map(([a, n]) => el('div', { className: 'row' }, el('div', {}, n), el('button', { className: 'btn' + (wait === a ? ' wait' : ''), onclick: () => { wait = a; draw(); } }, wait === a ? 'Jetzt Taste drücken …' : this.lab(a) || 'Nicht belegt'), el('button', { className: 'btn', disabled: !this.keys[a], onclick: run(async () => { this.keys[a] = null; await save(); }) }, 'Löschen'))));
    const key = e => { if (!wait || e.repeat || /^(Shift|Control|Alt|Meta|AltGraph)/.test(e.key)) return; if (e.key === 'Escape') { e.preventDefault(); wait = null; draw(); return; } e.preventDefault(); e.stopPropagation(); set(wait, e.code, e.code === 'Space' ? 'Leertaste' : e.key.length === 1 ? e.key.toUpperCase() : e.key); }, mouse = e => { if (wait && e.button >= 3) { e.preventDefault(); set(wait, 'Mouse' + e.button, 'Maustaste ' + (e.button + 1)); } };
    wait = first || null; draw(); d.replaceChildren(el('h2', {}, 'Tasten belegen'), el('p', { className: 'mut', style: 'margin:0 0 6px' }, 'Klick auf eine Belegung und drück die neue Taste. Auch die Daumentasten der Maus gehen. Die Taste wirkt auf die große Kamera, sonst auf die unter dem Mauszeiger.'), box, note, acts(el('button', { className: 'btn', onclick: run(async () => { this.keys = { ...this.DEF }; wait = null; await save(); }) }, 'Standard'), el('button', { className: 'btn main', onclick: () => d.close() }, 'Fertig')));
    addEventListener('keydown', key, true); addEventListener('mousedown', mouse, true); d.addEventListener('close', () => { removeEventListener('keydown', key, true); removeEventListener('mousedown', mouse, true); }, { once: true }); if (!d.open) d.showModal(); $('.hint')?.remove();
  },
  hintShow() {
    if (this.seen || $('.hint') || !$('#live .grid')) return; const ok = run(async () => { this.seen = true; h.remove(); await api('hud/set', { seen: true }); });
    const h = el('div', { className: 'hint', role: 'status' }, el('p', {}, el('b', {}, 'Neu im Kamerabild')), el('p', {}, `Halte ${this.lab('ptt') || 'den Knopf'} gedrückt und sprich durch die Kamera. ${this.lab('ir') || 'Der Knopf'} schaltet Infrarot an und aus. Beide Tasten kannst du selbst belegen.`), el('div', { className: 'act', style: 'margin:0' }, el('button', { className: 'btn', onclick: () => this.dlg() }, 'Tasten belegen'), el('button', { className: 'btn main', onclick: ok }, 'Verstanden'))); $('#live').append(h);
  }
};
window.Hud = Hud;
{
  const free = e => tab === 'live' && !$('#dlg').open && !(/INPUT|SELECT|TEXTAREA/.test(e.target.tagName) && !/range|checkbox/.test(e.target.type));
  addEventListener('keydown', e => { if (!free(e) || e.ctrlKey || e.altKey || e.metaKey) return; const a = Hud.find(e.code); if (!a) return; e.preventDefault(); if (!e.repeat) Hud.act(a, e.code); });
  addEventListener('keyup', e => { if (Hud.on?.by === e.code) { e.preventDefault(); Hud.end(e.code); } else if (e.code === 'Space' && Hud.find('Space')) e.preventDefault(); });
  addEventListener('mousedown', e => { if (e.button < 3 || !free(e)) return; const a = Hud.find('Mouse' + e.button); if (a) { e.preventDefault(); Hud.act(a, 'Mouse' + e.button); } }); addEventListener('mouseup', e => { if (e.button >= 3) { e.preventDefault(); Hud.end('Mouse' + e.button); } });
  addEventListener('blur', () => Hud.end()); document.addEventListener('visibilitychange', () => document.hidden && Hud.end()); // nie versehentlich offen lassen
}
