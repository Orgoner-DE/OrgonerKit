const { contextBridge, ipcRenderer } = require('electron');
const path = require('path');

contextBridge.exposeInMainWorld('PhantomMain', {
  webviewPreload: 'file://' + path.join(__dirname, 'webview-preload.js').replace(/\\/g, '/'),
  version: () => ipcRenderer.invoke('app-version'),
  openDownloads: () => ipcRenderer.invoke('open-downloads'),
  openExternal: (u) => ipcRenderer.invoke('open-external', u),
  downloadUrl: (u) => ipcRenderer.send('download-url', u),
  grab: (url, mode) => ipcRenderer.send('grab', { url, mode }),
  dlCtl: (id, action) => ipcRenderer.send('dl-ctl', { id, action }),
  onDl: (cb) => ipcRenderer.on('dl', (_e, d) => cb(d)),
  onGrab: (cb) => ipcRenderer.on('grab', (_e, d) => cb(d)),
  onOpenTab: (cb) => ipcRenderer.on('open-tab', (_e, url) => cb(url))
});
