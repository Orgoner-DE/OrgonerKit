"""Kleine RTSP-Testkamera: spielt t.h264 (1080p, High, 4 Referenzbilder) in Echtzeit als Endlosschleife ab. python cam.py [port]"""
import socket, struct, sys, threading, time, os, re
data = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 't.h264'), 'rb').read()
nals = [n.rstrip(b'\0') for n in re.split(b'\0\0\1', data) if n.strip(b'\0')]
frames, cur = [], []
for n in nals:
    t = n[0] & 31
    if t == 6: continue
    cur.append(n)
    if t in (1, 5): frames.append(cur); cur = []
SDP = 'v=0\r\no=- 0 0 IN IP4 0.0.0.0\r\ns=t\r\nt=0 0\r\na=control:*\r\nm=video 0 RTP/AVP 96\r\na=rtpmap:96 H264/90000\r\na=fmtp:96 packetization-mode=1\r\na=control:track1\r\n'
def play(c, go):
    seq = 0; i = 0; t0 = time.perf_counter()
    try:
        while go[0]:
            f = frames[i % len(frames)]; ts = (i * 3600) & 0xFFFFFFFF
            for k, n in enumerate(f):
                last = k == len(f) - 1
                parts = [n] if len(n) < 1400 else [bytes([n[0] & 0xE0 | 28, (0x80 if o == 1 else 0) | (0x40 if o + 1398 >= len(n) else 0) | n[0] & 31]) + n[o:o + 1398] for o in range(1, len(n), 1398)]
                for j, p in enumerate(parts):
                    r = struct.pack('>BBHII', 0x80, 96 | (0x80 if last and j == len(parts) - 1 else 0), seq, ts, 7) + p; seq = (seq + 1) & 0xFFFF; c.sendall(b'$\0' + struct.pack('>H', len(r)) + r)
            i += 1; time.sleep(max(0, t0 + i / 25 - time.perf_counter()))
    except OSError: pass
def client(c):
    go = [True]; buf = b''
    try:
        while True:
            d = c.recv(4096)
            if not d: break
            buf += d
            while b'\r\n\r\n' in buf:
                q, buf = buf.split(b'\r\n\r\n', 1); q = q.decode(); m = q.split()[0]; cs = re.search(r'CSeq: (\d+)', q)[1]; h = ''; b = ''
                if m == 'DESCRIBE': b = SDP; h = 'Content-Type: application/sdp\r\nContent-Length: %d\r\n' % len(b)
                if m == 'SETUP': h = 'Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n'
                c.sendall(('RTSP/1.0 200 OK\r\nCSeq: %s\r\nSession: 1\r\n%s\r\n%s' % (cs, h, b)).encode())
                if m == 'PLAY': threading.Thread(target=play, args=(c, go), daemon=True).start()
    except OSError: pass
    go[0] = False; c.close()
s = socket.socket(); s.bind(('127.0.0.1', int(sys.argv[1]) if len(sys.argv) > 1 else 554)); s.listen(); print('ok', len(frames), flush=True)
while True: threading.Thread(target=client, args=(s.accept()[0],), daemon=True).start()
