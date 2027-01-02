// Spielt einen ESP32 im WLAN nach: gleiche Adressen und Antworten wie esp/main/main.c, liefert auch die gepackte Oberflaeche
import http from 'node:http'; import fs from 'node:fs'; import { pathToFileURL } from 'node:url';
export function start(port = 0, fw = '1.0.0') {
  const cmds = []; let seq = 0; const hi = () => ({ t: 'hi', fw, chip: 'esp32', br: 1, wifi: 1, ssid: 'BLAUZAHN-7F21', scan: 1, n: 3, heap: 50000, min: 42000 });
  const s = http.createServer((q, r) => { const u = new URL(q.url, 'http://x'); r.setHeader('connection', 'close');
    if (u.pathname === '/') { r.setHeader('content-type', 'text/html; charset=utf-8'); r.setHeader('content-encoding', 'gzip'); return r.end(fs.readFileSync('esp/main/ui.html.gz')); }
    if (u.pathname === '/api/cmd') { let b = ''; q.on('data', d => b += d); return q.on('end', () => { cmds.push(JSON.parse(b)); r.end(JSON.stringify(hi())); }); }
    if (u.pathname !== '/api/poll') { r.statusCode = 404; return r.end(); }
    const since = +u.searchParams.get('s'), l = since ? [] : [hi()]; seq++; l.push({ t: 'd', k: 'br', a: '240ac41b7701', r: -50 - seq % 5, c: 0x240414, nx: Buffer.from('BT SPEAKER').toString('hex') }, { t: 'd', k: 'br', a: '41429e000001', r: 127, c: 0x240418, nx: Buffer.from('OHNE PEGEL').toString('hex') }, { t: 'd', k: 'le', a: 'c01122334455', at: 1, cn: 1, r: -70, p: '1eff4c00121910' + 'a7'.repeat(24) }, { t: 'r', k: 'le', a: '010203040506', r: -60 }); r.setHeader('content-type', 'application/json'); r.end(JSON.stringify({ boot: 7, seq, l })); });
  return new Promise(ok => s.listen(port, '127.0.0.1', () => ok({ url: 'http://127.0.0.1:' + s.address().port, cmds, close: () => s.close() })));
}
if (import.meta.url === pathToFileURL(process.argv[1] || '').href) start(+process.argv[2] || 8192).then(x => console.log(x.url));
