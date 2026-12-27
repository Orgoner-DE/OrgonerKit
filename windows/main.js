'use strict';
const { app, BrowserWindow, Tray, Menu, screen, session, ipcMain, shell, net, protocol, desktopCapturer, powerSaveBlocker, nativeImage } = require('electron');
const path = require('node:path'), fs = require('node:fs'), crypto = require('node:crypto'), { spawn, execFile } = require('node:child_process'), readline = require('node:readline'), { pathToFileURL } = require('node:url');
const { Config } = require('./config.js'), { State } = require('./state.js'), { Share, discover, request, addresses } = require('./share.js');
const ORIGIN = 'app://deskblick', WWW = path.join(__dirname, 'www'), WIN = process.platform === 'win32', RELEASE = 'https://github.com/Orgoner-DE/OrgonerKit/releases/download/deskblick-v';
const CSP = "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; media-src 'self' blob: mediastream:; connect-src 'self' https://api.github.com; object-src 'none'; base-uri 'none'; form-action 'none'";
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.svg': 'image/svg+xml', '.woff2': 'font/woff2' };
const AUTO = process.argv.includes('--auto'), UPDATED = process.argv.includes('--updated');

protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true } }]);
app.commandLine.appendSwitch('autoplay-policy', 'no-user-gesture-required');
app.commandLine.appendSwitch('disable-features', 'WebRtcHideLocalIpsWithMdns'); // im Heimnetz direkt per IP verbinden
if (process.env.DESKBLICK_DATA) app.setPath('userData', process.env.DESKBLICK_DATA);
app.setAppUserModelId('de.h4y.deskblick');

let cfg, win = null, tray = null, quitting = false, blocker = null, probe = null, probeStop = false, curRate = 0, full = false;
const state = new State();
const emit = (n, d) => { if (win && !win.isDestroyed()) win.webContents.send('event', n, d); };

// ---------- Messung ----------
function startProbe() {
  if (probe || probeStop || cfg.get('role') !== 'hp') return;
  const fake = !app.isPackaged && process.env.DESKBLICK_FAKE; let p;
  if (fake) p = spawn(process.execPath, [fake], { env: { ...process.env, ELECTRON_RUN_AS_NODE: '1' }, stdio: ['pipe', 'pipe', 'ignore'] });
  else if (WIN) p = spawn(path.join(process.resourcesPath, 'probe', 'Probe.exe'), [], { stdio: ['pipe', 'pipe', 'ignore'], windowsHide: true });
  else return;
  probe = p; curRate = 0; p.on('error', () => {}); p.stdin.on('error', () => {});
  readline.createInterface({ input: p.stdout, crlfDelay: Infinity }).on('line', (l) => { const t = state.line(l); if (t) onState(t); });
  p.on('close', () => { if (probe === p) probe = null; if (!probeStop) setTimeout(startProbe, 5000); });
  setRate();
}
const ask = (c) => { if (probe?.stdin.writable) probe.stdin.write(c + '\n'); };
function setRate() { const seen = win && !win.isDestroyed() && win.isVisible() && !win.isMinimized(), r = seen || share?.active(6000).length ? 1000 : 5000; if (r !== curRate && probe) { curRate = r; ask('rate ' + r); } }
function onState(t) { setRate(); if (win?.isVisible()) emit('state', { s: state.s, h: t === 'fast' ? state.hist.at(-1) : null }); }

// ---------- Bildschirme ----------
const screens = () => { const prim = screen.getPrimaryDisplay().id; return screen.getAllDisplays().map((d, i) => ({ id: String(d.id), label: d.label || 'Bildschirm ' + (i + 1), w: Math.round(d.size.width * d.scaleFactor), h: Math.round(d.size.height * d.scaleFactor), hz: Math.round(d.displayFrequency || 0), internal: d.internal === true, primary: d.id === prim })); };
function target() { const all = screen.getAllDisplays(), want = cfg.get('screen'), hit = want !== 'auto' && all.find((d) => String(d.id) === want); if (hit) return hit; const prim = screen.getPrimaryDisplay(); return all.find((d) => d.id !== prim.id) ?? prim; }
function setFull(on) {
  if (!win) return; on = !!on;
  if (on) { const b = target().bounds; if (!full) cfg.set({ bounds: win.getNormalBounds() }); if (win.isFullScreen()) win.setFullScreen(false); win.setBounds(b); win.showInactive(); win.setFullScreen(true); } else if (full || win.isFullScreen()) { win.setFullScreen(false); const b = cfg.get('bounds'); if (b) win.setBounds(b); win.show(); win.focus(); }
  full = on; awake(); emit('full', on);
}
function awake() { const need = full && cfg.get('keepAwake'); if (need && blocker === null) blocker = powerSaveBlocker.start('prevent-display-sleep'); else if (!need && blocker !== null) { powerSaveBlocker.stop(blocker); blocker = null; } }
let moveT; const screensChanged = () => { clearTimeout(moveT); moveT = setTimeout(() => { emit('screens', screens()); ask('usb'); if (full) setFull(true); }, 900); };

// ---------- Freigabe im WLAN ----------
let share = null, caster = null, casterReady = null, casterIdle = null; const sessions = new Map(), waiting = new Map(); let pickSource = null;
const hello = () => ({ app: 'deskblick', id: cfg.get('id'), name: require('node:os').hostname(), model: model(), version: app.getVersion() });
const model = () => { const s = state.s.sys; if (!s) return ''; const v = /^hp$|hewlett/i.test(s.vendor) ? 'HP' : s.vendor; return s.model.toLowerCase().startsWith(v.toLowerCase()) ? s.model : (v + ' ' + s.model).trim(); };
const shareInfo = () => ({ on: share.running, port: share.port, pin: share.running ? share.pin : null, ips: share.running ? addresses() : [], devices: cfg.get('devices').map(({ id, name, since }) => ({ id, name, since, active: share.active().includes(id) })), viewers: sessions.size });
const shareChanged = () => emit('share', shareInfo());
async function casterWindow() {
  clearTimeout(casterIdle); if (caster && !caster.isDestroyed()) { await casterReady; return caster; }
  const ses = session.fromPartition('caster'); if (!ses.ready) { ses.ready = true; ses.protocol.handle('app', serve); ses.setPermissionRequestHandler((_w, p, cb) => cb(p === 'media' || p === 'display-capture')); ses.setDisplayMediaRequestHandler((_q, cb) => { const s = pickSource; cb(s ? { video: s, ...(WIN && cfg.get('sound') ? { audio: 'loopback' } : {}) } : {}); }); }
  caster = new BrowserWindow({ show: false, width: 320, height: 200, skipTaskbar: true, webPreferences: { session: ses, preload: path.join(__dirname, 'preload-caster.js'), contextIsolation: true, sandbox: true, backgroundThrottling: false } });
  caster.webContents.on('render-process-gone', dropCaster); casterReady = caster.loadURL(ORIGIN + '/caster.html'); await casterReady; return caster;
}
function dropCaster() { const c = caster; caster = null; for (const [, w] of waiting) w.reject(new Error('Die Bildübertragung wurde beendet.')); waiting.clear(); sessions.clear(); if (c && !c.isDestroyed()) c.destroy(); shareChanged(); }
async function source(id) {
  const all = screen.getAllDisplays(), d = all.find((x) => String(x.id) === id) ?? screen.getPrimaryDisplay(), src = await desktopCapturer.getSources({ types: ['screen'], thumbnailSize: { width: 0, height: 0 } });
  const s = src.find((x) => x.display_id === String(d.id)) ?? src[all.indexOf(d)] ?? src[0]; if (!s) throw new Error('Am HP ist kein Bildschirm aktiv, den man zeigen könnte.'); return { s, d };
}
let chain = Promise.resolve();
function rtc(q) { const r = chain.then(() => rtcNow(q)); chain = r.catch(() => {}); return r; }
async function rtcNow(q) {
  if (typeof q.sdp !== 'string' || q.sdp.length > 200000) throw new Error('Ungültige Anfrage.'); if (sessions.size >= 6) throw new Error('Es schauen schon 6 Geräte zu.');
  const { s, d } = await source(String(q.screen ?? '')), c = await casterWindow(), id = crypto.randomUUID(); pickSource = s;
  const ans = new Promise((resolve, reject) => { const t = setTimeout(() => { waiting.delete(id); reject(new Error('Das Bild vom HP kommt gerade nicht.')); }, 9000); waiting.set(id, { resolve: (v) => { clearTimeout(t); resolve(v); }, reject: (e) => { clearTimeout(t); reject(e); } }); });
  sessions.set(id, { device: q.device, name: q.name });
  c.webContents.executeJavaScript('window.cast(' + JSON.stringify({ id, sdp: q.sdp, screen: String(d.id), fps: cfg.get('fps') === 60 ? 60 : 30, height: Math.round(d.size.height * d.scaleFactor), sound: WIN && cfg.get('sound') }) + ')', true).catch(() => {});
  try { const sdp = await ans; shareChanged(); return { sdp, session: id, screen: String(d.id) }; } catch (e) { sessions.delete(id); idle(); throw e; }
}
function idle() { clearTimeout(casterIdle); if (!sessions.size) casterIdle = setTimeout(() => { if (!sessions.size) dropCaster(); }, 8000); shareChanged(); }
const fromCaster = (e) => caster && !caster.isDestroyed() && e.sender === caster.webContents;
ipcMain.on('cast:answer', (e, id, sdp) => { if (fromCaster(e)) { waiting.get(id)?.resolve(sdp); waiting.delete(id); } });
ipcMain.on('cast:error', (e, id, msg) => { if (fromCaster(e)) { waiting.get(id)?.reject(new Error(msg)); waiting.delete(id); } });
ipcMain.on('cast:closed', (e, id) => { if (fromCaster(e)) { sessions.delete(id); idle(); } });
function closeRtc(id, device) { const s = sessions.get(id); if (!s || (device && s.device !== device)) return; if (caster && !caster.isDestroyed()) caster.webContents.executeJavaScript('window.uncast(' + JSON.stringify(id) + ')').catch(() => {}); sessions.delete(id); idle(); }
let shotAt = 0, shotLast = null, shotFor = '';
async function shot(id) {
  if (shotLast && shotFor === id && Date.now() - shotAt < 400) return shotLast; const { d } = await source(id), w = Math.min(1600, Math.round(d.size.width * d.scaleFactor)), h = Math.round(w * d.size.height / d.size.width), src = await desktopCapturer.getSources({ types: ['screen'], thumbnailSize: { width: w, height: h } }), s = src.find((x) => x.display_id === String(d.id)) ?? src[0];
  if (!s || s.thumbnail.isEmpty()) throw new Error('Vom HP kommt gerade kein Bild.'); shotLast = s.thumbnail.toJPEG(72); shotAt = Date.now(); shotFor = id; return shotLast;
}
async function setShare(on) { if (on) await share.start(cfg.get('port')); else { await share.stop(); dropCaster(); } cfg.set({ share: !!on }); buildTray(); shareChanged(); return shareInfo(); }
const run = (f, a, ms = 15000) => new Promise((r) => execFile(f, a, { windowsHide: true, timeout: ms }, (e, out) => r({ code: e ? e.code ?? 1 : 0, out: String(out) })));
const fwOk = async () => !WIN || (await run('netsh.exe', ['advfirewall', 'firewall', 'show', 'rule', 'name=DeskBlick', 'dir=in'])).code === 0;
/** Einmalige Freigabe in der Windows-Firewall, nur fuer das eigene Netz (localsubnet). Windows fragt dafuer nach Admin-Rechten. */
async function fwAllow() {
  if (!WIN) return true; const exe = process.execPath, n = 'netsh advfirewall firewall ', args = `/d /s /c "${n}delete rule name=all dir=in program="${exe}" & ${n}add rule name="DeskBlick" dir=in action=allow program="${exe}" remoteip=localsubnet profile=any enable=yes"`;
  await run('powershell.exe', ['-NoProfile', '-NonInteractive', '-Command', `Start-Process -FilePath cmd.exe -ArgumentList '${args.replace(/'/g, "''")}' -Verb RunAs -Wait -WindowStyle Hidden`], 90000); return fwOk();
}

// ---------- Oberflaeche ----------
async function serve(req) {
  const u = new URL(req.url); if (u.host !== 'deskblick') return new Response(null, { status: 404 }); const p = decodeURIComponent(u.pathname), f = path.normalize(path.join(WWW, p === '/' ? 'index.html' : p));
  if (!f.startsWith(WWW + path.sep)) return new Response(null, { status: 403 });
  try { const r = await net.fetch(pathToFileURL(f).href); return new Response(r.body, { headers: { 'Content-Type': TYPES[path.extname(f)] ?? 'application/octet-stream', 'Content-Security-Policy': CSP, 'X-Content-Type-Options': 'nosniff' } }); } catch { return new Response(null, { status: 404 }); }
}
function visibleBounds(b) { return b && screen.getAllDisplays().some((d) => b.x < d.bounds.x + d.bounds.width - 60 && b.x + b.width > d.bounds.x + 60 && b.y >= d.bounds.y - 10 && b.y < d.bounds.y + d.bounds.height - 60) ? b : null; }
function createWindow(show) {
  const b = visibleBounds(cfg.get('bounds'));
  win = new BrowserWindow({ width: b?.width ?? 1240, height: b?.height ?? 780, x: b?.x, y: b?.y, minWidth: 380, minHeight: 520, show: false, backgroundColor: '#1a1536', title: 'DeskBlick', icon: path.join(__dirname, 'icon.ico'), webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, sandbox: true, nodeIntegration: false, spellcheck: false } });
  win.once('ready-to-show', () => { if (show) win.show(); }); win.webContents.setWindowOpenHandler(() => ({ action: 'deny' })); win.webContents.on('will-navigate', (e) => e.preventDefault());
  win.on('close', (e) => { if (!full && !win.isMinimized()) cfg.set({ bounds: win.getNormalBounds() }); if (!quitting && share.running) { e.preventDefault(); if (full) setFull(false); win.hide(); setRate(); hint(); } });
  win.on('closed', () => { win = null; full = false; }); win.on('leave-full-screen', () => { if (full && win && !win.isFullScreen()) { full = false; awake(); emit('full', false); } }); for (const e of ['show', 'hide', 'minimize', 'restore']) win.on(e, setRate);
  win.webContents.on('before-input-event', (_e, i) => { if (i.type === 'keyDown' && (i.key === 'F11' || (i.key === 'Escape' && full))) setFull(!full); }); win.webContents.on('render-process-gone', () => setTimeout(() => win?.reload(), 800));
  win.loadURL(ORIGIN + '/');
}
let hinted = false; function hint() { if (hinted || !tray || !WIN) return; hinted = true; tray.displayBalloon({ title: 'DeskBlick läuft weiter', content: 'Die WLAN-Freigabe ist an. Beenden geht hier über das Symbol unten rechts.', icon: nativeImage.createFromPath(path.join(__dirname, 'icon.ico')) }); }
function open() { if (!win) createWindow(true); else { if (win.isMinimized()) win.restore(); win.show(); win.focus(); } }
function buildTray() {
  if (!tray) { try { tray = new Tray(path.join(__dirname, 'icon.ico')); } catch { return; } tray.setToolTip('DeskBlick'); tray.on('click', open); }
  const hp = cfg.get('role') === 'hp';
  tray.setContextMenu(Menu.buildFromTemplate([{ label: 'DeskBlick öffnen', click: open }, ...(hp ? [{ label: 'Übersicht im Vollbild', click: () => { if (!win) createWindow(false); emit('go', 'cockpit'); setFull(true); } }, { label: 'Im WLAN zeigen', type: 'checkbox', checked: share.running, click: (m) => setShare(m.checked).catch(() => buildTray()) }] : []), { type: 'separator' }, { label: 'Beenden', click: () => { quitting = true; app.quit(); } }]));
}
const PUBLIC = ['role', 'screen', 'autostart', 'startFull', 'keepAwake', 'sound', 'fps'];
const pub = () => Object.fromEntries(PUBLIC.map((k) => [k, cfg.get(k)]));

if (!app.requestSingleInstanceLock()) app.quit();
else {
  app.on('second-instance', open);
  app.on('before-quit', () => { quitting = true; probeStop = true; try { probe?.stdin.end(); } catch { /* schon weg */ } });
  app.on('window-all-closed', () => { if (!share?.running) app.quit(); });
  app.whenReady().then(async () => {
    cfg = new Config(path.join(app.getPath('userData'), 'deskblick.json')); Menu.setApplicationMenu(null); protocol.handle('app', serve);
    session.defaultSession.setPermissionRequestHandler((w, p, cb) => cb(p === 'media' && w.getURL().startsWith(ORIGIN + '/'))); session.defaultSession.setPermissionCheckHandler((_w, p, o) => p === 'media' && String(o).startsWith(ORIGIN));
    share = new Share(WWW, { hello, status: (since) => ({ s: state.s, h: state.since(since), screens: screens(), model: model(), viewers: sessions.size, version: app.getVersion() }), rtc, closeRtc, shot, devices: () => cfg.get('devices'), saveDevices: (l) => cfg.set({ devices: l }), changed: shareChanged });
    const hp = cfg.get('role') === 'hp', quiet = AUTO && hp && !cfg.get('startFull');
    if (hp && cfg.get('share')) await share.start(cfg.get('port')).catch(() => {});
    createWindow(!quiet && !(AUTO && hp)); buildTray(); startProbe(); if (AUTO && hp && cfg.get('startFull')) win.webContents.once('did-finish-load', () => setFull(true)); if (UPDATED) win.webContents.once('did-finish-load', () => emit('updated', app.getVersion()));
    screen.on('display-added', screensChanged); screen.on('display-removed', screensChanged); screen.on('display-metrics-changed', (_e, _d, w) => { if (w.includes('bounds')) screensChanged(); });
    setInterval(() => { setRate(); if (share.running) shareChanged(); }, 5000);
  });
}

const handle = (n, fn) => ipcMain.handle(n, (e, ...a) => { if (!win || e.sender !== win.webContents || !e.senderFrame?.url.startsWith(ORIGIN + '/')) throw new Error('Unbekannter Absender'); return fn(...a); });
handle('init', () => ({ version: app.getVersion(), cfg: pub(), screens: screens(), full, share: shareInfo(), model: model(), s: state.s, h: state.hist, host: require('node:os').hostname() }));
handle('set', (o) => {
  const c = {}; for (const k of PUBLIC) if (k in o) c[k] = o[k]; if ('role' in c && !['hp', 'viewer', null].includes(c.role)) delete c.role; const before = cfg.get('role'); cfg.set(c);
  if ('autostart' in c || 'role' in c) app.setLoginItemSettings({ openAtLogin: cfg.get('autostart') && cfg.get('role') === 'hp', path: process.execPath, args: ['--auto'] });
  if ('keepAwake' in c) awake(); if ('screen' in c && full) setFull(true);
  if ('role' in c && c.role !== before) { if (c.role === 'hp') { probeStop = false; startProbe(); } else { probe?.stdin.end(); setShare(false); } buildTray(); } return pub();
});
handle('ask', (c) => { if (['usb', 'log', 'slow', 'extend', 'clone'].includes(c)) ask(c); });
handle('full', (on) => setFull(on)); handle('share', (on) => setShare(on)); handle('share-info', shareInfo); handle('firewall', async (fix) => (fix ? fwAllow() : fwOk()));
handle('device-remove', (id) => { cfg.set({ devices: cfg.get('devices').filter((d) => d.id !== id) }); for (const [s, v] of sessions) if (v.device === id) closeRtc(s); shareChanged(); });
handle('discover', () => discover()); handle('request', async (q) => { const r = await request(q); return r.bytes ? { status: r.status, bytes: new Uint8Array(r.bytes) } : r; });
handle('open-url', (u) => { if (/^https:\/\/github\.com\/Orgoner-DE\//.test(u) || u === 'ms-settings:display') return shell.openExternal(u); });
handle('install', async ({ url, sha256, size }) => {
  if (!url.startsWith(RELEASE) || !/^[0-9a-f]{64}$/.test(sha256)) throw new Error('Unbekannte Update-Quelle.'); if (!WIN) throw new Error('Nur unter Windows.');
  const r = await net.fetch(url); if (!r.ok) throw new Error('Download-Fehler ' + r.status + '.'); const file = path.join(app.getPath('temp'), 'DeskBlick-Setup-' + crypto.randomUUID() + '.exe'), h = crypto.createHash('sha256'), out = fs.createWriteStream(file); let done = 0;
  for await (const c of r.body) { h.update(c); done += c.length; if (!out.write(c)) await new Promise((x) => out.once('drain', x)); emit('download', { done, total: size }); } await new Promise((x) => out.end(x));
  if (h.digest('hex') !== sha256) { fs.unlinkSync(file); throw new Error('Die Prüfsumme stimmt nicht. Es wurde nichts installiert.'); }
  spawn(file, ['/S', '/R'], { detached: true, stdio: 'ignore' }).unref(); quitting = true; setTimeout(() => app.quit(), 600);
});
