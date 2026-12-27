// SPDX-License-Identifier: AGPL-3.0-only
'use strict';
const { app, BrowserWindow, protocol, net, ipcMain, dialog, shell, session, Menu } = require('electron'), path = require('node:path'), fs = require('node:fs'), crypto = require('node:crypto'), { spawn } = require('node:child_process'), { pathToFileURL } = require('node:url'), lan = require('./lan.js');
const WWW = path.join(__dirname, 'www'), ORIGIN = 'app://schichtwerk', RELEASE = 'https://github.com/Orgoner-DE/OrgonerKit/releases/download/schichtwerk-v';
const CSP = "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; worker-src 'self'; connect-src 'self' https://api.github.com; object-src 'none'; base-uri 'none'; form-action 'none'";
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.mjs': 'text/javascript', '.css': 'text/css', '.json': 'application/json', '.wasm': 'application/wasm', '.svg': 'image/svg+xml', '.woff2': 'font/woff2' };
protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true, codeCache: true } }]);
app.commandLine.appendSwitch('enable-unsafe-swiftshader'); // Rechner ohne nutzbare Grafikkarte: 3D in Software. Die App zeigt nur eigene Inhalte.
let win = null, isReady = false; const opened = new Map(), queue = [], emit = (n, d) => win?.webContents.send('event', n, d);
const cfgFile = () => path.join(app.getPath('userData'), 'shell.json'), cfg = () => { try { return JSON.parse(fs.readFileSync(cfgFile(), 'utf8')); } catch { return {}; } }, put = (o) => fs.writeFileSync(cfgFile(), JSON.stringify({ ...cfg(), ...o }));
const pins = { get: (k) => cfg().pins?.[k], set: (k, v) => put({ pins: { ...cfg().pins, [k]: v } }) };
function openFile(f) { try { if (!/\.(stl|3mf|obj|step|stp|gcode)$/i.test(f) || !fs.statSync(f).isFile()) return; } catch { return; } const id = crypto.randomUUID(); opened.set(id, f); const d = { url: ORIGIN + '/_open/' + id, name: path.basename(f) }; isReady ? emit('open', d) : queue.push(d); }
const fromArgs = (argv) => argv.slice(1).filter((a) => !a.startsWith('-')).forEach(openFile);
if (!app.requestSingleInstanceLock()) app.quit();
else {
  app.on('second-instance', (_e, argv) => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } fromArgs(argv); });
  app.whenReady().then(() => {
    Menu.setApplicationMenu(null); session.defaultSession.setPermissionRequestHandler((_w, _p, cb) => cb(false));
    protocol.handle('app', async (req) => {
      const u = new URL(req.url); if (u.host !== 'schichtwerk') return new Response(null, { status: 404 }); let p = decodeURIComponent(u.pathname), file;
      if (p.startsWith('/_open/')) { file = opened.get(p.slice(7)); if (!file) return new Response(null, { status: 404 }); } else { file = path.normalize(path.join(WWW, p === '/' ? 'index.html' : p)); if (!file.startsWith(WWW + path.sep)) return new Response(null, { status: 403 }); }
      try { const r = await net.fetch(pathToFileURL(file).href); return new Response(r.body, { headers: { 'Content-Type': TYPES[path.extname(file).toLowerCase()] ?? 'application/octet-stream', 'Content-Security-Policy': p.startsWith('/vendor/occt/') ? CSP.replace("'wasm-unsafe-eval'", "'unsafe-eval'") : CSP, 'Cross-Origin-Opener-Policy': 'same-origin', 'Cross-Origin-Embedder-Policy': 'require-corp', 'Cross-Origin-Resource-Policy': 'same-origin', 'X-Content-Type-Options': 'nosniff' } }); } catch { return new Response(null, { status: 404 }); }
    });
    const b = cfg().bounds; win = new BrowserWindow({ width: b?.width ?? 1380, height: b?.height ?? 860, x: b?.x, y: b?.y, minWidth: 420, minHeight: 560, backgroundColor: '#0b0d14', title: 'SchichtWerk', icon: path.join(__dirname, 'icon.ico'), webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, sandbox: true, nodeIntegration: false, webviewTag: false, spellcheck: false } });
    if (cfg().max) win.maximize(); win.on('close', () => put({ max: win.isMaximized(), bounds: win.getNormalBounds() })); win.on('closed', () => { win = null; });
    win.webContents.setWindowOpenHandler(() => ({ action: 'deny' })); win.webContents.on('will-navigate', (e) => e.preventDefault()); win.loadURL(ORIGIN + '/'); fromArgs(process.argv.slice(app.isPackaged ? 0 : 1));
  });
  app.on('window-all-closed', () => app.quit());
}
const handle = (n, fn) => ipcMain.handle(n, (e, ...a) => { if (!e.senderFrame?.url.startsWith(ORIGIN + '/')) throw new Error('Unbekannter Absender'); return fn(...a); });
handle('save', async (name, bytes) => { const ext = /\.gcode\.3mf$/i.test(name) ? 'gcode.3mf' : name.split('.').pop(), r = await dialog.showSaveDialog(win, { defaultPath: path.join(cfg().dir ?? app.getPath('documents'), name), filters: [{ name: ext.toUpperCase(), extensions: [ext] }, { name: 'Alle Dateien', extensions: ['*'] }] }); if (r.canceled || !r.filePath) return null; await fs.promises.writeFile(r.filePath, Buffer.from(bytes)); put({ dir: path.dirname(r.filePath) }); return r.filePath; });
handle('open-url', (u) => { if (/^https:\/\/(github\.com|orgoner-de\.github\.io)\//.test(u)) return shell.openExternal(u); });
handle('discover', () => lan.discover()); handle('send', (job, bytes) => lan.send(job, Buffer.from(bytes), pins, (p) => emit('send', p)));
handle('install', async ({ url, sha256, size }) => {
  if (!url.startsWith(RELEASE) || !/^[0-9a-f]{64}$/.test(sha256)) throw new Error('Unbekannte Update-Quelle.'); const r = await net.fetch(url); if (!r.ok) throw new Error('Download-Fehler ' + r.status); const file = path.join(app.getPath('temp'), 'SchichtWerk-Setup-' + crypto.randomUUID() + '.exe'), h = crypto.createHash('sha256'), out = fs.createWriteStream(file); let done = 0;
  for await (const c of r.body) { h.update(c); done += c.length; if (!out.write(c)) await new Promise((x) => out.once('drain', x)); emit('download', { done, total: size }); } await new Promise((x) => out.end(x)); if (h.digest('hex') !== sha256) { fs.unlinkSync(file); throw new Error('Die Prüfsumme stimmt nicht. Es wurde nichts installiert.'); }
  spawn(file, [], { detached: true, stdio: 'ignore' }).unref(); setTimeout(() => app.quit(), 1200);
});
ipcMain.on('ready', () => { isReady = true; for (const d of queue.splice(0)) emit('open', d); });
