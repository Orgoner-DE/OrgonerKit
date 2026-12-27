// update.js braucht einen Browser: die noetigsten Teile vorgaukeln
globalThis.window ??= globalThis; globalThis.document ??= { getElementById: () => null }; globalThis.localStorage ??= { getItem: () => null, setItem() {} };
const u = await import('../../www/js/update.js'); export const { newer, pick } = u;
