'use strict';
const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('dbCast', { answer: (id, sdp) => ipcRenderer.send('cast:answer', id, sdp), error: (id, m) => ipcRenderer.send('cast:error', id, String(m)), closed: (id) => ipcRenderer.send('cast:closed', id) });
