#!/usr/bin/env python3
"""Erzeugt ui/data/*.js aus dem Paket bluetooth-numbers (MIT, Koen Vervloesem).
Aufruf: python3 -I tools/gen-data.py <Ordner mit entpacktem bluetooth_numbers>"""
import ast, json, pathlib, re, sys
src = pathlib.Path(sys.argv[1]); out = pathlib.Path(__file__).resolve().parent.parent / 'ui/data'
def load(name):  # nur Daten lesen, keinen fremden Code ausfuehren
    t = ast.parse((src / name).read_text('utf-8'))
    for n in t.body:
        v = getattr(n, 'value', None)
        if isinstance(v, ast.Call) and v.args and isinstance(v.args[0], ast.Dict): return v.args[0]
    raise SystemExit(name)
def key(k):
    if isinstance(k, ast.Constant): return k.value
    if isinstance(k, ast.Call): return ast.literal_eval(k.args[0]) if k.args else ast.literal_eval(k.keywords[0].value)
SUF = re.compile(r"[\s,.]*\b(co|ltd|inc|corp|corporation|limited|llc|gmbh|ag|s\.?a|b\.?v|a/s|ab|oy|pty|plc|company|technologies|technology|electronics|electronic|international|holdings?|group|kg|s\.?r\.?l|s\.?p\.?a|incorporated)\b\.?(?=[\s,.)]|$)", re.I)
def short(s):
    s = re.sub(r'\s+', ' ', s).strip(); s = re.sub(r'\(.*?\)', '', s); p = None; t = s
    while p != t: p = t; t = re.sub(r'[\s,.&]+$', '', SUF.sub('', t, count=0)) if len(SUF.sub('', t).strip(' ,.&')) > 2 else t
    t = t.strip(' ,.&-') or s
    if t.isupper() and len(t) > 5: t = t.title()
    return t.replace('\n', ' ').replace('`', "'").replace('\\', '')[:34]
def pairs(name): d = load(name); return [(key(k), ast.literal_eval(v)) for k, v in zip(d.keys, d.values)]
co = '\n'.join(f'{k:x} {short(v)}' for k, v in sorted(pairs('_companies.py')))
sv = '\n'.join(f'{k:04x} {v[:44]}' for k, v in sorted((k, v) for k, v in pairs('_services.py') if isinstance(k, int)))
(out / 'numbers.js').write_text('window.BT_CO=' + json.dumps(co, ensure_ascii=False) + ';\nwindow.BT_SV=' + json.dumps(sv, ensure_ascii=False) + ';\n', 'utf-8')
by = {}
for k, v in pairs('_ouis.py'):
    k = re.sub(r'[^0-9A-F]', '', k.upper())
    if len(k) == 6: by.setdefault(short(v), []).append(k)
ou = '\n'.join(n + '\t' + ''.join(sorted(l)) for n, l in sorted(by.items()))
(out / 'oui.js').write_text('window.BT_OUI=' + json.dumps(ou, ensure_ascii=False) + ';window.onOui&&onOui();\n', 'utf-8')
