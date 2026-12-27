'use strict';
// Sammelt die Zeilen der Messung zu einem Gesamtbild und fuehrt den Verlauf der letzten 10 Minuten.
const KEEP = 600;
class State {
  constructor() {
    this.s = { at: 0, sys: null, cpu: null, cores: [], mem: null, temp: null, gpu: null, disk: null, net: null, uptime: 0, top: [], drives: [], adapters: [], internet: null, router: null, displays: [], usb: [], log: [] };
    this.hist = []; // [Zeit, Prozessor, Speicher %, Temperatur, runter, rauf, Festplatte %]
    this.errors = 0;
  }
  line(text, now = Date.now()) {
    let o; try { o = JSON.parse(text); } catch { this.errors++; return null; }
    const s = this.s, { t, ...d } = o;
    if (t === 'fast') {
      Object.assign(s, d, { at: now });
      const m = s.mem ? Math.round(s.mem.used / s.mem.total * 1000) / 10 : null;
      this.hist.push([now, s.cpu, m, s.temp, s.net?.down ?? null, s.net?.up ?? null, s.disk?.busy ?? null]); while (this.hist.length > KEEP) this.hist.shift();
    } else if (t === 'slow') Object.assign(s, d); else if (t === 'sys') s.sys = d; else if (t === 'usb') s.usb = d.list; else if (t === 'log') s.log = d.list; else if (t === 'err') this.errors++; else if (t !== 'topology') return null;
    return t;
  }
  since(at) { let i = this.hist.length; while (i > 0 && this.hist[i - 1][0] > at) i--; return this.hist.slice(i); }
}
module.exports = { State, KEEP };
