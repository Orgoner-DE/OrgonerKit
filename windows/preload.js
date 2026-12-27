'use strict';
const { contextBridge, ipcRenderer } = require('electron');
const call = (n, ...a) => ipcRenderer.invoke(n, ...a).catch((e) => { throw new Error(String(e.message).replace(/^Error invoking remote method '[^']*': (Error: )?/, '')); });
contextBridge.exposeInMainWorld('dbWin', { call, on: (f) => ipcRenderer.on('event', (_e, n, d) => f(n, d)) });
