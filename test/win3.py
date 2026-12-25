import subprocess,time,os,json,sys,glob,ctypes
exec(open('test/win.py',encoding='utf8').read().split("print('setup'")[0]); A=os.environ['APPDATA']+r'\2H4Y HomeCenter'; cfg=lambda: json.load(open(A+r'\config.json',encoding='utf8')); bad=[]
ok=lambda n,c,*i: (print('OK  ' if c else 'FEHLER',n,*i,flush=True), bad.append(n) if not c else None)
print(subprocess.run(['test\\setup-alt.exe','/S'],timeout=120).returncode)
cam=[subprocess.Popen([sys.executable,'test/cam.py','554',f'127.0.0.{i}']) for i in (1,2,3,4)]; app=subprocess.Popen([X]); Jx="async([p,d])=>await (await fetch('/api/'+p,{method:'POST',body:JSON.stringify(d)})).json()"
def quit(p):
    try: p.evaluate(Jx,['host',{'cmd':'quit'}])
    except Exception: pass
with sync_playwright() as pw:
    b,p=page(pw); api=lambda path,d={}: p.evaluate(Jx,[path,d]); v=api('state')['version']; subprocess.run(['reg','add',r'HKCU\Software\Microsoft\Windows\CurrentVersion\PushNotifications','/v','ToastEnabled','/t','REG_DWORD','/d','1','/f']); subprocess.run(['reg','add',r'HKCU\Software\Microsoft\Windows\CurrentVersion\Notifications\Settings','/v','NOC_GLOBAL_SETTING_TOASTS_ENABLED','/t','REG_DWORD','/d','1','/f']); ok('alt 1.1.0',v=='1.1.0',v)
    for i in (1,2,3,4): api('cam/save',dict(Name=f'Kamera {i}',Url=f'rtsp://127.0.0.{i}/live',User='admin',Pass='geheim',Mode='auto'))
    api('settings',dict(Columns=2,AutoUpdate=False)); api('pads/set',{'Boost':9}); vor=cfg(); M="""async()=>{await new Promise(r=>setTimeout(r,6000));const P=[...players.values()],a=P.map(p=>p.shown),iv=[],long=[];for(const p of P){const o=p.draw.bind(p);let l=performance.now();p.draw=(...x)=>{const n=performance.now();iv.push(n-l);l=n;o(...x)}}const ob=new PerformanceObserver(l=>l.getEntries().forEach(e=>long.push(e.duration)));ob.observe({entryTypes:['longtask']});await new Promise(r=>setTimeout(r,12000));iv.sort((x,y)=>x-y);return {fps:P.map((p,i)=>+((p.shown-a[i])/12).toFixed(1)),lat:P.map(p=>Math.round(p.lat)),p95:Math.round(iv[iv.length*.95|0]),max:Math.round(iv[iv.length-1]),ruckler:long.length,queue:P.map(p=>p.dec?.decodeQueueSize)}}"""
    p.reload(); print('vorher 4x1080p',p.evaluate(M)); quit(p); app.wait(30); print('update',subprocess.run(['test\\setup-neu.exe','/S','/UPDATE'],timeout=120).returncode); time.sleep(3)
    try: b.close()
    except Exception: pass
    b,p=page(pw); p.on('pageerror',lambda e:print('ERR',e)); time.sleep(3); ok('neu',api('state')['version']=='1.2.0'); ok('Einstellungen gleich',cfg()==vor or all(cfg()[k]==vor[k] for k in vor if k!='Cams')); ok('Pads gleich',api('pads')['Boost']==9)
    r=p.evaluate(M); print('nachher 4x1080p',r); ok('fluessig',min(r['fps'])>=23.5,r['fps']); ImageGrab.grab().save('shots/7-vier.png')
    c=[x['Id'] for x in api('state')['cams']]; ok('Waechter ab Werk aus',api('motion')['Cams']==[])
    p.click('#nav >> text=Wächter'); p.locator('#guard .row input[type=checkbox]').first.click(); p.locator('#guard label:has-text("Aufnahme starten") input').click(); p.locator('#guard >> text=Einschalten').click()
    t=time.time()
    while time.time()-t<30 and not api('motion')['Events']: time.sleep(.3)
    ok('Bewegung gemeldet',api('motion')['Events'],round(time.time()-t,1),'s'); [(time.sleep(1.5),ImageGrab.grab().save(f'shots/8-meldung{k}.png')) for k in range(3)]; n=len(api('motion')['Events'])
    print('mit Waechter',p.evaluate("[...players.values()].map(p=>p.shown)"))
    h=ctypes.windll.user32.FindWindowW(None,'2H4Y // HOMECENTER'); print('Tray',cfg()['Tray']); ctypes.windll.user32.PostMessageW(h,0x112,0xF060,0); time.sleep(3); L2=subprocess.run('tasklist /fi "imagename eq HomeCenter.exe" /nh',capture_output=True,text=True,errors='replace').stdout; print(L2); ImageGrab.grab().save('shots/8b-zu.png')
    print(subprocess.run(['powershell','-c',"Get-WinEvent -LogName Application -MaxEvents 40 | ? {$_.ProviderName -match '.NET|Application Error'} | select -First 3 | fl Message"],capture_output=True,text=True,errors='replace').stdout[:3000]); ok('Fenster zu, Programm laeuft',not ctypes.windll.user32.IsWindowVisible(h) and 'HomeCenter' in L2)
    t=time.time()
    while time.time()-t<80 and len(json.load(open(A+r'\motion.json',encoding='utf8'))['Events'])<=n: time.sleep(1)
    ok('wacht im Infobereich weiter',len(json.load(open(A+r'\motion.json',encoding='utf8'))['Events'])>n,round(time.time()-t)); subprocess.Popen([X]); time.sleep(4); ok('Fenster wieder da',bool(ctypes.windll.user32.IsWindowVisible(h)))
    ok('Aufnahme bei Bewegung',glob.glob(os.path.expanduser('~/Videos/2H4Y HomeCenter/Bewegung*.mp4'))); r=api('tv/find'); ok('TV-Suche',isinstance(r,list),r)
    p.click('#nav >> text=Live'); s=api('tv/play',{'dev':'browser','id':c[0]}); print(s); import urllib.request; d=urllib.request.urlopen(s['tv']['url']+'.mp4',timeout=10).read(400000); ok('TV-Bild',d[4:8]==b'ftyp' and b'moof' in d); api('tv/stop'); p.click('#tvb'); time.sleep(6); ImageGrab.grab().save('shots/9-tv.png'); quit(p)
time.sleep(4); [c.kill() for c in cam]; print('ERGEBNIS','alles ok' if not bad else bad); sys.exit(bool(bad))
