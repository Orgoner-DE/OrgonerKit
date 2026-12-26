const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('DesktopApp', {
  openUrl: (u) => ipcRenderer.send('open', String(u)),
  toTv: () => ipcRenderer.invoke('totv'),
  version: () => ipcRenderer.sendSync('ver')
});
