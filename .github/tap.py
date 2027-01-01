# Sucht im uiautomator-Dump ein Element per Text (ohne Groß/Klein) und gibt die Mitte aus.
import re, sys, xml.etree.ElementTree as ET
path, want = sys.argv[1], sys.argv[2].lower()
try:
    root = ET.parse(path).getroot()
except Exception:
    sys.exit(0)
nodes = [n for n in root.iter('node') if n.get('bounds')]
exact = [n for n in nodes if (n.get('text') or '').strip().lower() == want]
part = [n for n in nodes if want in (n.get('text') or '').lower()]
for n in (exact or part)[:1]:
    if True:
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
