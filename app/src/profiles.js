// SPDX-License-Identifier: AGPL-3.0-only
// Bambus (und Prusas) offizielle Profile aus OrcaSlicer, dazu eigene Profile und Aenderungen.
import { flattenPreset } from '../../vendor/protocol/dist/index.js';
import { store } from './core.js';

let index, bundles = {}, library, compat;
const cache = new Map();
const json = async (f) => (await fetch('profiles/' + f + '.json')).json();
export async function loadProfiles() {
  let bbl, prusa;
  [index, bbl, prusa, library, compat] = await Promise.all(['index', 'BBL', 'Prusa', 'Library', 'compat'].map(json));
  bundles = { BBL: bbl, Prusa: prusa };
}
export const orcaVersion = () => index.engine.orca.version;
export function printers() {
  const order = ['Bambu Lab A1 mini', 'Bambu Lab A1'];
  const models = [];
  for (const v of index.vendors) for (const p of v.printers) {
    let m = models.find((x) => x.model === p.model); if (!m) models.push((m = { vendor: v.id, model: p.model, printers: [] }));
    m.printers.push({ name: p.name, nozzle: p.nozzle[0], label: (/HF/.test(p.name) ? 'High-Flow ' : '') + p.nozzle[0].replace('.', ',') + ' mm' });
  }
  return models.sort((a, b) => ((order.indexOf(a.model) + 99) % 99) - ((order.indexOf(b.model) + 99) % 99));
}
/** OrcaSlicer fuehrt eigene Filament-Kennungen; Drucker und AMS kennen nur Bambus Katalognummern. */
export const bambuId = (id) => index.bambuIds[id] ?? id ?? '';
export const device = (printer) => index.devices[modelOf(printer).model_id] ?? null;
export const vendorOf = (printer) => index.vendors.find((v) => v.printers.some((p) => p.name === printer))?.id ?? 'BBL';
export const modelOf = (printer) => bundles[vendorOf(printer)].models[machineModel(printer)] ?? {};
const machineModel = (printer) => index.vendors.flatMap((v) => v.printers).find((p) => p.name === printer)?.model;

export const userPresets = { all: () => store.get('presets', []), save(list) { store.set('presets', list); } };
export function compatible(printer, type) {
  const vendor = vendorOf(printer), sys = (compat[vendor][printer]?.[type] ?? []).slice();
  if (type === 'process') sys.sort((a, b) => parseFloat(a) - parseFloat(b) || a.localeCompare(b));
  const mine = userPresets.all().filter((p) => p.type === type && sys.includes(p.base)).map((p) => p.name);
  return { mine, sys };
}
/** Profil als vollstaendige Einstellungsliste; eigene Profile = Systemprofil + Aenderungen. */
export function flat(type, name, vendor) {
  const key = type + '\0' + vendor + '\0' + name;
  if (cache.has(key)) return cache.get(key);
  const mine = userPresets.all().find((p) => p.type === type && p.name === name);
  if (mine) return flat(type, mine.base, vendor);
  const cfg = Object.freeze(flattenPreset(type, name, { vendor: bundles[vendor], library, defaults: index.defaults }));
  cache.set(key, cfg); return cfg;
}
export const presetOverrides = (type, name) => userPresets.all().find((p) => p.type === type && p.name === name)?.overrides ?? {};
export const shortName = (n) => n.replace(/ @.*$/, '');
export const first = (v) => (Array.isArray(v) ? v[0] : v);
export const joined = (v) => (Array.isArray(v) ? v.join(',') : v);
