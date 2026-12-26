// Paulines Welt – Windows-App (Electron). Spieldateien liegen in web/, ausgeliefert über app://paulines (sicherer Ursprung).
const { app, BrowserWindow, protocol, session, shell, Menu, ipcMain, screen } = require('electron');
const path = require('path');
const fs = require('fs');

protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true, corsEnabled: true } }]);
app.commandLine.appendSwitch('autoplay-policy', 'no-user-gesture-required');
app.commandLine.appendSwitch('disable-renderer-backgrounding');
app.commandLine.appendSwitch('disable-background-timer-throttling');
app.commandLine.appendSwitch('enable-gpu-rasterization');
app.commandLine.appendSwitch('ignore-gpu-blocklist');

const WEB = path.join(__dirname, 'web');
const MIME = { '.html': 'text/html', '.js': 'text/javascript', '.json': 'application/json', '.webmanifest': 'application/json', '.css': 'text/css', '.png': 'image/png', '.svg': 'image/svg+xml', '.wasm': 'application/wasm', '.tflite': 'application/octet-stream', '.data': 'application/octet-stream', '.binarypb': 'application/octet-stream' };
let win = null;

if (!app.requestSingleInstanceLock()) app.quit();
app.on('second-instance', () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });

function tvDisplay() {
  const all = screen.getAllDisplays(), prim = screen.getPrimaryDisplay();
  const ext = all.filter(d => d.id !== prim.id);
  return ext.sort((a, b) => b.size.width * b.size.height - a.size.width * a.size.height)[0] || null;
}
function moveToTv() {
  const d = tvDisplay();
  if (!d || !win) return false;
  win.setFullScreen(false);
  win.setBounds({ x: d.bounds.x + 40, y: d.bounds.y + 40, width: Math.min(1280, d.bounds.width - 80), height: Math.min(800, d.bounds.height - 80) });
  setTimeout(() => win && win.setFullScreen(true), 300);
  return true;
}

app.whenReady().then(() => {
  protocol.handle('app', async (req) => {
    const u = new URL(req.url);
    let p = decodeURIComponent(u.pathname);
    if (!p || p === '/') p = '/index.html';
    const file = path.join(WEB, path.normalize(p).replace(/^[\\/]+/, ''));
    if (!file.startsWith(WEB)) return new Response('Forbidden', { status: 403 });
    try {
      const data = await fs.promises.readFile(file);
      return new Response(data, { headers: { 'content-type': MIME[path.extname(file).toLowerCase()] || 'application/octet-stream', 'cache-control': 'no-cache' } });
    } catch (e) { return new Response('Not found', { status: 404 }); }
  });
  // Auto-Freigabe: Kamera (KI) und Vollbild ohne Nachfrage
  const ok = p => ['media', 'fullscreen', 'mediaKeySystem'].includes(p);
  session.defaultSession.setPermissionRequestHandler((wc, perm, cb) => cb(ok(perm)));
  session.defaultSession.setPermissionCheckHandler((wc, perm) => ok(perm));
  Menu.setApplicationMenu(null);

  win = new BrowserWindow({
    width: 1280, height: 800, minWidth: 640, minHeight: 480, backgroundColor: '#2a1f5e', title: 'Paulines Welt',
    icon: path.join(__dirname, 'icon.png'), autoHideMenuBar: true, show: false,
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, nodeIntegration: false, sandbox: true, backgroundThrottling: false }
  });
  win.once('ready-to-show', () => { win.show(); if (tvDisplay()) moveToTv(); });
  win.loadURL('app://paulines/index.html');
  win.webContents.setWindowOpenHandler(({ url }) => { if (/^https:\/\//.test(url)) shell.openExternal(url); return { action: 'deny' }; });
  win.webContents.on('will-navigate', (e, url) => { if (!url.startsWith('app://')) { e.preventDefault(); if (/^https:\/\//.test(url)) shell.openExternal(url); } });
  win.webContents.on('before-input-event', (e, i) => {
    if (i.type === 'keyDown' && i.key === 'F11') { win.setFullScreen(!win.isFullScreen()); e.preventDefault(); }
  });
  // Smart-TV / zweiter Bildschirm angesteckt -> Spiel springt automatisch hin
  screen.on('display-added', () => setTimeout(() => { if (moveToTv()) win.webContents.executeJavaScript('window.onTvMode&&onTvMode(true)').catch(() => {}); }, 800));
  screen.on('display-removed', () => { if (!tvDisplay() && win) { win.setFullScreen(false); win.center(); } });
});
ipcMain.on('open', (e, url) => { if (typeof url === 'string' && /^https:\/\//.test(url)) shell.openExternal(url); });
ipcMain.handle('totv', () => moveToTv());
ipcMain.on('ver', e => { e.returnValue = app.getVersion(); });
app.on('window-all-closed', () => app.quit());
