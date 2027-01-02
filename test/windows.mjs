// Frisch installiertes FormWerk auf echtem Windows starten und benutzen
import { spawn } from 'node:child_process'; import fs from 'node:fs'; import { verbinde, bis, sleep } from './cdp.mjs';
const exe = process.argv[2], V = process.argv[3]; spawn(exe, ['--remote-debugging-port=9333', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'], { detached: true, stdio: 'ignore' }).unref(); let n = 0; const ok = (t, c) => { console.log((c ? 'OK ' : 'FEHLT ') + t); if (!c) n++; };
const bild = async (p, f) => { const r = await p.send('Page.captureScreenshot', { format: 'png' }); if (r.result?.data) fs.writeFileSync(f, Buffer.from(r.result.data, 'base64')); };
try {
  const p = await verbinde(); await bis(p, "!!(globalThis.formwerk&&formwerk.res&&formwerk.idle)"); ok('startet, Rechenkern läuft, Körper: ' + await p.ev('formwerk.res.bodies.length'), true); ok('Version ' + V, await p.ev('fwDesktop.version()') === V);
  await p.ev("document.querySelector('#bUi').click()"); await sleep(400); await p.ev("document.querySelector('.uiC[data-v=papier]').click()"); await sleep(300); await p.ev("document.querySelector('#dlg [data-close]').click()"); await sleep(600); ok('Zeichenbrett mit Anzeige', await p.ev("!document.getElementById('digi').hidden"));
  await p.ev("document.querySelector('#ribbon [data-pr]').click()"); await bis(p, "document.querySelectorAll('#ana .kv').length>8", 40); ok('Prüfen: ' + (await p.ev("document.querySelector('#ana .kv').innerText")).replace(/\s+/g, ' '), true); await bild(p, 'windows.png'); await p.ev("document.querySelector('#ana [data-x=zu]').click()");
  ok('STL: ' + await p.ev("formwerk.exportMesh(formwerk.res.bodies.map(b=>b.id)).then(l=>l.reduce((a,x)=>a+x.idx.length/3,0))") + ' Dreiecke', true); p.send('Browser.close'); await sleep(1500);
} catch (e) { ok(String(e.message || e), false); }
console.log(n ? 'ERGEBNIS Fehler ' + n : 'ERGEBNIS ALLES OK'); process.exit(n ? 1 : 0);
