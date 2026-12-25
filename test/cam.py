"""Kleine RTSP-Testkamera: spielt t.h264 (1080p, High, 4 Referenzbilder) in Echtzeit als Endlosschleife ab.
python cam.py [port] [ip] [optionen]   path=/main (alles andere: auflegen)  chan=4 (eigene Kanaele)  audiokill (kein Bild, wenn Ton angefordert)
talk=datei.raw (ONVIF-Rueckkanal: speichert empfangenes A-law)  login (Basic admin:geheim)"""
import socket, struct, sys, threading, time, os, re
data = open(next((a[5:] for a in sys.argv if a.startswith('file=')), os.path.join(os.path.dirname(os.path.abspath(__file__)), 't.h264')), 'rb').read()
nals = [n.rstrip(b'\0') for n in re.split(b'\0\0\1', data) if n.strip(b'\0')]
frames, cur = [], []
for n in nals:
    t = n[0] & 31
    if t == 6: continue
    cur.append(n)
    if t in (1, 5): frames.append(cur); cur = []
SDP = 'v=0\r\no=- 0 0 IN IP4 0.0.0.0\r\ns=t\r\nt=0 0\r\na=control:*\r\nm=video 0 RTP/AVP 96\r\na=rtpmap:96 H264/90000\r\na=fmtp:96 packetization-mode=1\r\na=control:track1\r\n'
import base64
O = dict(a.split('=', 1) if '=' in a else (a, '1') for a in sys.argv[3:]); CH = int(O.get('chan', 0))
AUD = 'm=audio 0 RTP/AVP 8\r\na=control:track2\r\n'; BACK = 'm=audio 0 RTP/AVP 0 8\r\na=rtpmap:0 PCMU/8000\r\na=rtpmap:8 PCMA/8000\r\na=control:back\r\na=sendonly\r\n'
def play(c, go):
    seq = 0; i = 0; t0 = time.perf_counter()
    try:
        while go[0]:
            f = frames[i % len(frames)]; ts = (i * 3600) & 0xFFFFFFFF
            for k, n in enumerate(f):
                last = k == len(f) - 1
                parts = [n] if len(n) < 1400 else [bytes([n[0] & 0xE0 | 28, (0x80 if o == 1 else 0) | (0x40 if o + 1398 >= len(n) else 0) | n[0] & 31]) + n[o:o + 1398] for o in range(1, len(n), 1398)]
                for j, p in enumerate(parts):
                    r = struct.pack('>BBHII', 0x80, 96 | (0x80 if last and j == len(parts) - 1 else 0), seq, ts, 7) + p; seq = (seq + 1) & 0xFFFF; c.sendall(bytes([36, CH]) + struct.pack('>H', len(r)) + r)
            i += 1; time.sleep(max(0, t0 + i / 25 - time.perf_counter()))
    except OSError: pass
def client(c):
    go = [True]; f = c.makefile('rb'); tracks = set(); out = None
    try:
        while True:
            x = f.read(1)
            if not x: break
            if x == b'$':
                h = f.read(3); d = f.read(h[1] << 8 | h[2])
                if out and h[0] == 6: out.write(struct.pack('>dBHI', time.time(), d[1], *struct.unpack('>HI', d[2:8])) + struct.pack('>H', len(d) - 12) + d[12:]); out.flush()
                continue
            q = x.decode()
            while not q.endswith('\r\n\r\n'): q += f.readline().decode()
            m, u = q.split()[:2]; cs = re.search(r'CSeq: (\d+)', q)[1]; h = b = ''; code = '200 OK'; back = 'backchannel' in q; path = '/' + u.split('/', 3)[3] if u.count('/') > 2 else '/'
            if 'login' in O and m != 'OPTIONS' and 'Basic ' + base64.b64encode(b'admin:geheim').decode() not in q: c.sendall(('RTSP/1.0 401 Unauthorized\r\nCSeq: %s\r\nWWW-Authenticate: Basic realm="cam"\r\n\r\n' % cs).encode()); continue
            if m == 'DESCRIBE' and 'path' in O and path != O['path']: break  # billige Kamera: legt einfach auf
            if m == 'OPTIONS': h = 'Public: OPTIONS, DESCRIBE, SETUP, PLAY, TEARDOWN\r\n'
            if m == 'GET_PARAMETER': break
            if m == 'DESCRIBE':
                if back and 'talk' not in O: code = '551 Option not supported'
                else: b = SDP + AUD + (BACK if back else ''); h = 'Content-Type: application/sdp\r\nContent-Length: %d\r\n' % len(b)
            if m == 'SETUP': t = u.rsplit('/', 1)[1]; tracks.add(t); n = {'track1': 0, 'track2': 2, 'back': 6}[t] + (CH if t != 'back' else 0); h = 'Transport: RTP/AVP/TCP;unicast;interleaved=%d-%d\r\n' % (n, n + 1)
            c.sendall(('RTSP/1.0 %s\r\nCSeq: %s\r\nSession: 1;timeout=10\r\n%s\r\n%s' % (code, cs, h, b)).encode())
            if m == 'PLAY':
                if 'back' in tracks: out = open(O['talk'], 'wb')
                if 'track1' in tracks and not ('audiokill' in O and 'track2' in tracks): threading.Thread(target=play, args=(c, go), daemon=True).start()
    except OSError: pass
    go[0] = False; f.close(); c.close()
s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind((sys.argv[2] if len(sys.argv) > 2 else '127.0.0.1', int(sys.argv[1]) if len(sys.argv) > 1 else 554)); s.listen(); print('ok', len(frames), flush=True)
while True: threading.Thread(target=client, args=(s.accept()[0],), daemon=True).start()
