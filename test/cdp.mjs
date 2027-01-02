// Kleiner Draht zum laufenden Programm über die Fernsteuerung von Chromium
export const sleep = t => new Promise(r => setTimeout(r, t));
export async function verbinde(port = 9333, sek = 90) {
  for (let i = 0; i < sek; i++) { try { const l = await (await fetch(`http://127.0.0.1:${port}/json`)).json(), p = l.find(x => x.type === 'page' && /^app:/.test(x.url)); if (p) { const w = new WebSocket(p.webSocketDebuggerUrl); await new Promise((a, b) => { w.onopen = a; w.onerror = b; }); let n = 0; const m = new Map(); w.onmessage = e => { const d = JSON.parse(e.data); m.get(d.id)?.(d); m.delete(d.id); }; const send = (method, params = {}) => new Promise(r => { m.set(++n, r); w.send(JSON.stringify({ id: n, method, params })); });
    return { send, ev: async x => { const r = await send('Runtime.evaluate', { expression: x, awaitPromise: true, returnByValue: true }); if (r.result?.exceptionDetails) throw new Error(r.result.exceptionDetails.exception?.description || 'Fehler'); return r.result?.result?.value; } }; } } catch { } await sleep(1000); }
  throw new Error('Programm antwortet nicht');
}
export const bis = async (p, x, sek = 120) => { for (let i = 0; i < sek * 2; i++) { try { if (await p.ev(x)) return true; } catch { } await sleep(500); } throw new Error('Wartezeit abgelaufen: ' + x.slice(0, 80)); };
