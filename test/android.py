# Echtes Update im Android-Emulator, bedient nur über Bildschirm-Tipper
import subprocess,re,time,sys
def sh(*a): return subprocess.run(['adb',*a],capture_output=True,text=True,timeout=120).stdout
def dump():
    for _ in range(4):
        sh('shell','uiautomator dump /sdcard/u.xml'); x=sh('shell','cat /sdcard/u.xml')
        if '<node' in x: return x
        time.sleep(2)
    return ''
def find(t,x):
    for m in re.finditer(r'<node [^>]*>',x):
        s=m.group(0); a=re.search(r' text="([^"]*)"',s).group(1); d=re.search(r'content-desc="([^"]*)"',s).group(1); i=re.search(r'resource-id="([^"]*)"',s).group(1)
        if re.search(t,a) or re.search(t,d) or re.search(t,i):
            b=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',s).group(1)))); return ((b[0]+b[2])//2,(b[1]+b[3])//2,a or d)
def tipp(t,sek=60):
    e=time.time()+sek
    while time.time()<e:
        p=find(t,dump())
        if p: sh('shell','input','tap',str(p[0]),str(p[1])); print('OK getippt:',p[2],flush=True); return p
        time.sleep(2)
    raise SystemExit('FEHLT nicht gefunden: '+t)
def ver(): return re.search(r'versionName=(\S+)',sh('shell','dumpsys package de.h4y.formwerk') or 'versionName=?').group(1)
def bild(n): open(n,'wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout)
print(sh('install','-r','alt/alt.apk').strip()); print('vorher',ver()); sh('shell','am start -W -n de.h4y.formwerk/.Main'); time.sleep(45); bild('a1.png')
tipp('^Update suchen$|^bUpd$',90); time.sleep(4); bild('a2.png'); tipp('Jetzt aktualisieren'); time.sleep(12); bild('a3.png')
frei=False
for z in range(45):
    if ver().startswith('2.1.1'): break
    x=dump(); L=[t for t in re.findall(r' text="([^"]{3,140})"',x)]; q=' | '.join(L)
    if re.search('Allow from this source|Dieser Quelle',q):
        if not frei: p=find('^(Allow from this source|Dieser Quelle vertrauen)$',x); sh('shell','input','tap',str(p[0]),str(p[1])); frei=True; print('OK Quelle erlaubt',flush=True)
        else: sh('shell','input','keyevent','4'); print('zurück',flush=True)
    else:
        for t in (r'^(Settings|Einstellungen)$',r'^(Update|Aktualisieren|UPDATE)$',r'^Jetzt aktualisieren$',r'^Update suchen$'):
            p=find(t,x)
            if p and not (t.startswith('^Jetzt') and re.search('geladen|Geladen',q) and 'Abgebrochen' not in q): sh('shell','input','tap',str(p[0]),str(p[1])); print('OK getippt:',p[2],flush=True); bild('b%02d.png'%z); break
        else: print('sieht:',q[:300],flush=True)
    time.sleep(4)
bild('a4.png'); v=ver(); print('nachher',v); sh('shell','am start -W -n de.h4y.formwerk/.Main'); time.sleep(40); bild('a5.png'); tipp('^Update suchen$|^bUpd$',60); time.sleep(5); x=dump(); bild('a6.png'); a=find('ist aktuell',x); print('OK' if a else 'FEHLT',a and a[2]); ok=v.startswith('2.1.1') and a; print('ERGEBNIS','ALLES OK' if ok else 'FEHLER'); sys.exit(0 if ok else 1)
