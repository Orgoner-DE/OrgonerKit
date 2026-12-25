import subprocess,time,os,json,sys,struct
exec(open('test/win.py',encoding='utf8').read().split("print('setup'")[0].replace('--autoplay','--use-fake-device-for-media-stream --autoplay')); A=os.environ['APPDATA']+r'\2H4Y HomeCenter'; cfg=lambda: json.load(open(A+r'\config.json',encoding='utf8')); bad=[]
ok=lambda n,c,*i: (print('OK  ' if c else 'FEHLER',n,*i,flush=True), bad.append(n) if not c else None)
print(subprocess.run(['test\\setup-alt.exe','/S'],timeout=120).returncode); cam=[subprocess.Popen([sys.executable,'test/cam.py','554','127.0.0.1','talk=talk.raw']),subprocess.Popen([sys.executable,'test/cam.py','554','127.0.0.2'])]; app=subprocess.Popen([X]); Jx="async([p,d])=>await (await fetch('/api/'+p,{method:'POST',body:JSON.stringify(d)})).json()"
def quit(p):
    try: p.evaluate(Jx,['host',{'cmd':'quit'}])
    except Exception: pass
with sync_playwright() as pw:
    b,p=page(pw); api=lambda path,d={}: p.evaluate(Jx,[path,d]); ok('alt',api('state')['version']=='1.4.0')
    for i in (1,2): api('cam/save',dict(Name=f'Kamera {i}',Url=f'rtsp://127.0.0.{i}/live',User='admin',Pass='geheim',Mode='auto'))
    c=[x['Id'] for x in api('state')['cams']]; api('settings',dict(Columns=2,AutoUpdate=False)); api('pads/set',{'Boost':9}); api('motion/set',{'cam':c[1],'on':True,'Sens':3}); api('fx/set',{'id':c[1],'f':{'on':True,'pal':3,'auto':True}}); vor=cfg(); alt=[api('pads'),api('motion')['Cams'],api('fx')]
    quit(p); app.wait(30); print('update',subprocess.run(['test\\setup-neu.exe','/S','/UPDATE'],timeout=120).returncode)
    try: b.close()
    except Exception: pass
    b,p=page(pw); p.on('pageerror',lambda e:(print('ERR',e),bad.append('JS'))); time.sleep(8); ok('neu',api('state')['version']=='1.4.1'); n=cfg(); ok('Einstellungen gleich',all(n[k]==vor[k] for k in vor if k!='Cams') and all(x[k]==y[k] for x,y in zip(n['Cams'],vor['Cams']) for k in ('Name','Url','User','PassEnc','Mode'))); ok('Pads, Waechter, Filter gleich',[api('pads'),api('motion')['Cams'],api('fx')]==alt)
    ok('Hinweis da',p.is_visible('.hint')); ImageGrab.grab().save('shots/11-hud.png'); p.click('.hint >> text=Verstanden'); p.click('.tile >> nth=0 >> .hb >> nth=1'); time.sleep(2); ok('Infrarot erklaert sich','Infrarot' in p.inner_text('#toast'),p.inner_text('#toast')[:60])
    p.hover('.tile >> nth=0'); p.keyboard.down('v'); t=time.time(); L=False
    while time.time()-t<10 and not L: L=p.evaluate("!!(Hud.on&&Hud.on.live)"); time.sleep(.02)
    ok('Mikrofon + Kanal offen',L,round((time.time()-t)*1000),'ms',p.inner_text('#toast')); time.sleep(3); ImageGrab.grab().save('shots/12-sprechen.png'); p.keyboard.up('v'); time.sleep(1); ok('zu nach Loslassen',not p.evaluate("!!Hud.on"))
    d=open('talk.raw','rb').read(); o=0; T=[]
    while o+17<=len(d): x=struct.unpack('>dBHI',d[o:o+15]); k=struct.unpack('>H',d[o+15:o+17])[0]; T.append((x[0],x[2],d[o+17:o+17+k])); o+=17+k
    late=max(((x[0]-T[0][0])*1000-i*20 for i,x in enumerate(T)),default=999); laut=sum(len(set(x[2]))>6 for x in T); ok('Sprache kommt an',len(T)>120 and laut>10 and late<30 and all((y[1]-x[1])&65535==1 for x,y in zip(T,T[1:])),len(T),'Pakete',laut,'mit Ton, max. Versp.',round(late,1))
    Q="[...players.values()].map(p=>[p.shown,Math.round(p.lat)])"; a=p.evaluate(Q); time.sleep(5); e=p.evaluate(Q); ok('Bild fluessig',(e[0][0]-a[0][0])/5>=23,[(y[0]-x[0])/5 for x,y in zip(a,e)],e); quit(p)
time.sleep(4); [x.kill() for x in cam]; print('ERGEBNIS','alles ok' if not bad else bad); sys.exit(bool(bad))
