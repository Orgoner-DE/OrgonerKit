# Sucht im uiautomator-Dump ein Element per Text (ohne Groß/Klein) und gibt die Mitte aus.
import re, sys, xml.etree.ElementTree as ET
path, want = sys.argv[1], sys.argv[2].lower()
try:
    root = ET.parse(path).getroot()
except Exception:
    sys.exit(0)
for n in root.iter('node'):
    t = (n.get('text') or '').lower()
    if want in t and n.get('bounds'):
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
