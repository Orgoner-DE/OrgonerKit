import { h, svg, fill, btn, toggle, toast, store } from './core.js';
import * as pf from './platform.js';
import { Cockpit } from './cockpit.js';
import { Anschluss } from './anschluss.js';
import { Remote } from './link.js';
import { Verbinden, Bild, HdmiHandy, hosts } from './viewer.js';
import * as upd from './update.js';
const root = document.getElementById('app'), LOGO = '<svg viewBox="0 0 64 40"><rect x="2" y="2" width="60" height="36" rx="7" fill="none" stroke="var(--a)" stroke-width="4"/><path d="M10 22h11l5-11 8 20 5-13 3 4h12" fill="none" stroke="var(--b)" stroke-width="4" stroke-linecap="round" stroke-linejoin="round"/></svg>';
let ctx = null, pages = {}, cur = null;
function shell(tabs, tools = []) {
  pages = Object.fromEntries(tabs.map((t) => [t.id, t])); const nav = h('nav', { 'aria-label': 'Bereiche' }, tabs.map((t) => (t.b = h('button', { type: 'button', onclick: () => go(t.id) }, h('span.long', {}, t.name), h('span.short', {}, t.short ?? t.name)))));
  const main = h('main'); fill(root, h('div.top', {}, h('span.brand', {}, svg(LOGO), 'DeskBlick'), nav, h('div.right', {}, tools)), main); shell.main = main; cur = null;
}
function go(id) { const p = pages[id]; if (!p) return; if (cur && cur !== p) cur.hide?.(); cur = p; for (const t of Object.values(pages)) t.b.setAttribute('aria-current', t === p ? 'page' : 'false'); fill(shell.main, typeof p.el === 'function' ? p.el() : p.el); shell.main.scrollTop = 0; p.show?.(); store.set('tab', id); }
const updBadge = () => { const b = btn('Update da', () => go('set'), 'badge'); b.hidden = !upd.latest; pf.on('update', (u) => (b.hidden = !u)); return b; };
function updSection() { return h('section', {}, h('h2', {}, 'Update'), upd.panel(), toggle('Einmal am Tag nach Updates suchen', null, store.get('autoUpd', true), (v) => store.set('autoUpd', v))); }

// ---------- erster Start (Windows) ----------
function welcome() {
  const pick = (role, title, body) => h('button.choice', { type: 'button', onclick: async () => { ctx.cfg = await pf.call('set', role === 'hp' ? { role, autostart: true } : { role }); start(); } }, h('b', {}, title), h('span', {}, body));
  fill(root, h('main.welcome', {}, svg(LOGO, 'big'), h('h1', {}, 'Wo läuft DeskBlick gerade?'), h('div.choices', {}, pick('hp', 'Das ist der HP', 'Zeigt auf seinem HDMI-Bildschirm, was auf ihm los ist. Startet ab jetzt mit Windows, abschaltbar in den Einstellungen.'), pick('viewer', 'Das ist ein anderer PC', 'Holt das Bild vom HP hierher, über WLAN oder einen HDMI-Eingang.'))));
}
// ---------- auf dem HP ----------
async function startHp() {
  const cock = new Cockpit(), an = new Anschluss(true), { Teilen } = await import('./teilen.js'), teil = new Teilen(ctx), full = btn('Vollbild', () => pf.call('full', true)); const show = (s, rows) => { cock.update(s, rows, { model: ctx.model, viewers: ctx.share.viewers }); an.update(s); };
  shell([{ id: 'cockpit', name: 'Übersicht', el: cock.el }, { id: 'an', name: 'Anschluss', el: an.el, show: () => pf.call('ask', 'usb') }, { id: 'teil', name: 'Im WLAN zeigen', short: 'WLAN', el: teil.el, show: () => teil.show() }, { id: 'set', name: 'Einstellungen', short: 'Mehr', el: () => setHp() }], [updBadge(), full]);
  show(ctx.s, ctx.h); pf.on('state', ({ s, h: row }) => { ctx.s = s; if (s.sys && !ctx.model) pf.call('init').then((i) => (ctx.model = i.model)); show(s, row ? [row] : []); }); pf.on('share', (s) => { ctx.share = s; teil.draw(s); }); pf.on('screens', (s) => { ctx.screens = s; if (cur === pages.set) go('set'); }); pf.on('go', (id) => go(id));
  const setFull = (on) => { document.body.classList.toggle('full', on); if (on) go('cockpit'); }; pf.on('full', setFull); const exit = h('button.exit', { type: 'button', onclick: () => pf.call('full', false) }, 'Vollbild beenden'); root.append(exit); let t; addEventListener('pointermove', () => { document.body.classList.add('mouse'); clearTimeout(t); t = setTimeout(() => document.body.classList.remove('mouse'), 2500); });
  go('cockpit'); setFull((await pf.call('init')).full); // erst jetzt fragen: beim Autostart kann das Vollbild schon vorher angegangen sein
}
function setHp() {
  const c = ctx.cfg, put = async (o) => { ctx.cfg = await pf.call('set', o); }, sel = h('select', { onchange: () => put({ screen: sel.value }) }, h('option', { value: 'auto' }, 'Automatisch (zweiter Bildschirm, sonst der einzige)'), ctx.screens.map((s) => h('option', { value: s.id }, s.label + ', ' + s.w + ' × ' + s.h + (s.primary ? ' (Hauptbildschirm)' : '')))); sel.value = ctx.screens.some((s) => s.id === c.screen) ? c.screen : 'auto';
  return h('section.page', {}, h('h1', {}, 'Einstellungen'), h('section', {}, h('h2', {}, 'Bildschirm'), h('label.row', {}, h('span', {}, h('b', {}, 'Übersicht zeigen auf')), sel), toggle('Mit Windows starten', 'Die Übersicht ist dann nach dem Einschalten von selbst da.', c.autostart, (v) => put({ autostart: v })), toggle('Beim automatischen Start gleich Vollbild', null, c.startFull, (v) => put({ startFull: v })), toggle('Bildschirm im Vollbild anlassen', 'Windows schaltet ihn dann nicht nach ein paar Minuten ab.', c.keepAwake, (v) => put({ keepAwake: v }))),
    h('section', {}, h('h2', {}, 'WLAN-Anzeige'), toggle('Ton mitschicken', null, c.sound, (v) => put({ sound: v })), toggle('Flüssigeres Bild', '60 statt 30 Bilder pro Sekunde. Braucht mehr Leistung vom HP.', c.fps === 60, (v) => put({ fps: v ? 60 : 30 }))), updSection(), h('section', {}, h('h2', {}, 'Dieser PC'), h('p.btns', {}, btn('Das ist doch nicht der HP', async () => { await pf.call('full', false); ctx.cfg = await pf.call('set', { role: null, autostart: false }); location.reload(); }))));
}
// ---------- zuschauen ----------
async function startViewer() {
  let remote = null, seen = false, finding = 0; const cock = new Cockpit(), an = new Anschluss(false), big = (on) => { document.body.classList.toggle('stageonly', on); if (pf.kind === 'android') pf.call('immersive', on).catch(() => {}); else if (on) document.documentElement.requestFullscreen?.().catch(() => {}); else if (document.fullscreenElement) document.exitFullscreen(); requestAnimationFrame(() => bild.apply()); }, bild = new Bild(big), verb = new Verbinden((x) => connect(x)); document.addEventListener('fullscreenchange', () => { if (!document.fullscreenElement) document.body.classList.remove('stageonly'); });
  const need = (el) => () => (remote ? el : verb.el), HD = pf.kind === 'windows' ? new (await import('./hdmi.js')).Hdmi() : pf.kind === 'android' ? new HdmiHandy() : null, vshow = () => { if (!remote) verb.show(vmsg); }; let vmsg = null;
  shell([{ id: 'bild', name: 'Bild', el: need(bild.el), show: () => (remote ? bild.start(remote) : vshow()), hide: () => bild.stop() }, { id: 'cockpit', name: 'Übersicht', el: need(cock.el), show: vshow }, { id: 'an', name: 'Anschluss', el: need(an.el), show: vshow }, ...(HD ? [{ id: 'hdmi', name: 'HDMI-Eingang', short: 'HDMI', el: HD.el, show: () => HD.show(), hide: () => HD.hide() }] : []), { id: 'set', name: 'Einstellungen', short: 'Mehr', el: () => setViewer(() => leave(null)) }], [updBadge()]);
  root.append(h('button.exit', { type: 'button', onclick: () => big(false) }, 'Vollbild beenden')); window.__dbBack = () => { if (document.body.classList.contains('stageonly')) { big(false); return true; } if (cur !== pages.bild) { go('bild'); return true; } return false; };
  function leave(msg) { bild.stop(); remote?.stop(); remote = null; vmsg = msg; store.set('host', null); cock.reset(); if (cur && cur !== pages.set && cur !== pages.hdmi) go(cur === pages.bild ? 'bild' : 'bild'); }
  function connect(x) {
    remote?.stop(); bild.stop(); cock.reset(); seen = false; vmsg = null; store.set('host', x.id); const me = (remote = new Remote(x, {
      state: (d) => { if (remote !== me) return; cock.update(d.s, d.h, { model: d.model, viewers: d.viewers }); an.update(d.s); bild.screens(d.screens); if (!seen) { seen = true; if (cur === pages.bild) bild.start(me); } },
      offline: async (on) => { if (remote !== me) return; document.body.classList.toggle('offline', on); if (cur === pages.bild) { if (on) { me.stopVideo(); bild.offline(true); } else bild.offline(false); } else toast(on ? 'Der HP antwortet nicht. DeskBlick versucht es weiter.' : 'Der HP ist wieder da.', on ? 'warn' : 'ok', 6000); if (on && pf.kind !== 'browser') { clearInterval(finding); finding = setInterval(async () => { if (remote !== me || !document.body.classList.contains('offline')) return clearInterval(finding); const f = (await pf.discover().catch(() => [])).find((y) => y.id === x.id); if (f && (f.ip !== me.host.ip || f.port !== me.host.port)) { Object.assign(me.host, { ip: f.ip, port: f.port }); hosts.save(me.host); } }, 9000); } },
      auth: () => { if (remote !== me) return; hosts.save({ ...x, token: null }); if (pf.kind === 'browser') hosts.drop(x.id); leave('Der HP kennt dieses Gerät nicht mehr. Bitte noch mal mit der PIN anmelden.'); },
    })); me.start(); go(cur && cur !== pages.set && cur !== pages.hdmi ? Object.keys(pages).find((k) => pages[k] === cur) : 'bild');
  }
  const last = hosts.all().find((x) => x.id === (store.get('host') ?? (pf.kind === 'browser' ? 'here' : null)) && x.token), t = store.get('tab', 'bild'); if (/pin=\d{6}/.test(location.hash) && pf.kind === 'browser') { go('bild'); } else if (last) { cur = pages[t === 'set' || t === 'hdmi' ? 'bild' : t] ?? pages.bild; connect(last); } else go('bild');
}
function setViewer(leave) {
  const l = hosts.all(); return h('section.page', {}, h('h1', {}, 'Einstellungen'), h('section', {}, h('h2', {}, pf.kind === 'browser' ? 'Verbindung' : 'Angemeldete HPs'), h('ul.plain', {}, l.length ? l.map((x) => h('li', {}, h('b', {}, x.name || 'HP'), h('span', {}, x.ip ?? ''), btn('Abmelden', () => { hosts.drop(x.id); leave(); go('set'); }))) : h('li.none', {}, 'Keiner.')), l.length && pf.kind !== 'browser' ? h('p.btns', {}, btn('Anderen HP wählen', () => { leave(); go('bild'); })) : null),
    pf.kind === 'browser' ? h('p.dim', {}, 'DeskBlick ' + pf.APP.version + ', geliefert vom HP. Updates macht der HP.') : updSection(), pf.kind === 'windows' ? h('section', {}, h('h2', {}, 'Dieser PC'), h('p.btns', {}, btn('Das ist doch der HP', async () => { ctx.cfg = await pf.call('set', { role: null }); location.reload(); }))) : null);
}
async function start() { if (ctx.cfg.role === 'hp') { const i = await pf.call('init'); ctx = { ...ctx, ...i }; await startHp(); } else await startViewer(); upd.auto(); }
(async () => { document.body.dataset.kind = pf.kind; if (pf.kind === 'windows') { ctx = await pf.call('init'); if (!ctx.cfg.role) return welcome(); } else ctx = { cfg: { role: 'viewer' } }; await start(); })().catch((e) => { fill(root, h('main.page', {}, h('h1', {}, 'DeskBlick konnte nicht starten'), h('p', {}, e.message), btn('Neu laden', () => location.reload()))); });
