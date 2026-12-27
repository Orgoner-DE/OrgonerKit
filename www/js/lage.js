// Aus den Messwerten einen Satz machen: Ist alles in Ordnung, und wenn nicht, was hakt? Reine Rechnung, ohne Oberflaeche.
const de = (v, d = 0) => v.toLocaleString('de-DE', { minimumFractionDigits: d, maximumFractionDigits: d });
const avg = (l) => { const v = l.filter((x) => x != null); return v.length ? v.reduce((a, b) => a + b, 0) / v.length : null; };
const GB = 1073741824;
/** s = Messwerte, hist = [Zeit, Prozessor, Speicher %, Temperatur, runter, rauf, Festplatte %] im Sekundentakt */
export function lage(s, hist = [], now = s.at || 0) {
  const out = [], last = hist.filter((x) => now - x[0] <= 30000), long = last.length >= 5, cpu = long ? avg(last.map((x) => x[1])) : null, memP = s.mem ? s.mem.used / s.mem.total * 100 : null, disk = long ? avg(last.map((x) => x[6])) : null;
  const first = [...(s.top ?? [])].sort((a, b) => b.cpu - a.cpu)[0], fat = [...(s.top ?? [])].sort((a, b) => b.mem - a.mem)[0], add = (level, title, detail) => out.push({ level, title, detail });
  if (s.temp >= 95) add('crit', 'Der HP ist zu heiß.', de(s.temp) + ' °C. Lüftungsschlitze frei machen und prüfen, ob der Lüfter läuft.');
  else if (s.temp >= 85) add('warn', 'Der HP wird warm.', de(s.temp) + ' °C. Das hält er aus, aber Luft von allen Seiten hilft.');
  for (const d of s.drives ?? []) if (!d.stick) { const p = d.free / d.total * 100, name = 'Laufwerk ' + d.id.replace(':', ''); if (d.free < 2 * GB || p < 2) add('crit', name + ' ist voll.', 'Nur noch ' + de(d.free / GB, 1) + ' GB frei. Windows braucht Platz zum Arbeiten.'); else if (p < 8 && d.free < 40 * GB) add('warn', name + ' wird voll.', 'Noch ' + de(d.free / GB, 0) + ' von ' + de(d.total / GB, 0) + ' GB frei.'); }
  if (memP >= 95) add('crit', 'Der Arbeitsspeicher ist voll.', fat ? 'Am meisten braucht ' + fat.name + ' mit ' + de(fat.mem / GB, 1) + ' GB.' : 'Programme schließen, die du nicht brauchst.');
  else if (memP >= 88) add('warn', 'Der Arbeitsspeicher wird knapp.', fat ? 'Am meisten braucht ' + fat.name + ' mit ' + de(fat.mem / GB, 1) + ' GB.' : null);
  if (cpu >= 90) add('warn', 'Der HP läuft auf Anschlag.', first ? 'Am meisten rechnet gerade ' + first.name + ' (' + de(first.cpu) + ' %).' : null);
  if (disk >= 95) add('warn', 'Die Festplatte ist voll beschäftigt.', 'Alles, was gerade startet, dauert dadurch länger.');
  if (s.internet === false) add('warn', 'Kein Internet.', s.router != null ? 'Der Router antwortet, aber dahinter geht es nicht weiter.' : s.adapters?.length ? 'Der HP ist verbunden, der Router antwortet aber nicht.' : 'Weder WLAN noch Netzwerkkabel ist verbunden.');
  const bad = meldungen(s.log, now).filter((m) => m.wichtig && now - m.at < 15 * 60000)[0]; if (bad) add('warn', bad.titel, 'Um ' + new Date(bad.at).toLocaleTimeString('de-DE', { hour: '2-digit', minute: '2-digit' }) + ' Uhr. ' + (bad.text ?? ''));
  out.sort((a, b) => (b.level === 'crit') - (a.level === 'crit')); if (out.length) return { level: out[0].level, title: out[0].title, detail: out[0].detail, more: out.slice(1) };
  if (s.cpu == null) return { level: 'wait', title: 'Der HP wird gerade abgefragt.', detail: 'Die ersten Werte kommen gleich.', more: [] };
  const c = cpu ?? s.cpu, busy = first && first.cpu >= 3 ? first.name + ' braucht gerade am meisten: ' + de(first.cpu) + ' % vom Prozessor.' : 'Kein Programm braucht gerade nennenswert Leistung.';
  return { level: 'ok', title: c >= 55 ? 'Der HP hat gut zu tun.' : c >= 18 ? 'Der HP arbeitet.' : 'Alles ruhig.', detail: busy, more: [] };
}
/** Windows-Fehlermeldungen: gleiche zusammenfassen und die haeufigsten in Alltagssprache uebersetzen. */
export function meldungen(log, now = Date.now()) {
  const m = new Map(); for (const e of log ?? []) { if (now - e.at > 86400000) continue; const t = sag(e); if (!t) continue; const k = t.titel, o = m.get(k); if (o) { o.n++; if (e.at > o.at) { o.at = e.at; o.text = t.text; } } else m.set(k, { ...t, at: e.at, n: 1 }); }
  return [...m.values()].sort((a, b) => b.at - a.at);
}
function sag(e) {
  const s = e.src ?? '', id = e.id;
  if (/Kernel-Power/i.test(s) && id === 41) return { titel: 'Der HP ist ohne Herunterfahren ausgegangen.', text: 'Strom weg, Absturz oder lange auf den Knopf gedrückt.', wichtig: true };
  if (s === 'EventLog' && id === 6008) return null; // sagt dasselbe wie Kernel-Power 41
  if (/BugCheck|WER-SystemErrorReporting/i.test(s) && id === 1001) return { titel: 'Windows ist abgestürzt (Bluescreen).', text: 'Kommt das öfter, liegt es meist an einem Treiber oder am Speicher.', wichtig: true };
  if (s === 'Application Error' && id === 1000) return { titel: (e.p0 || 'Ein Programm') + ' ist abgestürzt.', text: null, wichtig: true };
  if (s === 'Application Hang') return { titel: (e.p0 || 'Ein Programm') + ' hat nicht mehr reagiert.', text: null, wichtig: true };
  if (/^disk$/i.test(s) && (id === 7 || id === 51 || id === 153)) return { titel: 'Eine Festplatte meldet Lesefehler.', text: 'Wichtige Daten jetzt sichern.', wichtig: true };
  if (/^ntfs/i.test(s) && id === 55) return { titel: 'Ein Laufwerk hat Fehler im Dateisystem.', text: 'Im Explorer: Rechtsklick aufs Laufwerk, Eigenschaften, Tools, Prüfen.', wichtig: true };
  if (/WindowsUpdateClient/i.test(s) && id === 20) return { titel: 'Ein Windows-Update hat nicht geklappt.', text: 'Windows versucht es später noch mal.', wichtig: false };
  if (/Service Control Manager/i.test(s) && (id === 7031 || id === 7034)) return { titel: 'Der Dienst „' + (e.p0 || 'unbekannt') + '“ wurde unerwartet beendet.', text: null, wichtig: false };
  if (/Service Control Manager/i.test(s) && (id === 7000 || id === 7001 || id === 7009 || id === 7023 || id === 7011)) return { titel: 'Ein Dienst ist nicht gestartet' + (e.p0 && !/^\d+$/.test(e.p0) ? ': ' + e.p0 : '') + '.', text: null, wichtig: false };
  if (/WHEA-Logger/i.test(s)) return { titel: 'Windows meldet einen Hardware-Fehler.', text: 'Einzelne Meldungen sind meist harmlos, viele nicht.', wichtig: true };
  const t = (e.text ?? '').split(/(?<=[.!?])\s/)[0]; return { titel: t && t.length > 8 ? (t.length > 130 ? t.slice(0, 127) + '…' : t) : s + ' (Nr. ' + id + ')', text: s + ', Nr. ' + id, wichtig: false };
}
const KEIN_BILD = ['Prüfe, ob der Bildschirm an ist und der richtige HDMI-Eingang gewählt ist.', 'Steck den Verteiler an einen USB-C-Anschluss auf der Rückseite, falls dein HP dort einen hat. Der vordere gibt bei den HP-Minis normalerweise kein Bild aus, nur Daten und Strom.', 'Hat dein HP hinten kein USB-C: Schließ den Bildschirm direkt am HDMI- oder DisplayPort-Anschluss des HP an. Der Verteiler bleibt für USB.'];
/** Urteil ueber den Anschluss: kommt ein Bild am HDMI-Bildschirm an, und woran liegt es sonst? */
export function anschluss(displays = [], usb = []) {
  const ext = displays.filter((d) => d.tech !== 'intern' && d.tech !== 'virtuell' && d.tech !== 'Miracast'), on = ext.filter((d) => d.active), off = ext.filter((d) => !d.active), hub = usb.some((u) => u.kind === 'hub'), bb = usb.some((u) => u.kind === 'billboard'), broken = usb.filter((u) => u.err && u.err !== 22 && u.err !== 45);
  const name = (d) => (d.name ? '„' + d.name + '“' : 'Der Bildschirm'), notes = []; if (broken.length) notes.push('Mit einem USB-Gerät stimmt etwas nicht: ' + broken.map((u) => u.name || 'unbekanntes Gerät').join(', ') + '. Einmal ab- und wieder anstecken.');
  if (off.length) return { level: 'warn', title: name(off[0]) + ' ist angeschlossen, aber abgeschaltet.', detail: 'Windows sieht den Bildschirm, schickt ihm aber kein Bild.', steps: [], notes, fix: 'extend' };
  if (on.length) { if (bb) notes.push('Der Verteiler meldet, dass über seinen USB-C-Anschluss kein Bild möglich ist. Bleibt sein HDMI dunkel, liegt es daran.'); return { level: 'ok', title: on.length === 1 ? name(on[0]) + ' bekommt ein Bild.' : on.length + ' Bildschirme bekommen ein Bild.', detail: on.length === 1 && on[0].w ? on[0].w + ' × ' + on[0].h + (on[0].hz ? ' bei ' + de(on[0].hz) + ' Hz' : '') + ', angeschlossen als ' + on[0].tech + '.' : null, steps: [], notes, fix: null }; }
  if (bb) return { level: 'crit', title: 'Über diesen USB-C-Anschluss kommt kein Bild.', detail: 'Das meldet der Verteiler selbst. USB funktioniert dort, HDMI nicht.', steps: KEIN_BILD.slice(1), notes, fix: null };
  return { level: 'crit', title: 'Windows erkennt keinen Bildschirm.', detail: hub ? 'Der USB-Verteiler ist da, über seinen HDMI-Anschluss kommt aber kein Bild.' : 'Auch ein USB-Verteiler ist nicht zu sehen.', steps: KEIN_BILD, notes, fix: null };
}
