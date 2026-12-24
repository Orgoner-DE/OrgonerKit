# Vergleicht die Aufnahme des Emulator-Tons mit den Soll-Pegeln der App.
import array, math, re, sys
raw, t0, log = sys.argv[1], float(sys.argv[2]), sys.argv[3]
a = array.array('h'); d = open(raw, 'rb').read(); a.frombytes(d[:len(d) // 2 * 2])
SR = 16000
print('Aufnahme %.1f s' % (len(a) / SR))
def level(t):  # 330-Hz-Anteil in dBFS, 2 s
    s = a[int((t - t0) * SR):int((t - t0 + 2) * SR)]
    if len(s) < SR: return -200.0
    w = 2 * math.pi * 330 / SR; best = 0; n = SR // 10
    v = []
    for k in range(0, len(s) - n, n):
        c = sum(s[k + i] * math.cos(w * i) for i in range(n)); q = sum(s[k + i] * math.sin(w * i) for i in range(n))
        v.append(2 * math.hypot(c, q) / n / 32768)
    v.sort()
    return 20 * math.log10(max(v[len(v) // 2], 1e-9))
rows = []
for l in open(log):
    m = re.search(r'^\s*(\d+\.\d+).*PEGEL pos=([\d.]+) idx=(\d+) gain=(-?[\d.]+) soll=(-?[\d.]+)', l)
    if m: rows.append([float(x) for x in m.groups()])
if not rows: print('keine Messpunkte'); sys.exit(1)
ref = None; bad = 0
for t, pos, idx, g, soll in rows:
    ist = level(t + 1.5)
    if ref is None: ref = ist - soll
    e = ist - ref - soll
    if abs(e) > 1.0: bad += 1
    print('Regler %5.1f %%  Stufe %2d  fein %6.2f dB  soll %7.2f  gemessen %7.2f  Fehler %+.2f' % (pos * 100, idx, g, soll, ist - ref, e))
print('Referenz %.2f dBFS' % ref)
if ref < -60: print('kein Ton in der Aufnahme'); bad = 99
sys.exit(1 if bad else 0)
