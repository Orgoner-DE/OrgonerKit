import json,sys
from playwright.sync_api import sync_playwright
MOCK=open('/home/claude/explorer/test/mock.js').read()
URL='file:///home/claude/explorer/assets/index.html'
R=[];fails=0
def ok(c,m):
    global fails
    R.append(('OK  ' if c else 'FAIL')+' '+m)
    if not c: fails+=1
with sync_playwright() as p:
    b=p.chromium.launch();pg=b.new_page(viewport={'width':390,'height':844},has_touch=True)
    errs=[];pg.on('pageerror',lambda e:errs.append(str(e)));pg.on('console',lambda m:m.type=='error' and 'Failed to load resource' not in m.text and errs.append(m.text))
    pg.add_init_script(MOCK);pg.goto(URL);pg.evaluate('localStorage.clear()');pg.reload();pg.wait_for_timeout(200)
    W=lambda t=150:pg.wait_for_timeout(t)
    def longpress(sel):
        pg.locator(sel).evaluate("e=>e.scrollIntoView({block:'center'})");W(50)
        box=pg.locator(sel).bounding_box();pg.mouse.move(box['x']+60,box['y']+box['height']/2);pg.mouse.down();W(600);pg.mouse.up();W()
    ok(pg.locator('.vol').count()==3,'Laufwerke: 3 Karten (intern, SD, System)')
    ok('frei von' in pg.inner_text('.vol >> nth=0'),'Speicherplatz angezeigt')
    pg.screenshot(path='/tmp/fx-home.png')
    pg.click('.vol >> nth=0');W()
    ok(pg.locator('#out .it').count()==5,'Interner Speicher: 5 sichtbare Ordner (versteckte aus) -> %d'%pg.locator('#out .it').count())
    ok('Interner Speicher' in pg.inner_text('#crumbs'),'Pfadleiste')
    pg.click('.it:has-text("DCIM")');W();pg.click('.it:has-text("Camera")');W()
    ok(pg.locator('#out .it').count()==12,'Camera: 12 Fotos')
    for v in ['grid','det','list']:
        pg.click(f'.seg [data-view={v}]');W()
        ok(pg.get_attribute(f'.seg [data-view={v}]','aria-pressed')=='true','Ansicht '+v+' aktiv')
        pg.screenshot(path=f'/tmp/fx-{v}.png')
    pg.click('.seg [data-view=grid]');W(300)
    ok(pg.locator('.grid .it img').count()>=6,'Raster: Vorschaubilder geladen (%d)'%pg.locator('.grid .it img').count())
    pg.click('.seg [data-view=list]');W()
    # Zurück-Taste
    ok(pg.evaluate('__fxBack()') and 'DCIM' in pg.inner_text('#title'),'Zurück -> DCIM')
    pg.evaluate('__fxBack()');W();pg.click('.it:has-text("Download")');W()
    # Neuer Ordner
    pg.click('#fab');W();pg.click('#sheet .act:has-text("Neuer Ordner")');W()
    pg.fill('#dlgI','Projekte');pg.press('#dlgI','Enter');W()
    ok(pg.locator('.it:has-text("Projekte")').count()==1,'Neuer Ordner per Enter angelegt')
    pg.click('#fab');W();pg.click('#sheet .act:has-text("Neuer Ordner")');pg.fill('#dlgI','Projekte');pg.press('#dlgI','Enter');W()
    ok('gibt es schon' in pg.inner_text('#toast'),'Doppelter Name gemeldet')
    # Umbenennen über Menü
    pg.click('.it:has-text("notiz.txt") .more');W();pg.click('#sheet .act:has-text("Umbenennen")');W()
    sel=pg.evaluate("[document.getElementById('dlgI').selectionStart,document.getElementById('dlgI').selectionEnd]")
    ok(sel==[0,5],'Umbenennen markiert nur Namen ohne Endung %s'%sel)
    pg.fill('#dlgI','memo.txt');pg.click('#dlgA .pri');W()
    ok(pg.locator('.it:has-text("memo.txt")').count()==1,'Umbenannt')
    # Editor
    pg.click('.it:has-text("memo.txt")');W()
    ok(pg.is_visible('#editor') and 'Hallo Welt' in pg.input_value('#edX'),'Textdatei öffnet im Editor')
    pg.fill('#edX','Neu geschrieben');pg.click('#edSave');W()
    ok(pg.evaluate("__mockTree['/storage/emulated/0/Download/memo.txt'].text")=='Neu geschrieben','Editor speichert')
    pg.click('#editor [data-close]');W()
    # Datei extern öffnen
    pg.click('.it:has-text("bericht.pdf")');W()
    ok(pg.evaluate('__calls.some(c=>c[0]=="open"&&c[1].endsWith("bericht.pdf"))'),'PDF wird mit externer App geöffnet')
    # Mehrfachauswahl per langem Druck
    longpress('.it:has-text("setup.apk")')
    ok(pg.is_visible('#selbar') and '1 ausgewählt' in pg.inner_text('#selCount'),'Langer Druck wählt aus')
    pg.click('.it:has-text("bericht.pdf")');W()
    ok('2 ausgewählt' in pg.inner_text('#selCount'),'Tippen erweitert Auswahl')
    pg.click('#selbar [data-a=copy]');W()
    ok(pg.is_visible('#clipbar') and '2 Elemente kopieren' in pg.inner_text('#clipT'),'Zwischenablage-Leiste')
    pg.click('.it:has-text("Projekte")');W();pg.click('#clipbar [data-a=paste]');W(300)
    ok(pg.locator('.it').count()==2 and pg.locator('.it:has-text("setup.apk")').count()==1,'Einfügen kopiert in Zielordner')
    pg.evaluate('__fxBack()');W()
    # Verschieben + Abbrechen-Schutz
    pg.click('.it:has-text("archiv.zip") .more');W();pg.click('#sheet .act:has-text("Hier entpacken")');W(300)
    ok(pg.locator('.it:has-text("archiv")').count()==2,'ZIP entpackt in Ordner')
    # Löschen mit Bestätigung
    pg.click('.it:has-text("setup.apk") .more');W();pg.click('#sheet .act:has-text("Löschen")');W()
    ok('Endgültig löschen?' in pg.inner_text('#dlgT') and 'nicht rückgängig' in pg.inner_text('#dlgB'),'Löschen fragt nach')
    pg.click('#dlgA button:has-text("Abbrechen")');W(300)
    ok(pg.locator('.it:has-text("setup.apk")').count()==1,'Abbrechen löscht nichts')
    pg.click('.it:has-text("setup.apk") .more');W();pg.click('#sheet .act:has-text("Löschen")');W();pg.click('#dlgA .pri');W(300)
    ok(pg.locator('.it:has-text("setup.apk")').count()==0,'Bestätigt -> gelöscht')
    # Teilen eines Ordners verhindert
    ok('Download' in pg.inner_text('#title'),'Nach dem Löschen bleibt der Ordner offen')
    longpress('.it:has-text("Projekte")')
    pg.click('#selbar [data-a=share]');W()
    ok('ZIP' in pg.inner_text('#toast'),'Ordner teilen -> Hinweis ZIP')
    pg.click('#selbar [data-a=props]');W(300)
    ok('Dateien' in pg.inner_text('#pSize'),'Eigenschaften: Ordnergröße berechnet (%s)'%pg.inner_text('#pSize'))
    pg.click('#dlgA .pri');W();pg.evaluate('__fxBack()');W()
    # Große Ordner: 450 Dateien seitenweise
    pg.click('#homeBtn');W();pg.click('.vol >> nth=0');W();pg.click('.it:has-text("Documents")');W()
    n1=pg.locator('.it').count();pg.mouse.wheel(0,60000);W(400);n2=pg.locator('.it').count()
    ok(n1==200 and n2>200,'Seitenweise Anzeige: %d -> %d'%(n1,n2))
    # Suche
    pg.click('#searchBtn');pg.fill('#sq','datei_44');pg.press('#sq','Enter');W(500)
    ok(pg.locator('.it').count()==11,'Suche: 11 Treffer (%d)'%pg.locator('.it').count())
    pg.evaluate('__fxBack()');W()
    ok('Documents' in pg.inner_text('#title'),'Suche beenden kehrt zurück')
    # Anpassungen
    pg.click('#menuBtn');W();pg.click('#sheet .act:has-text("Anpassungen")');W()
    pg.click('#setB [aria-label="Neon-Grün"]');W();pg.click('#setB [data-k=theme][data-v=light]');W()
    pg.check('#setB [data-sw=hidden]');W()
    acc=pg.evaluate("getComputedStyle(document.documentElement).getPropertyValue('--acc').trim()")
    ok(acc=='#3dff9a' and pg.evaluate("document.documentElement.classList.contains('light')"),'Akzent + helles Design angewandt')
    pg.screenshot(path='/tmp/fx-settings.png')
    pg.click('#setD [data-close]');W()
    pg.reload();W(300)
    st=pg.evaluate("JSON.parse(localStorage.getItem('2h4y-fx-settings'))")
    ok(st['accent']=='#3dff9a' and st['theme']=='light' and st['hidden']==True,'Anpassungen bleiben nach Neustart')
    pg.click('.vol >> nth=0');W()
    ok(pg.locator('.it:has-text(".versteckt.cfg")').count()==1,'Versteckte Dateien sichtbar')
    # Update-Dialog
    pg.click('#menuBtn');W();pg.click('#sheet .act:has-text("Update")');W(500)
    ok('v1.0.0' in pg.inner_text('#dlgB'),'Update-Dialog zeigt Version')
    pg.click('#dlgA .pri');W()
    # Berechtigung fehlt
    pg.evaluate("localStorage.clear()");pg.add_init_script('window.__access=false');pg.reload();W(200)
    ok(pg.is_visible('#perm') and not pg.is_visible('#out'),'Ohne Zugriff: Berechtigungs-Seite')
    pg.click('#permBtn');W(300)
    ok(not pg.is_visible('#perm') and pg.locator('.vol').count()==3,'Nach Erlauben: Laufwerke')
    rows=pg.evaluate("(()=>{document.querySelector('.vol').click();return 0})()");W();pg.click('.it:has-text(\"DCIM\")');W();pg.click('.seg [data-view=list]');W()
    hs=pg.evaluate("[...document.querySelectorAll('.list .it')].map(e=>e.getBoundingClientRect().height)")
    ok(hs and max(hs)<70,'Listenzeilen kompakt (max %dpx)'%(max(hs) if hs else -1))
    pg.screenshot(path='/tmp/fx-list.png')
    ok(not errs,'Keine JS-Fehler '+str(errs[:3]))
    b.close()
print('\n'.join(R));print(f'{len(R)} Prüfungen, {fails} Fehler');sys.exit(1 if fails else 0)
