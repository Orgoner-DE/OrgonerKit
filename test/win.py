import subprocess,time,os,glob,json,sys,urllib.request
os.makedirs('shots',exist_ok=True); L=os.environ['LOCALAPPDATA']; D=L+r'\Programs\2H4Y HomeCenter'; X=D+r'\HomeCenter.exe'
subprocess.run(['reg','add',r'HKLM\SOFTWARE\Policies\Microsoft\Edge\WebView2\AdditionalBrowserArguments','/v','HomeCenter.exe','/d','--remote-debugging-port=9222 --autoplay-policy=no-user-gesture-required','/f'])
from PIL import ImageGrab
from playwright.sync_api import sync_playwright
def page(pw):
    for _ in range(60):
        try:
            b=pw.chromium.connect_over_cdp('http://127.0.0.1:9222',timeout=3000)
            for c in b.contexts:
                for p in c.pages:
                    if '127.0.0.1' in p.url: return b,p
        except Exception as e: err=e
        time.sleep(1)
    ImageGrab.grab().save('shots/fehler.png')
    print(subprocess.run(['powershell','-c',"Get-Process HomeCenter | fl MainWindowTitle,Responding,Path; Get-CimInstance Win32_Process | ? Name -match 'webview2|msedge|HomeCenter' | select Name,CommandLine | fl; Get-WinEvent -LogName Application -MaxEvents 15 | ? LevelDisplayName -eq 'Error' | fl Message; Get-ItemProperty 'HKLM:\\SOFTWARE\\WOW6432Node\\Microsoft\\EdgeUpdate\\Clients\\*' | select name,pv"],capture_output=True,text=True,errors='replace').stdout[:9000]); raise SystemExit('kein Fenster: '+str(err))
print('setup',subprocess.run(['test\\2H4Y-HomeCenter-Setup-0.9.0.exe','/S'],timeout=120).returncode,os.listdir(D))
cam=subprocess.Popen([sys.executable,'test/cam.py','554']); app=subprocess.Popen([X])
ok=lambda n,c,*i: (print('OK  ' if c else 'FEHLER',n,*i,flush=True), bad.append(n) if not c else None); bad=[]
with sync_playwright() as pw:
    b,p=page(pw); api=lambda path,d={}: p.evaluate("async([p,d])=>await (await fetch('/api/'+p,{method:'POST',body:JSON.stringify(d)})).json()",[path,d]); p.on('pageerror',lambda e:print('ERR',e))
    print(p.evaluate('navigator.userAgent')); time.sleep(3); ImageGrab.grab().save('shots/1-leer.png'); ok('Version alt',api('state')['version']=='0.9.0')
    t=time.time(); s=api('scan'); ok('Scan',isinstance(s,list),len(s),round(time.time()-t,1))
    r=api('probe',dict(host='127.0.0.1',user='admin',**{'pass':'geheim'})); ok('Probe',r['ok'],r['main'],r['info'])
    i=api('cam/save',dict(Name='Einfahrt',Url=r['main'],User='admin',Pass='geheim',Mode='auto'))['id']; p.reload(); time.sleep(10)
    q=p.evaluate("[...players.values()].map(p=>[p.cfg&&p.cfg.w,p.shown,p.lat,p.st.fps,p.st.state])"); ok('Bild',q[0][1]>100,q); ImageGrab.grab().save('shots/2-live.png')
    api('rec',dict(id=i,on=True)); time.sleep(5); f=api('rec',dict(id=i,on=False))['file']; F=glob.glob(os.path.expanduser('~/Videos/2H4Y HomeCenter/*')); ok('Aufnahme',bool(f) and os.path.getsize(F[0])>500000,F)
    p.hover('.tile'); p.click('.tile >> text=Foto'); time.sleep(1.5); ok('Foto',glob.glob(os.path.expanduser('~/Pictures/2H4Y HomeCenter/*')))
    c=open(os.environ['APPDATA']+r'\2H4Y HomeCenter\config.json',encoding='utf8').read(); ok('Passwort verschluesselt','geheim' not in c and 'PassEnc' in c)
    print('Funk',api('radio',{'id':i})); print(subprocess.run('powershell "Get-Process HomeCenter | select CPU,@{n=\'MB\';e={$_.WS/1MB}}"',capture_output=True,text=True).stdout)
    p.click('#nav >> text=Einstellungen'); time.sleep(1); u=api('update/check'); ok('Update gefunden',u['available'],u); ImageGrab.grab().save('shots/3-update.png')
    t=time.time(); 
    try: print(api('update/install'))
    except Exception as e: print('Fenster zu:',str(e)[:80])
    try: b.close()
    except Exception: pass
    app.wait(60); time.sleep(4); b,p=page(pw); time.sleep(4); z=api('state'); ok('Update installiert',z['version']=='1.0.0',z['version'],round(time.time()-t,1),'s'); ok('Kamera erhalten',len(z['cams'])==1 and z['cams'][0]['HasPass']); time.sleep(5)
    q=p.evaluate("[...players.values()].map(p=>[p.shown,p.lat,p.st.state])"); ok('Bild nach Update',q and q[0][0]>50,q); ImageGrab.grab().save('shots/4-nach-update.png'); ok('keine Updates mehr',not api('update/check')['available'])
    # zweite Instanz
    n=subprocess.run([X],timeout=20).returncode; ok('nur eine Instanz',n==0)
    try: api('host',{'cmd':'quit'})
    except Exception: pass
time.sleep(4); print(subprocess.run('tasklist /fi "imagename eq HomeCenter.exe"',capture_output=True,text=True,errors='replace').stdout)
subprocess.run([D+r'\Uninstall.exe','/S']); time.sleep(8); ok('Deinstallation',not os.path.exists(X)); ok('Einstellungen bleiben',os.path.exists(os.environ['APPDATA']+r'\2H4Y HomeCenter\config.json')); cam.kill()
print('ERGEBNIS','alles ok' if not bad else bad); sys.exit(bool(bad))
