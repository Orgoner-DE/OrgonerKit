// SPDX-License-Identifier: AGPL-3.0-only
// Verbindung zum Bambu-Drucker im eigenen WLAN: suchen (UDP 2021), Datei uebertragen (FTPS 990), Druck starten (MQTT 8883).
// Das Zertifikat des Druckers wird beim ersten Kontakt gemerkt; aendert es sich spaeter, wird abgebrochen.
'use strict';
const tls = require('node:tls'), net = require('node:net'), dgram = require('node:dgram');

function discover(ms = 6000, port = 2021) {
  return new Promise((resolve, reject) => {
    const found = new Map(), s = dgram.createSocket({ type: 'udp4', reuseAddr: true });
    s.on('message', (m, from) => {
      const h = {}; for (const l of m.toString('utf8').split(/\r?\n/)) { const i = l.indexOf(':'); if (i > 0) h[l.slice(0, i).trim().toLowerCase()] = l.slice(i + 1).trim(); }
      if (!/bambulab/i.test(h.nt ?? h.st ?? '') || !h.usn) return; found.set(h.usn, { serial: h.usn, ip: net.isIPv4(h.location) ? h.location : from.address, name: h['devname.bambu.com'] ?? '', model: h['devmodel.bambu.com'] ?? '' });
    });
    s.on('error', (e) => { s.close(); reject(new Error(e.code === 'EADDRINUSE' ? 'Die Suche geht nicht, solange Bambu Studio oder OrcaSlicer offen ist.' : 'Suche im WLAN fehlgeschlagen: ' + e.message)); });
    s.bind(port, () => { try { s.addMembership('239.255.255.250'); } catch { /* Rundruf reicht */ } setTimeout(() => { s.close(); resolve([...found.values()]); }, ms); });
  });
}
const friendly = (e, ip) => new Error({ ECONNREFUSED: 'Der Drucker unter ' + ip + ' nimmt keine Verbindung an. Stimmt die IP-Adresse?', ETIMEDOUT: 'Keine Antwort von ' + ip + '. Sind Gerät und Drucker im selben WLAN?', EHOSTUNREACH: ip + ' ist nicht erreichbar. Sind Gerät und Drucker im selben WLAN?', ENETUNREACH: 'Keine Netzwerkverbindung.' }[e.code] ?? e.message);
function connect(o, port, pins) {
  return new Promise((resolve, reject) => {
    const s = tls.connect({ host: o.ip, port, rejectUnauthorized: false, minVersion: 'TLSv1.2', maxVersion: 'TLSv1.2' }); s.setTimeout(12000, () => s.destroy(Object.assign(new Error('Zeit abgelaufen'), { code: 'ETIMEDOUT' })));
    s.once('error', (e) => reject(friendly(e, o.ip))); s.once('secureConnect', () => { const fp = s.getPeerCertificate().fingerprint256, key = o.serial || o.ip; if (!fp) { s.destroy(); return reject(new Error('Der Drucker weist sich nicht aus.')); } if (pins.get(key) && pins.get(key) !== fp) { s.destroy(); return reject(new Error('Unter dieser Adresse meldet sich ein anderes Gerät als beim letzten Mal. Zur Sicherheit wurde nichts gesendet.')); } s.fp = fp; s.pin = () => pins.set(key, fp); s.setTimeout(30000); resolve(s); });
  });
}
async function upload(o, bytes, pins, step) {
  const c = await connect(o, o.ftpPort ?? 990, pins); let buf = '', waiters = [], lines = [], dead = null; c.setEncoding('utf8');
  c.on('data', (d) => { buf += d; let i; while ((i = buf.indexOf('\n')) >= 0) { const l = buf.slice(0, i).replace(/\r$/, ''); buf = buf.slice(i + 1); if (/^\d{3} /.test(l)) (waiters.shift() ?? ((x) => lines.push(x)))(l); } });
  const end = (e) => { dead = e ?? new Error('Der Drucker hat die Verbindung beendet.'); for (const w of waiters.splice(0)) w(null); }; c.on('error', end); c.on('close', () => end());
  const read = () => new Promise((res, rej) => { const got = (l) => (l ? res(l) : rej(friendly(dead, o.ip))); if (lines.length) return got(lines.shift()); if (dead) return got(null); waiters.push(got); });
  const cmd = async (s, okc, msg) => { c.write(s + '\r\n'); const r = await read(); if (!okc.some((k) => r.startsWith(k))) throw new Error(msg ?? 'Der Drucker lehnt ab: ' + r); return r; };
  try {
    await read(); await cmd('USER bblp', ['331', '230']); await cmd('PASS ' + o.code, ['230'], 'Der Zugangscode stimmt nicht.'); c.pin(); await cmd('TYPE I', ['200']); await cmd('PBSZ 0', ['200']); await cmd('PROT P', ['200']);
    const p = /\((\d+),(\d+),(\d+),(\d+),(\d+),(\d+)\)/.exec(await cmd('PASV', ['227'])); if (!p) throw new Error('Der Drucker öffnet keinen Datenkanal.'); const port = +p[5] * 256 + +p[6];
    c.write('STOR ' + o.file + '\r\n'); // Direkt verbinden: nur so uebernimmt Node die TLS-Sitzung, die der Drucker verlangt.
    const d = tls.connect({ host: o.ip, port, session: c.getSession(), rejectUnauthorized: false, minVersion: 'TLSv1.2', maxVersion: 'TLSv1.2' }); let broken = null, wake = () => {}; const lost = (e) => { broken ??= e ?? new Error('Die Übertragung wurde unterbrochen.'); wake(); }; d.on('error', (e) => lost(friendly(e, o.ip))); d.on('close', () => lost()); d.on('drain', () => wake());
    const open = new Promise((res) => { d.once('secureConnect', res); }), wait = () => new Promise((res) => { wake = res; });
    const first = await read(); if (!/^1(25|50)/.test(first)) { d.destroy(); throw new Error(/^55[023]/.test(first) ? 'Der Drucker kann nicht speichern. Steckt eine Speicherkarte mit freiem Platz drin?' : 'Der Drucker lehnt die Datei ab: ' + first); }
    await Promise.race([open, wait()]); if (broken) throw broken; const dfp = d.getPeerCertificate().fingerprint256; if (dfp && dfp !== c.fp) { d.destroy(); throw new Error('Der Datenkanal gehört zu einem anderen Gerät.'); }
    c.setTimeout(0); for (let i = 0; i < bytes.length; i += 65536) { if (!d.write(bytes.subarray(i, i + 65536)) && !broken) await wait(); if (broken) throw broken; step({ text: 'Datei wird übertragen …', pct: Math.round((Math.min(bytes.length, i + 65536) / bytes.length) * 95) }); }
    await new Promise((res) => { d.end(res); }); setTimeout(() => d.destroy(), 1500).unref(); const fin = await Promise.race([read(), new Promise((r) => setTimeout(() => r('226 ?'), 20000))]); if (!fin.startsWith('226') && !fin.startsWith('250')) throw new Error('Die Übertragung wurde nicht bestätigt: ' + fin);
    if (fin === '226 ?') { const z = await cmd('SIZE ' + o.file, ['213'], 'Die Übertragung wurde nicht bestätigt.'); if (+z.slice(4) !== bytes.length) throw new Error('Die Datei ist unvollständig angekommen.'); } c.write('QUIT\r\n');
  } finally { c.destroy(); }
}
// ---- MQTT 3.1.1, nur was gebraucht wird
const str = (s) => { const b = Buffer.from(s), l = Buffer.alloc(2); l.writeUInt16BE(b.length); return Buffer.concat([l, b]); };
const packet = (type, body) => { const l = []; let n = body.length; do { let b = n % 128; n = Math.floor(n / 128); if (n) b |= 128; l.push(b); } while (n); return Buffer.concat([Buffer.from([type, ...l]), body]); };
function command(o) { return { print: { sequence_id: '1', command: 'project_file', param: 'Metadata/plate_1.gcode', project_id: '0', profile_id: '0', task_id: '0', subtask_id: '0', subtask_name: o.title, file: '', url: 'ftp:///' + o.file, md5: '', timelapse: !!o.timelapse, bed_type: 'auto', bed_levelling: !!o.bedLevel, flow_cali: !!o.flowCali, vibration_cali: true, layer_inspect: false, use_ams: !!o.useAms, ams_mapping: o.useAms ? o.amsMapping : [] } }; }
async function startPrint(o, pins) {
  const c = await connect(o, o.mqttPort ?? 8883, pins);
  return new Promise((resolve, reject) => {
    let buf = Buffer.alloc(0), tm; const done = (f, v) => { clearTimeout(tm); c.destroy(); f(v); }, topic = 'device/' + o.serial + '/'; tm = setTimeout(() => done(resolve, { warn: true, message: 'Die Datei ist auf dem Drucker, er hat den Start aber nicht bestätigt. Prüfe am Drucker, ob „Nur LAN“ und der Entwicklermodus an sind, oder starte die Datei dort von Hand.' }), o.wait ?? 14000);
    c.on('error', (e) => done(reject, friendly(e, o.ip))); c.on('close', () => done(reject, new Error('Der Drucker hat die Verbindung beendet.')));
    c.on('data', (d) => {
      buf = Buffer.concat([buf, d]);
      for (;;) {
        if (buf.length < 2) return; let n = 0, k = 1, m = 1, b; do { if (k >= buf.length) return; b = buf[k++]; n += (b & 127) * m; m *= 128; } while (b & 128 && k < 6); if (buf.length < k + n) return; const type = buf[0] >> 4, qos = (buf[0] >> 1) & 3, body = buf.subarray(k, k + n); buf = buf.subarray(k + n);
        if (type === 2) { if (body[1]) return done(reject, new Error(body[1] === 4 || body[1] === 5 ? 'Der Zugangscode stimmt nicht.' : 'Der Drucker lehnt die Anmeldung ab (Code ' + body[1] + ').')); c.write(packet(0x82, Buffer.concat([Buffer.from([0, 1]), str(topic + 'report'), Buffer.from([0])]))); }
        else if (type === 9) { if (body[2] === 0x80) return done(reject, new Error('Die Seriennummer stimmt nicht.')); c.write(packet(0x30, Buffer.concat([str(topic + 'request'), Buffer.from(JSON.stringify(command(o)))]))); }
        else if (type === 3) { const tl = body.readUInt16BE(0); let j; try { j = JSON.parse(body.subarray(2 + tl + (qos ? 2 : 0)).toString('utf8')); } catch { continue; } const p = j.print; if (p?.command === 'project_file' && p.result) { if (/^success$/i.test(p.result)) return done(resolve, { message: 'Der Drucker hat den Auftrag angenommen und startet.' }); return done(reject, new Error('Der Drucker startet nicht: ' + (p.reason || p.result))); } }
      }
    });
    c.write(packet(0x10, Buffer.concat([str('MQTT'), Buffer.from([4, 0xc2, 0, 60]), str('schichtwerk-' + Math.random().toString(36).slice(2, 10)), str('bblp'), str(o.code)])));
  });
}
async function send(o, bytes, pins, step) {
  if (!net.isIPv4(o.ip)) throw new Error('Die IP-Adresse stimmt nicht.'); if (/[\r\n]/.test(o.code + o.file + o.serial)) throw new Error('Unerlaubte Zeichen in den Zugangsdaten.'); if (o.serial && !/^[A-Za-z0-9]{6,32}$/.test(o.serial)) throw new Error('Die Seriennummer stimmt nicht.');
  await upload(o, bytes, pins, step); if (!o.print) return { message: 'Übertragen. Du findest „' + o.file + '“ am Drucker unter den gespeicherten Dateien.' }; step({ text: 'Druck wird gestartet …', pct: 97 }); return startPrint(o, pins);
}
module.exports = { discover, send, command };
