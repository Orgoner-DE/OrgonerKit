// SPDX-License-Identifier: AGPL-3.0-only
// Zwei Arbeiter: einer slict (OrcaSlicers libslic3r als WebAssembly), einer beantwortet Einstellungsfragen.
import { EngineConnection, SettingsClient, workerTransport, transferablesOf } from '../../vendor/protocol/dist/index.js';
import { APP } from './core.js';

const base = new URL('engine/', location.href);
let manifest = null;
async function open(onState) {
  manifest ??= await (await fetch(new URL('manifest.json', base))).json();
  const worker = new Worker(new URL(manifest.host.file, base), { type: 'module', name: 'schichtwerk-engine' });
  const c = new EngineConnection(workerTransport(worker), { onState });
  const hello = await c.open({ name: APP.name, version: APP.version }, { minMinor: 0 });
  return { c, hello };
}
let settings = null, slicer = null;
export const engineInfo = { variant: null, hello: null };

export function settingsClient() { return (settings ??= open().then(({ c }) => new SettingsClient(c)).catch((e) => { settings = null; throw e; })); }

function slicerHost() {
  return (slicer ??= open((s) => { if (s.state === 'fatal') slicer = null; if (s.variant) engineInfo.variant = s.variant; }).then((x) => { engineInfo.hello = x.hello; return x; }).catch((e) => { slicer = null; throw e; }));
}
/** Laedt die Engine im Hintergrund vor, damit der erste Slice sofort beginnt. */
export async function warmUp() {
  const { c, hello } = await slicerHost();
  const cores = Math.max(1, Math.min(8, (navigator.hardwareConcurrency || 4) - 1));
  const variant = hello.variants.includes('mt') ? 'mt' : 'st';
  const r = await c.request('load', variant === 'mt' ? { variant, threads: cores } : { variant });
  engineInfo.variant = r.variant; return r;
}
let running = null;
export async function slice(params, onProgress, onWarning) {
  await warmUp(); const host = await slicerHost();
  let cancelled = false, rejectCancel;
  const stop = new Promise((_, rej) => { rejectCancel = rej; });
  running = () => { cancelled = true; host.c.close(); slicer = null; rejectCancel(Object.assign(new Error('Abgebrochen'), { cancelled: true })); };
  try {
    const res = await Promise.race([host.c.request('slice', params, { onProgress, onWarning, transfer: transferablesOf(params.objects) }), stop]);
    // Der Speicher einer WebAssembly-Engine waechst nur: nach grossen Platten frisch anfangen.
    if (res.heapBytes > 1.5e9) { host.c.close(); slicer = null; }
    return res;
  } catch (e) {
    if (cancelled) throw Object.assign(new Error('Abgebrochen'), { cancelled: true });
    if (e.code === 1 || e.code === 2) { try { host.c.close(); } catch { /* egal */ } slicer = null; }
    throw e;
  } finally { running = null; }
}
export const cancelSlice = () => running?.();
export const isSlicing = () => !!running;
