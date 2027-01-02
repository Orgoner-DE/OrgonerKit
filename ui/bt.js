/* 2H4Y // BLAUZAHN – Funkpaket-Dekoder. Eine Stelle fuer alle Quellen: Android, Windows, ESP32 liefern Rohdaten (Hex). */
(function (root) {
  'use strict';
  const h2 = (s, i) => parseInt(s.substr(i * 2, 2), 16);
  const table = t => { const m = new Map(); for (const l of (t || '').split('\n')) { const i = l.indexOf(' '); if (i > 0) m.set(parseInt(l.slice(0, i), 16), l.slice(i + 1)); } return m; };
  let CO, SV, OU;
  const company = id => (CO || (CO = table(root.BT_CO))).get(id) || '';
  const EXTRA = { 0x110a: 'Audioquelle', 0x110b: 'Audioempfänger (A2DP)', 0x110e: 'Fernbedienung (AVRCP)', 0x111e: 'Freisprechen (HFP)', 0x1108: 'Headset', 0x1101: 'Serielle Verbindung (SPP)', 0x1124: 'Eingabegerät (HID)', 0x1200: 'Gerätekennung', 0x180f: 'Akkustand', 0x180a: 'Geräteinformationen', 0x180d: 'Herzfrequenz', 0x1812: 'Eingabegerät (HID)', 0x181a: 'Umgebungssensor', 0x1800: 'Allgemeiner Zugriff', 0x1801: 'Allgemeine Attribute', 0x1826: 'Fitnessgerät', 0x1816: 'Rad-Sensor', 0x1818: 'Leistungsmesser', 0x1809: 'Thermometer', 0x1810: 'Blutdruck', 0xfe2c: 'Google Fast Pair', 0xfeaa: 'Eddystone / Google', 0xfd5a: 'Samsung SmartTag', 0xfeed: 'Tile', 0xfeec: 'Tile', 0xfd84: 'Tile', 0xfe33: 'Chipolo', 0xfcb2: 'Tracker-Hinweis (DULT)', 0xfef3: 'Google Nearby', 0xfe9f: 'Google', 0xfcf1: 'Google', 0xfd6f: 'Begegnungs-Mitteilung', 0xffe0: 'Serielles Modul (HM-10)', 0xfff0: 'Herstellerdienst', 0xfe95: 'Xiaomi', 0xfd3d: 'SwitchBot', 0xfcd2: 'BTHome-Sensor', 0xfff6: 'Matter' };
  const service = u => { if (typeof u === 'string') { if (/^6e400001/i.test(u)) return 'Nordic UART'; return ''; } return EXTRA[u] || (SV || (SV = table(root.BT_SV))).get(u) || ''; };
  const oui = a => {
    if (!root.BT_OUI) return '';
    if (!OU) { OU = new Map(); for (const l of root.BT_OUI.split('\n')) { const i = l.indexOf('\t'), n = l.slice(0, i); for (let k = i + 1; k < l.length; k += 6) OU.set(l.substr(k, 6), n); } root.BT_OUI = ' '; }
    return OU.get(a.replace(/:/g, '').slice(0, 6).toUpperCase()) || '';
  };
  const text = x => { const b = new Uint8Array(x.length / 2); for (let i = 0; i < b.length; i++) b[i] = h2(x, i); return new TextDecoder('utf-8').decode(b).replace(/[\u0000-\u001f\u007f\u200b-\u200f\u202a-\u202e\u2066-\u2069]/g, '').trim(); };
  const le16 = (x, i) => h2(x, i) | h2(x, i + 1) << 8;
  const u128 = x => { const r = x.match(/../g).reverse().join(''); return r.replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, '$1-$2-$3-$4-$5'); };
  const s8 = v => v > 127 ? v - 256 : v;

  /* AD-Strukturen: Laenge, Typ, Daten – bricht bei kaputten Laengen sauber ab */
  function parseAD(hex) {
    const o = { name: '', flags: null, u: [], tx: null, app: null, cod: null, mfr: [], sd: [], raw: [] };
    hex = (hex || '').toLowerCase(); if (/[^0-9a-f]/.test(hex)) return o;
    const add = u => { if (o.u.indexOf(u) < 0) o.u.push(u); };
    for (let i = 0, n = hex.length >> 1; i < n;) {
      const l = h2(hex, i); if (!l) { i++; continue; } if (i + 1 + l > n) break;
      const t = h2(hex, i + 1), d = hex.substr((i + 2) * 2, (l - 1) * 2), dl = l - 1; i += 1 + l; o.raw.push([t, d]);
      if (t === 1 && dl) o.flags = h2(d, 0);
      else if (t === 2 || t === 3) for (let k = 0; k + 1 < dl; k += 2) add(le16(d, k));
      else if (t === 6 || t === 7) for (let k = 0; k + 15 < dl; k += 16) add(u128(d.substr(k * 2, 32)));
      else if (t === 9 || (t === 8 && !o.name)) o.name = text(d) || o.name;
      else if (t === 10 && dl) o.tx = s8(h2(d, 0));
      else if (t === 13 && dl >= 3) o.cod = h2(d, 0) | h2(d, 1) << 8 | h2(d, 2) << 16;
      else if (t === 22 && dl >= 2) { const u = le16(d, 0); add(u); o.sd.push({ u, d: d.slice(4) }); }
      else if (t === 25 && dl >= 2) o.app = le16(d, 0);
      else if (t === 255 && dl >= 2) o.mfr.push({ id: le16(d, 0), d: d.slice(4) });
    }
    return o;
  }

  const CATS = { audio: 'Audio', phone: 'Handy', pc: 'Computer', wear: 'Uhr & Fitness', tracker: 'Tracker', input: 'Eingabe', tv: 'TV & Streaming', sensor: 'Sensor & Smart Home', beacon: 'Funkbake', other: 'Sonstiges' };
  const MAJOR = { 1: 'pc', 2: 'phone', 4: 'audio', 5: 'input', 7: 'wear', 8: 'other', 9: 'wear' };
  const AV = { 1: 'Headset', 2: 'Freisprechanlage', 4: 'Mikrofon', 5: 'Lautsprecher', 6: 'Kopfhörer', 7: 'Tragbarer Lautsprecher', 8: 'Autoradio', 9: 'Set-Top-Box', 10: 'HiFi-Gerät', 11: 'Videorekorder', 12: 'Kamera', 13: 'Camcorder', 14: 'Monitor', 15: 'Fernseher', 16: 'Videokonferenz', 18: 'Spielzeug' };
  const APP = { 1: ['phone', 'Handy'], 2: ['pc', 'Computer'], 3: ['wear', 'Uhr'], 5: ['tv', 'Anzeige'], 6: ['input', 'Fernbedienung'], 7: ['wear', 'Brille'], 8: ['tracker', 'Anhänger'], 10: ['audio', 'Medienplayer'], 12: ['sensor', 'Thermometer'], 13: ['wear', 'Herzfrequenz-Sensor'], 15: ['input', 'Eingabegerät'], 17: ['wear', 'Laufsensor'], 18: ['wear', 'Rad-Sensor'], 21: ['sensor', 'Sensor'], 22: ['sensor', 'Leuchte'], 33: ['audio', 'Lautsprecher'], 34: ['audio', 'Audioquelle'], 37: ['audio', 'Kopfhörer'], 41: ['audio', 'Hörgerät'] };
  const NAMES = [[/airtag|smarttag|\btile\b|chipolo|pebblebee/i, 'tracker', 'Schlüsselfinder'], [/watch|\bband\b|\bfit\b|amazfit|garmin|fenix|forerunner|whoop|\bgts?\b.*\d/i, 'wear', 'Uhr oder Armband'], [/\btv\b|bravia|chromecast|fire ?tv|roku|soundbar.*tv|\[lg\]|beamer|projector/i, 'tv', 'Fernseher oder Streaming'], [/buds|airpods|pods|headphone|earphone|headset|\bwh-|\bwf-|jabra|kopfh|bose|\bqc ?\d*\b/i, 'audio', 'Kopfhörer'], [/speaker|\bjbl|boom|lautsprecher|soundcore|soundlink|marshall|\bbox\b|soundbar|\bbt[- _]?audio/i, 'audio', 'Lautsprecher'], [/iphone|galaxy|pixel|redmi|poco|xiaomi \d|oneplus|handy/i, 'phone', 'Handy'], [/macbook|laptop|desktop|thinkpad|imac|\bpc\b/i, 'pc', 'Computer'], [/keyboard|mouse|\bmx |controller|gamepad|joy-?con|tastatur|maus|dualsense|xbox/i, 'input', 'Eingabegerät'], [/hue|bulb|\bled|lamp|plug|lywsd|govee|switchbot|thermo|sensor|\batc_/i, 'sensor', 'Smart Home']];

  function appleKind(d) { // Continuity: Typ, Laenge, Daten
    const r = []; for (let i = 0, n = d.length >> 1; i + 1 < n;) { const t = h2(d, i), l = h2(d, i + 1); r.push([t, l, d.substr((i + 2) * 2, l * 2)]); i += 2 + l; } return r;
  }
  /* Was ist das fuer ein Geraet? Ergebnis: Kategorie, Klartext, Besonderheiten */
  function classify(dev) {
    const ad = dev.ad || parseAD(''), cod = dev.cod || ad.cod || 0, name = dev.name || '', f = []; let cat = '', what = '', ven = '', beacon = null;
    const has = u => ad.u.indexOf(u) >= 0;
    for (const m of ad.mfr) {
      if (m.id === 0x4c) {
        ven = 'Apple';
        for (const [t, l, x] of appleKind(m.d)) {
          if (t === 0x12) { if (l >= 0x19) { cat = 'tracker'; what = 'Find-My-Sender'; f.push('Ist gerade nicht bei seinem Besitzer-Gerät'); } else if (!cat) { what = what || 'Apple-Gerät (Find My)'; } }
          else if (t === 0x02 && l === 0x15) { cat = 'beacon'; what = 'iBeacon'; beacon = { uuid: x.slice(0, 32).replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, '$1-$2-$3-$4-$5'), major: h2(x, 16) << 8 | h2(x, 17), minor: h2(x, 18) << 8 | h2(x, 19), at1m: s8(h2(x, 20)) }; }
          else if (t === 0x07 && !cat) { cat = 'audio'; what = 'AirPods oder Beats'; }
          else if (t === 0x09 && !cat) { cat = 'tv'; what = 'Apple TV oder AirPlay'; }
          else if ((t === 0x10 || t === 0x0c || t === 0x05 || t === 0x0f) && !cat && !what) { what = 'iPhone, iPad, Mac oder Watch'; }
        }
      } else if (m.id === 6 && m.d.slice(0, 2) === '01') { ven = 'Microsoft'; if (!cat) { cat = 'pc'; what = 'Windows-Gerät'; } }
      if (!ven) ven = company(m.id);
    }
    for (const s of ad.sd) {
      if (s.u === 0xfeaa) { const t = h2(s.d, 0); if (t === 0x40 || t === 0x41) { cat = 'tracker'; what = 'Tracker im Google-Netz'; ven = ven || 'Google'; } else if (!cat) { cat = 'beacon'; what = 'Eddystone-Funkbake'; } }
      if (s.u === 0xfcb2) { cat = 'tracker'; what = what || 'Tracker'; }
    }
    if (has(0xfd5a)) { cat = 'tracker'; what = 'Samsung SmartTag'; ven = 'Samsung'; }
    if (has(0xfeed) || has(0xfeec) || has(0xfd84)) { cat = 'tracker'; what = 'Tile'; ven = 'Tile'; }
    if (has(0xfe33)) { cat = 'tracker'; what = 'Chipolo'; ven = 'Chipolo'; }
    if (cod) { const M = cod >> 8 & 31, m = cod >> 2 & 63; if (MAJOR[M] && !cat) { cat = MAJOR[M]; if (M === 4) { what = AV[m] || 'Audio-Gerät'; if (m === 14 || m === 15 || m === 9) cat = 'tv'; } else if (M === 1) what = m === 3 ? 'Laptop' : 'Computer'; else if (M === 2) what = 'Handy'; else if (M === 5) what = (m >> 4) === 1 ? 'Tastatur' : (m >> 4) === 2 ? 'Maus' : 'Eingabegerät'; else if (M === 7) what = m === 1 ? 'Uhr' : 'Wearable'; else if (M === 9) what = 'Gesundheitsgerät'; } }
    if (!cat && ad.app) { const a = APP[ad.app >> 6]; if (a) { cat = a[0]; what = a[1]; } }
    if (!cat && name) for (const [re, c, w] of NAMES) if (re.test(name)) { cat = c; what = w; break; }
    if (!cat) { if (has(0x110b) || has(0x111e) || has(0x1108) || has(0x184e) || has(0x1844)) { cat = 'audio'; what = 'Audio-Gerät'; } else if (has(0x1812) || has(0x1124)) { cat = 'input'; what = 'Eingabegerät'; } else if (has(0x180d) || has(0x1814) || has(0x1816) || has(0x1818) || has(0x1826)) { cat = 'wear'; what = 'Fitness-Sensor'; } else if (has(0x181a) || has(0xfe95) || has(0xfd3d) || has(0xfcd2) || has(0xfff6)) { cat = 'sensor'; what = 'Smart Home'; } else if (has(0xfe2c) && !what) { cat = 'audio'; what = 'Zubehör mit Fast Pair'; } }
    if (!ven && has(0xfe95)) ven = 'Xiaomi';
    if (!ven && isPublic(dev)) ven = oui(dev.a);
    if (/^esp|esp32/i.test(name) || /espressif/i.test(ven)) f.push('ESP-Funkchip');
    return { cat: cat || 'other', what: what || CATS[cat] || '', ven, beacon, flags: f };
  }
  const isPublic = d => d.br || d.at === 0 || (d.at == null && !!oui(d.a));
  function addrKind(d) {
    if (d.br || d.at === 0) return 'Fest vergeben (Hersteller-Adresse)';
    if (d.at == null) return oui(d.a) ? 'Vermutlich fest vergeben' : 'Vermutlich zufällig';
    const t = parseInt(d.a.slice(0, 2), 16) >> 6; return t === 3 ? 'Zufällig, bleibt bis zum Neustart gleich' : t === 1 ? 'Zufällig, wechselt regelmäßig' : 'Zufällig, nicht auflösbar';
  }
  /* Entfernung aus Signalstaerke: grobe Schaetzung (Freiraum-Modell, Exponent 2,4) */
  function meters(rssi, dev) { let p = -59; if (dev && dev.info && dev.info.beacon) p = dev.info.beacon.at1m; else if (dev && dev.ad && dev.ad.tx != null && dev.ad.tx > -30 && dev.ad.tx <= 20) p = dev.ad.tx - 65; return Math.max(.2, Math.min(80, Math.pow(10, (p - rssi) / 24))); }
  const near = m => m < 1 ? 'weniger als 1 m' : m < 3 ? 'etwa 1 bis 3 m' : m < 10 ? 'etwa 3 bis 10 m' : m < 25 ? 'etwa 10 bis 25 m' : 'mehr als 25 m';

  const api = { parseAD, classify, company, service, oui, addrKind, meters, near, CATS, isPublic };
  if (typeof module !== 'undefined' && module.exports) module.exports = api; root.BT = api;
})(typeof window !== 'undefined' ? window : globalThis);
