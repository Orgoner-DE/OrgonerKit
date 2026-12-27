'use strict';
// Einstellungen in einer kleinen JSON-Datei. Liegen im Benutzerprofil und ueberleben jedes Update.
const fs = require('node:fs'), path = require('node:path'), crypto = require('node:crypto');
const DEFAULTS = {
  role: null,            // 'hp' = dieser PC wird angezeigt, 'viewer' = dieser PC schaut zu
  screen: 'auto',        // Bildschirm fuer die Uebersicht: 'auto' oder die Kennung
  autostart: false, startFull: true, keepAwake: true,
  share: false, sound: true, fps: 30, port: 47800, id: null, devices: [],
  bounds: null,
};
class Config {
  constructor(file) {
    this.file = file; let d = {};
    try { d = JSON.parse(fs.readFileSync(file, 'utf8')); } catch { try { d = JSON.parse(fs.readFileSync(file + '.alt', 'utf8')); } catch { /* erster Start */ } }
    this.data = { ...DEFAULTS, ...(d && typeof d === 'object' ? d : {}) };
    if (!this.data.id) this.set({ id: crypto.randomUUID() });
  }
  get(k) { return this.data[k]; }
  set(o) {
    Object.assign(this.data, o); fs.mkdirSync(path.dirname(this.file), { recursive: true });
    // erst daneben schreiben, dann tauschen: ein Stromausfall kostet so nie die Einstellungen
    const t = this.file + '.neu'; fs.writeFileSync(t, JSON.stringify(this.data, null, 1)); try { fs.copyFileSync(this.file, this.file + '.alt'); } catch { /* noch keine da */ } fs.renameSync(t, this.file);
  }
}
module.exports = { Config, DEFAULTS };
