#!/usr/bin/env python3
"""Baut www/engine, www/profiles und www/i18n aus den geprueften Release-Dateien der Engine."""
import gzip, json, glob, os, re, shutil, sys, hashlib
HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
X = sys.argv[1]; PO = sys.argv[2]; CAT = sys.argv[3]; OUT = sys.argv[4]
os.makedirs(OUT + '/engine', exist_ok=True); os.makedirs(OUT + '/profiles', exist_ok=True); os.makedirs(OUT + '/i18n', exist_ok=True)
# --- Engine (nur st und mt, ohne vorkomprimierte Kopien)
E = glob.glob(X + '/engine/*/')[0]
man = json.load(open(E + 'manifest.json'))
want = ['manifest.json', man['host']['file'], 'engine-st.mjs', 'engine-st.wasm', 'engine-mt.mjs', 'engine-mt.wasm', 'LICENSE', 'NOTICE', 'SOURCE.md', 'THIRD-PARTY-NOTICES.md'] + [c['file'] for c in man['host']['chunks']]
for f in want:
    b = open(E + f, 'rb').read()
    exp = man['files'].get(f, {}).get('sha256')
    if exp: assert hashlib.sha256(b).hexdigest() == exp, f
    open(OUT + '/engine/' + f, 'wb').write(b)
man['variants'].pop('mt64', None)
# Korrektur am Engine-Wirt: ohne SharedArrayBuffer (Android-WebView, nicht isolierte Seiten) wirft der blosse Name einen Fehler.
rt = next(c['file'] for c in man['host']['chunks'] if 'engineRuntime' in c['file']); src = open(OUT + '/engine/' + rt, encoding='utf8').read()
alt, neu = 'memory && memory.buffer instanceof SharedArrayBuffer ?', 'memory && typeof SharedArrayBuffer !== "undefined" && memory.buffer instanceof SharedArrayBuffer ?'
assert src.count(alt) == 1; src = src.replace(alt, neu).encode(); open(OUT + '/engine/' + rt, 'wb').write(src)
for k in ('sha256', 'bytes'):
    if k in man['files'].get(rt, {}): man['files'][rt][k] = hashlib.sha256(src).hexdigest() if k == 'sha256' else len(src)
man['files'] = {k: v for k, v in man['files'].items() if k in want}
json.dump(man, open(OUT + '/engine/manifest.json', 'w'), indent=1)
# --- Profile: Bambu Lab komplett, Prusa CORE One L als Zweitdrucker
P = glob.glob(X + '/profiles/*/profiles/*/index.*.json')[0]; D = os.path.dirname(P) + '/'
idx = json.load(open(P))
def load(v):
    ref = next(x for x in idx['vendors'] if x['id'] == v)['bundle']; return json.load(gzip.open(D + ref['path']))
bbl, lib, prusa = load('BBL'), load('OrcaFilamentLibrary'), load('Prusa')
def chain_get(b, typ, name, key):
    seen = 0
    while name and seen < 30:
        p = b['presets'][typ].get(name) or (lib['presets'][typ].get(name) if typ == 'filament' else None)
        if p is None: return None
        if key in p: return p[key]
        name = p.get('inherits'); seen += 1
    return None
def flat(b, typ, name):
    """Vererbungskette wie flattenPreset (nur fuer die Kompatibilitaetspruefung)."""
    chain = []; cur = b; n = name
    while n:
        p = cur['presets'][typ].get(n)
        if p is None and typ == 'filament' and cur is not lib: cur = lib; p = cur['presets'][typ].get(n)
        if p is None: raise KeyError(n)
        chain.append(p); n = p.get('inherits')
    out = dict(idx['defaults'][typ])
    for p in reversed(chain): out.update(p)
    return out
def compile_cond(c):
    toks = re.findall(r'\s*(=~|!~)\s*/((?:[^/\\]|\\.)*)/|\s*("(?:[^"\\]|\\.)*")|\s*(==|!=|<=|>=|<|>|\(|\)|\[|\])|\s*(&&|\|\||!)|\s*([A-Za-z_]\w*)|\s*(-?\d+(?:\.\d+)?)', c)
    out = []; py = []
    for op, rx, st, cmp_, log, ident, num in toks:
        if op: v = py.pop() if py[-1] != ']' else None
        if op:
            if v is None:  # ident[index]
                j = len(py) - 1; depth = 1; tail = [']']
                while depth: 
                    t = py.pop(); tail.insert(0, t); depth += (t == ']') - (t == '[')
                v = py.pop() + ''.join(tail)
            py.append(f"{'not ' if op == '!~' else ''}bool(re.fullmatch({rx!r}, str({v}), re.S))")
        elif st: py.append(st)
        elif cmp_: py.append(cmp_)
        elif log: py.append({'&&': ' and ', '||': ' or ', '!': ' not '}[log])
        elif ident: py.append(f' {ident} ' if ident in ('and', 'or', 'not') else f'V({ident!r})')
        elif num: py.append(num)
    return ''.join(py)
def conv(v):
    if isinstance(v, list): return [conv(x) for x in v]
    try: return float(v)
    except Exception: return v
def cond_ok(c, printer, pname):
    if not c: return True
    env = dict(printer); env['printer_preset'] = pname; env['num_extruders'] = str(len(printer.get('nozzle_diameter', ['0.4'])))
    try: return bool(eval(compile_cond(c), {'V': lambda k: conv(env[k]), 're': re, 'bool': bool, 'str': str}))
    except Exception: return True
gold = json.load(gzip.open(glob.glob(X + '/profiles/*/goldens.json.gz')[0]))
def compat(vid, b):
    printers = {n: flat(b, 'machine', n) for n, p in b['presets']['machine'].items() if p.get('instantiation') == 'true'}
    sel = {}
    for t, bs in (('process', [b]), ('filament', [b, lib])):
        sel[t] = []
        for q in bs:
            for n, p in q['presets'][t].items():
                if p.get('instantiation') != 'true': continue
                f = flat(q, t, n); sel[t].append((n, f.get('compatible_printers') or [], f.get('compatible_printers_condition') or '', q is lib, n.split('@')[0].strip()))
    res = {}; good = 0
    for pn, pc in printers.items():
        r = {}
        for t in ('process', 'filament'):
            named = {al for n, cp, cc, il, al in sel[t] if pn in cp}
            ok = [n for n, cp, cc, il, al in sel[t] if (pn in cp if cp else cond_ok(cc, pc, pn)) and not (il and not cp and al in named)]
            r[t] = ok
        g = gold['compatibility'][vid].get(pn)
        h = lambda l: hashlib.sha256('\n'.join(sorted(l)).encode()).hexdigest()
        if g and g['processes'] == h(r['process']) and g['filaments'] == h(r['filament']): good += 1
        else: print('ABWEICHUNG', pn, len(r['process']), len(r['filament']), g and g['counts'])
        res[pn] = r
    print(vid, 'Kompatibilitaet identisch mit OrcaSlicer:', good, '/', len(printers))
    return res
comp = {'BBL': compat('BBL', bbl), 'Prusa': compat('Prusa', prusa)}
def prune(vid, b, keep_printer):
    comp[vid] = {p: v for p, v in comp[vid].items() if keep_printer(p)}; printers = list(comp[vid])
    keep = {'machine': set(printers), 'process': set(), 'filament': set()}
    for v in comp[vid].values():
        for t in ('process', 'filament'): keep[t] |= {n for n in v[t] if n in b['presets'][t]}
    for t in keep:
        todo = list(keep[t])
        while todo:
            par = (b['presets'][t].get(todo.pop()) or {}).get('inherits')
            if par and par not in keep[t]: keep[t].add(par); todo.append(par)
        b['presets'][t] = {n: p for n, p in b['presets'][t].items() if n in keep[t]}
        if b['adjust'].get(t): b['adjust'][t] = {n: p for n, p in b['adjust'][t].items() if n in keep[t]}
        b['renamed'][t] = {a: c for a, c in b['renamed'].get(t, {}).items() if c in keep[t]}
    b['report'] = {}; b['assets'] = {}
    return printers
pp = prune('Prusa', prusa, lambda n: 'CORE One L' in n); bp = prune('BBL', bbl, lambda n: not re.search(r'H2C|H2D|X2D', n))  # Zwei-Duesen-Drucker: Exportformat hier nicht umgesetzt; lib['report'] = {}; lib['assets'] = {}
print('Prusa:', len(pp), 'BBL:', len(bp), {t: len(v) for t, v in bbl['presets'].items()}, 'Prusa', {t: len(v) for t, v in prusa['presets'].items()})
def vinfo(v, names):
    x = next(q for q in idx['vendors'] if q['id'] == v); return {'id': v, 'name': x['name'], 'version': x['version'], 'printers': [p for p in x['printers'] if p['name'] in names]}
out = {'format': 1, 'engine': idx['engine'], 'defaults': idx['defaults'], 'vendors': [vinfo('BBL', bp), vinfo('Prusa', pp)],
       'bambuIds': {k: v['bambu_id'] for k, v in json.load(open(HERE + '/vendor/orca/bambu_filament_ids.json'))['filaments'].items()}, 'devices': json.load(open(HERE + '/vendor/orca/devices.json'))}
def w(name, o):
    s = json.dumps(o, ensure_ascii=False, separators=(',', ':')).encode(); open(f'{OUT}/profiles/{name}.json', 'wb').write(s); print(name, len(s), len(gzip.compress(s)))
w('index', out); w('BBL', bbl); w('Prusa', prusa); w('Library', lib); w('compat', comp)
# --- Deutsche Texte aus OrcaSlicers eigener Uebersetzung
def po(path):
    res = {}; cur = None; mid = []; mstr = []; fuzzy = False; nextf = False
    unq = lambda s: re.sub(r'\\(.)', lambda m: {'n': '\n', 't': '\t', 'r': '\r'}.get(m[1], m[1]), s)
    def flush():
        if mid and mstr:
            a, b = ''.join(mid), ''.join(mstr)
            if a and b and a != b and not fuzzy: res[a] = b
    for line in open(path, encoding='utf8'):
        line = line.rstrip('\n')
        if line.startswith('#,') and 'fuzzy' in line: nextf = True
        m = re.match(r'^(msgctxt|msgid_plural|msgid|msgstr(?:\[\d\])?) "(.*)"$', line)
        if m:
            k = m[1]
            if k == 'msgctxt': flush(); mid, mstr = [], []; cur = None; continue
            if k == 'msgid': flush(); mid, mstr = [unq(m[2])], []; cur = 'id'; fuzzy = nextf; nextf = False
            elif k == 'msgid_plural': cur = None
            elif k in ('msgstr', 'msgstr[0]'): mstr = [unq(m[2])]; cur = 'str'
            else: cur = None
        elif line.startswith('"') and cur:
            (mid if cur == 'id' else mstr).append(unq(line[1:-1]))
    flush(); return res
tr = po(PO)
strings = set()
def walk(o):
    if isinstance(o, str): strings.add(o)
    elif isinstance(o, list): [walk(x) for x in o]
    elif isinstance(o, dict): [walk(x) for x in o.values()]
walk(json.load(open(CAT)))
hs = open(E + next(c['file'] for c in man['host']['chunks'] if 'service' in c['file']), encoding='utf8').read()
de = {s: tr[s] for s in strings if s in tr}
fmt = {}
for k, v in tr.items():
    if k in de: continue
    if len(k) > 3 and k in hs: de[k] = v
    elif len(k) > 14 and re.search(r'%\d%|%s|%d|%\d?\.\d+f', k) and k.count('\n') < 6: fmt[k] = v
    elif len(k) > 24 and ' ' in k and '<' not in k and not re.search(r'account|log ?in|cloud|download|window|dialog|plugin|network|firmware|camera|project page|gizmo|cut plane', k, re.I): de[k] = v
json.dump({'text': de, 'format': fmt}, open(OUT + '/i18n/de.json', 'w'), ensure_ascii=False, separators=(',', ':'))
print('Uebersetzt:', len(de), 'Formate', len(fmt), os.path.getsize(OUT + '/i18n/de.json'), 'fehlend von Katalogtexten:', len([s for s in strings if s not in tr and ' ' in s]))
