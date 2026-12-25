import subprocess,time,os,json,sys
exec(open('test/win.py',encoding='utf8').read().split("print('setup'")[0])
A=os.environ['APPDATA']+r'\2H4Y HomeCenter'; cfg=lambda: json.load(open(A+r'\config.json',encoding='utf8'))
bad=[]; ok=lambda n,c,*i: (print('OK  ' if c else 'FEHLER',n,*i,flush=True), bad.append(n) if not c else None)
print(subprocess.run(['test\\setup-alt.exe','/S'],timeout=120).returncode)
cam=[subprocess.Popen([sys.executable,'test/cam.py',*a]) for a in (['554','127.0.0.1','talk=talk.raw'],['6554','127.0.0.2','path=/main','chan=4','audiokill','login'])]
app=subprocess.Popen([X]); Jx="async([p,d])=>await (await fetch('/api/'+p,{method:'POST',body:JSON.stringify(d)})).json()"
with sync_playwright() as pw:
    b,p=page(pw); api=lambda path,d={}: p.evaluate(Jx,[path,d]); ok('alt laeuft',api('state')['version']=='1.0.0')
    api('cam/save',dict(Name='Einfahrt',Url='rtsp://127.0.0.1/live',User='admin',Pass='geheim',Mode='turbo')); api('cam/save',dict(Name='Hof',Url='rtsp://127.0.0.2/11',User='admin',Pass='geheim',Mode='auto')); api('settings',dict(Columns=2,AutoUpdate=False)); vor=cfg()
    try: api('host',{'cmd':'quit'})
    except Exception: pass
    app.wait(30); t=time.time(); print('update',subprocess.run(['test\\setup-neu.exe','/S','/UPDATE'],timeout=120).returncode); time.sleep(3)
    try: b.close()
    except Exception: pass
    b,p=page(pw); p.on('pageerror',lambda e:print('ERR',e)); time.sleep(4); s=api('state'); ok('neu laeuft',s['version']=='1.1.0'); nach=cfg()
    ok('Einstellungen gleich',all(nach[k]==vor[k] for k in vor if k!='Cams') and all(n[k]==v[k] for n,v in zip(nach['Cams'],vor['Cams']) for k in ('Name','User','PassEnc','Mode','Id')),nach['Columns']); ok('HD an',s['settings']['Hd'])
    time.sleep(4); Q="[...players.values()].map(p=>[p.cam.Name,p.shown,Math.round(p.lat),p.cv.height,p.st.state,p.st.err])"; print(p.evaluate(Q)); t=time.time()
    while time.time()-t<100 and not all(q[4]=='live' and q[1]>30 for q in p.evaluate(Q)): time.sleep(1)
    z=p.evaluate(Q); ok('Hof repariert sich selbst',len(z)==2 and all(q[4]=='live' for q in z),round(time.time()-t),z,cfg()['Cams'][1]['Url'])
    p.click('#fix'); p.wait_for_selector('#dlg .note.ok',timeout=90000); time.sleep(1); ImageGrab.grab().save('shots/5-reparieren.png'); p.wait_for_selector('#dlg .act .btn.main:not([hidden])',timeout=90000); p.click('#dlg .act .btn.main')
    time.sleep(2); p.click('#padb'); time.sleep(2); ok('Lautsprecher bereit','bereit' in p.inner_text('.say'),p.inner_text('.say'))
    with p.expect_file_chooser() as fc: p.click('[data-n="5"]')
    fc.value.set_files(os.path.abspath('test/spruch.wav')); time.sleep(2); p.click('[data-n="5"]'); time.sleep(.8); ImageGrab.grab().save('shots/6-pads.png'); time.sleep(3)
    import struct; d=open('talk.raw','rb').read(); o=0; T=[]
    while o+17<=len(d): t,m,q,ts=struct.unpack('>dBHI',d[o:o+15]); n=struct.unpack('>H',d[o+15:o+17])[0]; T.append((t,q)); o+=17+n
    late=max(((t-T[0][0])*1000-i*20 for i,(t,q) in enumerate(T)),default=999); ok('Ton kommt an',len(T)>120 and late<20,len(T),'Pakete, max. Versp. ms',round(late,1)); ok('lueckenlos',all((y[1]-x[1])&65535==1 for x,y in zip(T,T[1:])))
    try: api('host',{'cmd':'quit'})
    except Exception: pass
time.sleep(3); [c.kill() for c in cam]; print('ERGEBNIS','alles ok' if not bad else bad); sys.exit(bool(bad))
