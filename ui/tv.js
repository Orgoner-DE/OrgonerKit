'use strict';
// Kamerabild auf den Fernseher
const TV = {
  s: null, t: 0,
  btn() { const b = $('#tvb'); b.textContent = this.s ? 'TV läuft' : 'TV'; b.classList.toggle('hot', !!this.s); },
  async poll() { try { this.s = (await api('tv/state')).tv; } catch { } this.btn(); if (this.s) { clearTimeout(this.t); this.t = setTimeout(() => this.poll(), 5000); } },
  open() {
    const d = $('#dlg'), camS = sel(this.s ? this.s.cam : focus || S.cams[0].Id, Object.fromEntries(S.cams.map(c => [c.Id, c.Name]))), note = el('p', { className: 'note', hidden: true }), list = el('div', { className: 'list' }), say = (m, k) => { note.hidden = !m; note.replaceChildren(m); note.className = 'note ' + (k || ''); };
    const stop = el('button', { className: 'btn del', hidden: !this.s, onclick: run(async () => { await api('tv/stop'); this.s = null; this.btn(); stop.hidden = true; say('Übertragung beendet'); }) }, 'Übertragung stoppen');
    const show = () => { const s = this.s; if (!s) return; stop.hidden = false; if (s.url) say(el('span', {}, 'Tippe im Browser deines Fernsehers ein:', el('div', { className: 'tvurl' }, s.url)), 'ok'); else say(s.err || 'Läuft auf „' + s.name + '“', s.err ? 'err' : 'ok'); };
    const play = async (dev, name) => { say('Verbinde mit „' + name + '“ … Fragt der Fernseher nach Erlaubnis, dort bestätigen.'); try { this.s = (await api('tv/play', { dev, id: camS.value })).tv; this.btn(); this.poll(); show(); } catch (e) { this.s = null; this.btn(); stop.hidden = true; say(e.message, 'err'); } };
    const T = { dlna: 'Smart-TV (DLNA)', cast: 'Google Cast' }, find = el('button', { className: 'btn', onclick: () => busy(find, 'Suche läuft …', async () => { list.replaceChildren(el('p', {}, 'Suche Fernseher im Heimnetz …')); try { const r = await api('tv/find'); list.replaceChildren(...(r.length ? r.map(x => el('button', { onclick: () => play(x.Id, x.Name) }, el('b', {}, x.Name), el('span', {}, T[x.Type]))) : [el('p', {}, 'Kein Fernseher gefunden. Er muss eingeschaltet und im selben Netz sein. Sonst nimm eine der Möglichkeiten unten.')])); } catch (e) { list.replaceChildren(el('p', {}, e.message)); } }) }, 'Neu suchen');
    d.replaceChildren(el('h2', {}, 'Auf den Fernseher'), F('Kamera', camS), list, note, el('div', { style: 'display:flex;gap:8px;flex-wrap:wrap' }, find, el('button', { className: 'btn', onclick: () => play('browser', 'TV-Browser') }, 'Über TV-Browser'), el('button', { className: 'btn', onclick: run(() => api('tv/mirror')) }, 'Bildschirm spiegeln')), el('p', { className: 'mut' }, 'Der Fernseher puffert, das Bild kommt dort ein paar Sekunden später an, ohne Ton. Am schnellsten ist „Bildschirm spiegeln“. Fragt die Windows-Firewall, private Netzwerke erlauben.'), acts(stop, el('button', { className: 'btn main', onclick: () => d.close() }, 'Fertig'))); d.showModal(); show(); find.click();
  }
};
$('#tvb').onclick = () => TV.open(); setTimeout(() => TV.poll(), 1500);
