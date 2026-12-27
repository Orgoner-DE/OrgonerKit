"""Nachgebauter Drucker nur fuer Tests: FTPS (Port 9990, verlangt TLS-Sitzungsuebernahme) und MQTT (9883)."""
import socket, ssl, threading, json, struct, sys, subprocess, os
d = 'test/out/'; 
if not os.path.exists(d + 'k.pem'): subprocess.run(['openssl','req','-x509','-newkey','rsa:2048','-nodes','-keyout',d+'k.pem','-out',d+'c.pem','-days','30','-subj','/CN=0309TEST1234'],check=True,stderr=subprocess.DEVNULL)
ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); ctx.load_cert_chain(d+'c.pem', d+'k.pem'); ctx.maximum_version = ssl.TLSVersion.TLSv1_2
def listen(p): s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(('127.0.0.1', p)); s.listen(5); return s
files = {}
def ftp(c):
    c = ctx.wrap_socket(c, server_side=True); w = lambda s: c.sendall((s+'\r\n').encode()); f = c.makefile('rb'); w('220 Test'); p = None
    for line in f:
        k, _, a = line.decode().strip().partition(' ')
        if k == 'USER': w('331 pw')
        elif k == 'PASS':
            if a != '12345678': w('530 nein'); break
            w('230 ok')
        elif k in ('TYPE','PBSZ','PROT'): w('200 ok')
        elif k == 'PASV': p = listen(0); n = p.getsockname()[1]; w(f'227 Passive (127,0,0,1,{n>>8},{n&255})')
        elif k == 'STOR':
            s,_ = p.accept(); w('150 los'); s = ctx.wrap_socket(s, server_side=True); reuse = s.session_reused; b = b''
            while True:
                try: x = s.recv(65536)
                except OSError: break
                if not x: break
                b += x
            s.close(); files[a] = b; print('STOR', a, len(b), 'Sitzung uebernommen:', reuse, flush=True); open(d+'empfangen.bin','wb').write(b); w('226 fertig' if reuse else '522 session reuse required')
        elif k == 'QUIT': w('221 bye'); break
        else: w('500 ?')
    c.close()
def rd(c, n):
    b = b''
    while len(b) < n:
        x = c.recv(n-len(b)); 
        if not x: raise EOFError
        b += x
    return b
def mqtt(c):
    c = ctx.wrap_socket(c, server_side=True)
    try:
        while True:
            t = rd(c,1)[0]; n = 0; m = 1
            while True:
                x = rd(c,1)[0]; n += (x&127)*m; m *= 128
                if not x & 128: break
            b = rd(c,n)
            if t>>4 == 1: c.sendall(bytes([0x20,2,0, 0 if b.endswith(b'12345678') else 5]))
            elif t>>4 == 8: print('SUB', b[4:-1].decode(), flush=True); c.sendall(bytes([0x90,3,b[0],b[1],0]))
            elif t>>4 == 3:
                l = struct.unpack('>H', b[:2])[0]; j = json.loads(b[2+l:]); print('PUB', b[2:2+l].decode(), json.dumps(j), flush=True)
                if j['print']['subtask_name'] == 'stumm': continue
                r = json.dumps({'print': {'command':'project_file','result':'success','x':'y'*300}}).encode(); tp = b'device/0309TEST1234/report'; body = struct.pack('>H',len(tp))+tp+r; ln = len(body); c.sendall(bytes([0x30, (ln&127)|128, ln>>7])+body[:50]); c.sendall(body[50:])
    except (EOFError, OSError): pass
def srv(p, fn):
    s = listen(p)
    while True:
        c,_ = s.accept(); threading.Thread(target=lambda c=c: _run(fn,c), daemon=True).start()
def _run(fn, c):
    try: fn(c)
    except Exception as e: print('Server', type(e).__name__, e, flush=True)
threading.Thread(target=srv, args=(9990,ftp), daemon=True).start(); print('bereit', flush=True); srv(9883, mqtt)
