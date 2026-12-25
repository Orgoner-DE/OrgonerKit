import subprocess,time,os,json,sys
exec(open('test/win.py',encoding='utf8').read().split("print('setup'")[0]); A=os.environ['APPDATA']+r'\2H4Y HomeCenter'; cfg=lambda: json.load(open(A+r'\config.json',encoding='utf8')); bad=[]
ok=lambda n,c,*i: (print('OK  ' if c else 'FEHLER',n,*i,flush=True), bad.append(n) if not c else None)
print(subprocess.run(['test\\setup-alt.exe','/S'],timeout=120).returncode); cam=[subprocess.Popen([sys.executable,'test/cam.py','554',f'127.0.0.{i}']) for i in (1,2)]; app=subprocess.Popen([X]); Jx="async([p,d])=>await (await fetch('/api/'+p,{method:'POST',body:JSON.stringify(d)})).json()"
with sync_playwright() as pw:
    b,p=page(pw); api=lambda path,d={}: p.evaluate(Jx,[path,d]); ok('alt',api('state')['version']=='1.2.0')
    for i in (1,2): api('cam/save',dict(Name=f'Kamera {i}',Url=f'rtsp://127.0.0.{i}/live',User='admin',Pass='geheim',Mode='auto'))
    c=[x['Id'] for x in api('state')['cams']]; api('settings',dict(Columns=2,AutoUpdate=False)); api('pads/set',{'Boost':9}); api('motion/set',{'cam':c[1],'on':True,'Sens':3}); D=lambda: {f:open(A+'\\'+f,encoding='utf8').read() for f in ('config.json','motion.json')}; vor=cfg(); mv=api('motion')
    try: api('host',{'cmd':'quit'})
    except Exception: pass
    app.wait(30); print('update',subprocess.run(['test\\setup-neu.exe','/S','/UPDATE'],timeout=120).returncode); time.sleep(3)
    try: b.close()
    except Exception: pass
    b,p=page(pw); p.on('pageerror',lambda e:(print('ERR',e),bad.append('JS'))); time.sleep(6); ok('neu',api('state')['version']=='1.3.0'); n=cfg(); ok('Einstellungen gleich',all(n[k]==vor[k] for k in vor if k!='Cams') and all(a[k]==b2[k] for a,b2 in zip(n['Cams'],vor['Cams']) for k in ('Name','Url','User','PassEnc','Mode'))); m=api('motion'); ok('Waechter + Pads gleich',m['Cams']==mv['Cams'] and m['Sens']==3 and api('pads')['Boost']==9)
    Q="[...players.values()].map(p=>[p.shown,Math.round(p.lat),p.st.state])"; print(p.evaluate(Q)); p.hover('.tile >> nth=0'); p.click('.tile >> nth=0 >> text=Spezial'); time.sleep(3); p.click('#spec >> text="Wärmebild-Look" >> nth=0'); time.sleep(5); z=p.evaluate("()=>{const t=[...tiles.values()][0];return {fx:!!t.fxcv,w:t.fxcv&&t.fxcv.width,soft:FX.soft,vis:t.fxcv&&!t.fxcv.hidden}}"); ok('Filter aktiv',z['fx'] and z['vis'],z); a=p.evaluate(Q); time.sleep(5); e=p.evaluate(Q); print('Bilder in 5 s',e[0][0]-a[0][0],e); ImageGrab.grab().save('shots/10-spezial.png')
    ok('Verzug ohne Grafikkarte',e[0][1]<400,e[0][1]); r=p.evaluate(open('test/pix.js',encoding='utf8').read()); [ok('Filterbild '+x[0],x[4],x[1:4]) for x in r]; p.click('#spec .chips >> text="Original"'); time.sleep(3); a=p.evaluate(Q); time.sleep(4); e=p.evaluate(Q); ok('Original wieder fluessig',(e[0][0]-a[0][0])/4>=23,(e[0][0]-a[0][0])/4,e)
    try: api('host',{'cmd':'quit'})
    except Exception: pass
time.sleep(4); [c.kill() for c in cam]; print('ERGEBNIS','alles ok' if not bad else bad); sys.exit(bool(bad))
