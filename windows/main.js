const { app, BrowserWindow, Menu, shell, ipcMain, session } = require('electron');
const path = require('path');
const { spawn } = require('child_process');

let win;
const downloads = new Map();   // id -> Electron DownloadItem
let dlSeq = 0;

function binDir(){
  return app.isPackaged ? path.join(process.resourcesPath, 'bin')
                        : path.join(__dirname, 'resources', 'bin');
}
function dlDir(){ return app.getPath('downloads'); }

function createWindow(){
  win = new BrowserWindow({
    width: 1360, height: 860, minWidth: 940, minHeight: 600,
    backgroundColor: '#05070a',
    title: 'PhantomNet',
    icon: path.join(__dirname, 'build', 'icon.png'),
    autoHideMenuBar: true,
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false,
      webviewTag: true,
      preload: path.join(__dirname, 'preload.js')
    }
  });
  Menu.setApplicationMenu(null);
  win.loadFile(path.join(__dirname, 'app', 'shell.html'));
}

// ---------- file downloads (will-download) with pause/resume/cancel ----------
function wireDownloads(sess){
  sess.on('will-download', (e, item) => {
    const id = ++dlSeq;
    downloads.set(id, item);
    const save = path.join(dlDir(), item.getFilename());
    item.setSavePath(save);
    const send = (type) => { if (win && !win.isDestroyed()) win.webContents.send('dl', {
      id, type,
      name: item.getFilename(),
      received: item.getReceivedBytes(),
      total: item.getTotalBytes(),
      state: item.getState(),
      path: save
    }); };
    send('start');
    item.on('updated', (_ev, state) => send(state === 'interrupted' ? 'interrupted' : 'progress'));
    item.once('done', (_ev, state) => { send(state); downloads.delete(id); });
  });
}

app.on('web-contents-created', (_e, contents) => {
  if (contents.getType() === 'webview') {
    contents.setWindowOpenHandler(({ url }) => {
      if (win && !win.isDestroyed() && /^https?:/.test(url)) win.webContents.send('open-tab', url);
      return { action: 'deny' };
    });
  }
});

app.whenReady().then(() => {
  wireDownloads(session.defaultSession);
  createWindow();
  app.on('activate', () => { if (BrowserWindow.getAllWindows().length === 0) createWindow(); });
});
app.on('window-all-closed', () => { if (process.platform !== 'darwin') app.quit(); });

// ---------- IPC ----------
ipcMain.handle('app-version', () => app.getVersion());
ipcMain.handle('open-downloads', () => shell.openPath(dlDir()));
ipcMain.handle('open-external', (_e, url) => { if (/^https?:/.test(url)) shell.openExternal(url); });
ipcMain.on('download-url', (_e, url) => { try { if (/^https?:/.test(url)) session.defaultSession.downloadURL(url); } catch (err) {} });

ipcMain.on('dl-ctl', (_e, { id, action }) => {
  const it = downloads.get(id); if (!it) return;
  if (action === 'pause' && it.canResume() === false) it.pause();
  else if (action === 'pause') it.pause();
  else if (action === 'resume') it.resume();
  else if (action === 'cancel') it.cancel();
});

// ---------- media grabber (bundled yt-dlp + ffmpeg) ----------
function grab(url, mode){
  const id = 'yt' + (++dlSeq);
  const bin = binDir();
  const ytdlp = path.join(bin, process.platform === 'win32' ? 'yt-dlp.exe' : 'yt-dlp');
  const out = path.join(dlDir(), '%(title).180B [%(id)s].%(ext)s');
  let args = ['--no-playlist','--no-part','--newline','--restrict-filenames',
              '--ffmpeg-location', bin, '-o', out];
  if (mode === 'audio') args = args.concat(['-x','--audio-format','mp3','--audio-quality','0']);
  else args = args.concat(['-f','bv*+ba/b','--merge-output-format','mp4']);
  args.push(url);

  const send = (type, extra) => { if (win && !win.isDestroyed())
    win.webContents.send('grab', Object.assign({ id, url, type }, extra || {})); };

  send('start', { name: url });
  let proc;
  try { proc = spawn(ytdlp, args, { windowsHide: true }); }
  catch (err) { send('error', { msg: 'yt-dlp nicht gefunden: ' + err.message }); return; }

  let title = url, lastPct = 0;
  const line = (buf) => String(buf).split(/\r?\n/).forEach(l => {
    if (!l) return;
    let m = l.match(/\[download\]\s+([\d.]+)%/);
    if (m){ const p = Math.round(parseFloat(m[1])); if (p !== lastPct){ lastPct = p; send('progress', { pct: p, name: title }); } }
    m = l.match(/\[download\] Destination:\s+(.+)/); if (m) title = path.basename(m[1].trim());
    m = l.match(/Merging formats into "(.+)"/); if (m) title = path.basename(m[1].trim());
    if (/^ERROR/i.test(l)) send('error', { msg: l.slice(0, 300) });
  });
  proc.stdout.on('data', line);
  proc.stderr.on('data', line);
  proc.on('error', (err) => send('error', { msg: err.message }));
  proc.on('close', (code) => send(code === 0 ? 'done' : 'error', { name: title, msg: code === 0 ? '' : ('Beendet mit Code ' + code) }));
}
ipcMain.on('grab', (_e, { url, mode }) => { if (url) grab(url, mode || 'video'); });
