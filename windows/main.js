const { app, BrowserWindow, Menu, shell } = require('electron');
const path = require('path');
function createWindow(){
  const win = new BrowserWindow({
    width: 1280, height: 820, minWidth: 900, minHeight: 600,
    backgroundColor: '#05070A',
    title: 'SIGNAL//NOISE',
    icon: path.join(__dirname, 'build', 'icon.png'),
    autoHideMenuBar: true,
    webPreferences: { contextIsolation: true, nodeIntegration: false }
  });
  Menu.setApplicationMenu(null);
  win.loadFile(path.join(__dirname, 'app', 'index.html'));
  // open external links (update downloads / release page) in the system browser
  win.webContents.setWindowOpenHandler(({url})=>{ if(/^https?:/.test(url)) shell.openExternal(url); return {action:'deny'}; });
  win.webContents.on('will-navigate',(e,url)=>{ if(/^https?:/.test(url)){ e.preventDefault(); shell.openExternal(url); } });
}
app.whenReady().then(()=>{ createWindow(); app.on('activate',()=>{ if(BrowserWindow.getAllWindows().length===0) createWindow(); }); });
app.on('window-all-closed',()=>{ if(process.platform!=='darwin') app.quit(); });
