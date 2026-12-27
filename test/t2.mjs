import { app } from './lib.mjs'; import fs from 'node:fs';
// Handy-Ansicht, ein Kern (wie im Android-WebView ohne Threads)
const a = await app({ width: 412, height: 892, mobile: true, iso: false, port: 8102 }); const { pg } = a;
const step = async (n, f) => { try { await f(); console.log('ok', n); } catch (e) { console.log('FEHLER', n, e.message.slice(0, 400)); await a.shot('fehler_' + n.replace(/\W/g, '')); } };
await step('leer', async () => { await pg.waitForTimeout(600); await a.shot('m1_leer'); });
await step('modell', async () => { await a.load('felge.stl'); await a.shot('m2_modell'); });
await step('druck', async () => { await pg.click('#dock .t:nth-child(2)'); await pg.waitForTimeout(400); await a.shot('m3_druck'); });
await step('einstellungen', async () => { await pg.click('#dock .t:nth-child(4)'); await pg.waitForSelector('.f .in'); await pg.waitForTimeout(400); await a.shot('m4_einst'); });
await step('modelle', async () => { await pg.click('#dock .t:nth-child(3)'); await pg.waitForTimeout(400); await a.shot('m5_modelle'); });
await step('filamentwahl', async () => { await pg.evaluate(() => { __sw.show2('setup'); }); await pg.click('.pick.grow'); await pg.waitForSelector('.dlg .lst button'); await pg.fill('.dlg input', 'generic petg'); await pg.waitForTimeout(300); await a.shot('m6_filament'); await pg.click('.dlg .lst button'); await pg.waitForTimeout(400); console.log(await pg.evaluate(() => __sw.S.slots[0].base)); });
await step('slicen', async () => { const r = await a.slice(); console.log(JSON.stringify({ e: r.engine, t: r.stats?.printTimeText, g: r.stats?.filamentG, ms: r.ms, w: r.warn, f: r.fehler })); await pg.waitForTimeout(700); await a.shot('m7_ergebnis'); await pg.evaluate(() => { __swBack(); }); await pg.waitForTimeout(400); await a.shot('m8_vorschau'); });
await step('gcode', async () => { await pg.click('#dock .t:nth-child(2)'); await pg.waitForTimeout(600); await a.shot('m9_gcode'); });
await step('export', async () => { await pg.click('#dock .btn.main'); await pg.waitForSelector('.dlg .lst'); await a.shot('m10_export'); const d = pg.waitForEvent('download', { timeout: 20000 }); await pg.click('.dlg .lst button'); const f = await d; console.log('Datei', f.suggestedFilename()); await f.saveAs('test/out/handy.gcode.3mf'); });
await a.end();
