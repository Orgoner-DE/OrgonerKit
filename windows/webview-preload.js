const { contextBridge, ipcRenderer } = require('electron');

function onHome(){
  try { return location.href.indexOf('home.html') >= 0 || location.protocol === 'file:'; }
  catch (e) { return false; }
}

contextBridge.exposeInMainWorld('Phantom', {
  navigate: (u) => ipcRenderer.sendToHost('phantom', { pn: 'navigate', url: u }),
  download: (u) => { if (onHome()) ipcRenderer.sendToHost('phantom', { pn: 'download', url: u }); },
  grabMedia:(u) => { if (onHome()) ipcRenderer.sendToHost('phantom', { pn: 'grab', url: u }); },
  version: () => '1.0.0'
});
