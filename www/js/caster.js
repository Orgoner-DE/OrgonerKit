// Laeuft unsichtbar auf dem HP, nur solange jemand zuschaut: nimmt den Bildschirm auf und schickt ihn verschluesselt (WebRTC) ans zuschauende Geraet.
const streams = new Map(), peers = new Map(); // Bildschirm -> {stream, users}, Sitzung -> {pc, screen}
async function grab(q) {
  let s = streams.get(q.screen); if (s && s.stream.getVideoTracks()[0]?.readyState === 'live') return s;
  const video = { frameRate: { ideal: q.fps, max: q.fps } }; let stream;
  try { stream = await navigator.mediaDevices.getDisplayMedia({ video, audio: q.sound ? { echoCancellation: false, noiseSuppression: false, autoGainControl: false } : false }); } catch (e) { if (!q.sound) throw e; stream = await navigator.mediaDevices.getDisplayMedia({ video, audio: false }); }
  stream.getVideoTracks()[0].contentHint = q.fps >= 60 ? 'motion' : 'detail'; s = { stream }; streams.set(q.screen, s); return s;
}
function drop(id) { const p = peers.get(id); if (!p) return; peers.delete(id); p.pc.close(); if (![...peers.values()].some((x) => x.screen === p.screen)) { streams.get(p.screen)?.stream.getTracks().forEach((t) => t.stop()); streams.delete(p.screen); } dbCast.closed(id); }
const gathered = (pc, ms) => new Promise((r) => { if (pc.iceGatheringState === 'complete') return r(); const t = setTimeout(r, ms); pc.addEventListener('icegatheringstatechange', () => { if (pc.iceGatheringState === 'complete') { clearTimeout(t); r(); } }); });
window.cast = async (q) => {
  try {
    const { stream } = await grab(q), pc = new RTCPeerConnection(); peers.set(q.id, { pc, screen: q.screen }); let lost;
    pc.onconnectionstatechange = () => { clearTimeout(lost); const s = pc.connectionState; if (s === 'failed' || s === 'closed') drop(q.id); else if (s === 'disconnected') lost = setTimeout(() => drop(q.id), 8000); }; setTimeout(() => { if (pc.connectionState === 'new' || pc.connectionState === 'connecting') drop(q.id); }, 25000);
    await pc.setRemoteDescription({ type: 'offer', sdp: q.sdp }); for (const t of stream.getTracks()) pc.addTrack(t, stream);
    // H.264 zuerst: das rechnet die Grafikeinheit des HP nebenbei
    const caps = RTCRtpSender.getCapabilities('video')?.codecs ?? [], vt = pc.getTransceivers().find((t) => t.sender.track?.kind === 'video'); try { vt.setCodecPreferences([...caps.filter((c) => /h264/i.test(c.mimeType)), ...caps.filter((c) => !/h264/i.test(c.mimeType))]); } catch { /* dann die Standardreihenfolge */ }
    await pc.setLocalDescription(await pc.createAnswer()); await gathered(pc, 1500);
    try { const p = vt.sender.getParameters(); p.degradationPreference = q.fps >= 60 ? 'maintain-framerate' : 'maintain-resolution'; for (const e of p.encodings) { e.maxBitrate = q.fps >= 60 ? 18e6 : 12e6; e.maxFramerate = q.fps; e.scaleResolutionDownBy = q.height > 1200 ? q.height / 1080 : 1; } await vt.sender.setParameters(p); } catch { /* Standardwerte reichen */ }
    dbCast.answer(q.id, pc.localDescription.sdp);
  } catch (e) { drop(q.id); dbCast.error(q.id, e?.name === 'NotAllowedError' ? 'Windows gibt den Bildschirm gerade nicht frei.' : 'Der Bildschirm lässt sich gerade nicht aufnehmen.'); }
};
window.uncast = drop;
