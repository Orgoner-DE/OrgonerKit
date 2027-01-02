package de.h4y.phantomnet;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MainActivity extends Activity {

    static final String HOME = "file:///android_asset/index.html";
    static final String VERSION = "1.0.0";
    static final String UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    // Tracker/ad host suffixes blocked at request level (privacy, speed, battery).
    static final String[] BLOCK = {
        "doubleclick.net","googlesyndication.com","google-analytics.com","googletagmanager.com",
        "googletagservices.com","googleadservices.com","adservice.google.com","analytics.google.com",
        "scorecardresearch.com","adnxs.com","adsrvr.org","taboola.com","outbrain.com","criteo.com",
        "facebook.net","connect.facebook.net","graph.facebook.com","pixel.facebook.com",
        "amplitude.com","mixpanel.com","segment.io","segment.com","hotjar.com","fullstory.com",
        "branch.io","appsflyer.com","adjust.com","moatads.com","rubiconproject.com","pubmatic.com",
        "openx.net","casalemedia.com","bidswitch.net","smartadserver.com","yieldmo.com","inmobi.com"
    };
    static final String[] MEDIA_EXT = {".mp4",".webm",".m3u8",".mpd",".m4a",".mp3",".aac",".ts",".mov",".mkv",".flv",".ogg",".opus",".wav"};

    private LinearLayout tabStrip;
    private HorizontalScrollView tabScroll;
    private FrameLayout stage;
    private ProgressBar bar;
    private EditText urlBar;
    private Button bBack,bFwd,bReload,bTabs;

    private final List<WebView> tabs = new ArrayList<WebView>();
    private final List<String> tabMedia = new ArrayList<String>();
    private int cur = -1;
    private boolean incognito = false;
    private boolean blocking = true;
    private boolean desktop = false;

    private ValueCallback<Uri[]> fileCb;
    private static final int RC_FILE = 1, RC_PERM = 2;

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout rootL = new LinearLayout(this);
        rootL.setOrientation(LinearLayout.VERTICAL);
        rootL.setBackgroundColor(Color.parseColor("#05070a"));

        // ---- top toolbar ----
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(Color.parseColor("#0a0e14"));
        top.setPadding(px(6),px(8),px(6),px(8));

        bBack = navBtn("‹");
        bFwd  = navBtn("›");
        bReload = navBtn("⟳");

        urlBar = new EditText(this);
        urlBar.setSingleLine(true);
        urlBar.setHint("Suchen oder Adresse");
        urlBar.setTextColor(Color.parseColor("#e8f0f7"));
        urlBar.setHintTextColor(Color.parseColor("#64748b"));
        urlBar.setBackgroundColor(Color.parseColor("#0d1320"));
        urlBar.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        urlBar.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlBar.setTextSize(TypedValue.COMPLEX_UNIT_SP,14);
        urlBar.setPadding(px(14),px(10),px(14),px(10));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT,1f);
        ulp.leftMargin=px(4); ulp.rightMargin=px(4);
        urlBar.setLayoutParams(ulp);
        urlBar.setOnEditorActionListener(new TextView.OnEditorActionListener(){
            public boolean onEditorAction(TextView v,int a,android.view.KeyEvent e){
                if(a==EditorInfo.IME_ACTION_GO || a==EditorInfo.IME_NULL){ go(urlBar.getText().toString()); return true; }
                return false;
            }
        });

        Button bDl = navBtn("⤓");
        bDl.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ openDownloads(); }});
        bTabs = navBtn("▭");
        bTabs.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ newTab(HOME); }});
        Button bMenu = navBtn("⋮");
        bMenu.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ menu(); }});

        bBack.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ WebView w=cw(); if(w!=null&&w.canGoBack())w.goBack(); }});
        bFwd.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ WebView w=cw(); if(w!=null&&w.canGoForward())w.goForward(); }});
        bReload.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ WebView w=cw(); if(w!=null)w.reload(); }});

        top.addView(bBack); top.addView(bFwd); top.addView(bReload);
        top.addView(urlBar); top.addView(bDl); top.addView(bTabs); top.addView(bMenu);

        // ---- progress bar ----
        bar = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(3)));
        bar.setVisibility(View.GONE);

        // ---- tab strip ----
        tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setBackgroundColor(Color.parseColor("#0a0e14"));
        tabStrip = new LinearLayout(this);
        tabStrip.setOrientation(LinearLayout.HORIZONTAL);
        tabStrip.setPadding(px(4),px(2),px(4),px(2));
        tabScroll.addView(tabStrip);

        // ---- content stage ----
        stage = new FrameLayout(this);
        stage.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));

        rootL.addView(top);
        rootL.addView(bar);
        rootL.addView(tabScroll);
        rootL.addView(stage);
        setContentView(rootL);

        CookieManager.getInstance().setAcceptCookie(true);
        newTab(HOME);
        ensureStoragePerm();
    }

    private Button navBtn(String t){
        Button b=new Button(this);
        b.setText(t);
        b.setTextColor(Color.parseColor("#19e0ff"));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP,18);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setPadding(px(10),px(6),px(10),px(6));
        b.setMinWidth(px(40)); b.setMinimumWidth(px(40));
        return b;
    }
    private int px(int dp){ return (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,dp,getResources().getDisplayMetrics()); }

    // =================== tabs ===================
    private WebView cw(){ return (cur>=0 && cur<tabs.size())?tabs.get(cur):null; }

    @SuppressWarnings("all")
    private WebView makeWeb(final int index){
        final WebView w=new WebView(this);
        w.setBackgroundColor(Color.parseColor("#05070a"));
        WebSettings s=w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSupportMultipleWindows(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setGeolocationEnabled(true);
        s.setAllowFileAccess(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        if (Build.VERSION.SDK_INT>=21) s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUserAgentString(desktop?UA_DESKTOP:null);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        w.addJavascriptInterface(new Bridge(), "Phantom");

        w.setWebViewClient(new WebViewClient(){
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap f){
                if(v==cw()){ urlBar.setText(url.startsWith("file:///android_asset")?"":url); bar.setVisibility(View.VISIBLE); }
            }
            @Override public void onPageFinished(WebView v,String url){
                if(v==cw()){ bar.setVisibility(View.GONE); refreshNav(); }
                syncTabTitle(v);
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req){
                String u=req.getUrl()!=null?req.getUrl().toString():"";
                sniffMedia(index,u);
                if(blocking && isBlocked(u)) return new WebResourceResponse("text/plain","utf-8",new ByteArrayInputStream(new byte[0]));
                return null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, String u){
                if(u!=null && (u.startsWith("intent:")||u.startsWith("tel:")||u.startsWith("mailto:")
                   ||u.startsWith("market:")||u.startsWith("whatsapp:")||u.startsWith("sms:"))){
                    try{ startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(u))); }catch(Throwable t){}
                    return true;
                }
                return false;
            }
        });

        w.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView v,int p){ if(v==cw()){ bar.setProgress(p); if(p>=100) bar.setVisibility(View.GONE);} }
            @Override public void onReceivedTitle(WebView v,String t){ syncTabTitle(v); }
            @Override public void onGeolocationPermissionsShowPrompt(String o, GeolocationPermissions.Callback cb){ cb.invoke(o,true,false); }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p){
                fileCb=cb;
                try{
                    Intent i=p.createIntent();
                    startActivityForResult(Intent.createChooser(i,"Datei wählen"),RC_FILE);
                }catch(Throwable t){ fileCb=null; return false; }
                return true;
            }
        });

        w.setDownloadListener(new DownloadListener(){
            public void onDownloadStart(String url,String ua,String cd,String mime,long len){ enqueue(url,cd,mime); }
        });

        w.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
        return w;
    }

    private void newTab(String url){
        if(tabs.size()>=12){ Toast.makeText(this,"Max. 12 Tabs",Toast.LENGTH_SHORT).show(); return; }
        final int idx=tabs.size();
        WebView w=makeWeb(idx);
        tabs.add(w); tabMedia.add(null);
        w.loadUrl(url);
        addTabChip(idx);
        selectTab(idx);
    }

    private void addTabChip(final int idx){
        final TextView chip=new TextView(this);
        chip.setText("Neuer Tab");
        chip.setTextColor(Color.parseColor("#7d8aa0"));
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP,12);
        chip.setPadding(px(12),px(6),px(12),px(6));
        chip.setMaxWidth(px(150)); chip.setSingleLine(true);
        chip.setTag(idx);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin=px(4);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ int i=(Integer)v.getTag(); selectTab(i); }});
        chip.setOnLongClickListener(new View.OnLongClickListener(){ public boolean onLongClick(View v){ closeTab((Integer)v.getTag()); return true; }});
        tabStrip.addView(chip);
    }

    private void selectTab(int idx){
        if(idx<0||idx>=tabs.size())return;
        cur=idx;
        stage.removeAllViews();
        stage.addView(tabs.get(idx));
        for(int i=0;i<tabStrip.getChildCount();i++){
            TextView c=(TextView)tabStrip.getChildAt(i);
            boolean on=((Integer)c.getTag())==idx;
            c.setTextColor(on?Color.parseColor("#19e0ff"):Color.parseColor("#7d8aa0"));
            c.setBackgroundColor(on?Color.parseColor("#141c2b"):Color.TRANSPARENT);
        }
        WebView w=cw();
        if(w!=null){ String u=w.getUrl(); urlBar.setText(u==null||u.startsWith("file:///android_asset")?"":u); }
        refreshNav();
    }

    private void closeTab(int idx){
        if(tabs.size()<=1){ tabs.get(0).loadUrl(HOME); return; }
        if(idx<0||idx>=tabs.size())return;
        WebView w=tabs.remove(idx); tabMedia.remove(idx);
        try{ w.destroy(); }catch(Throwable t){}
        tabStrip.removeAllViews();
        for(int i=0;i<tabs.size();i++) addTabChip(i);
        selectTab(Math.max(0,Math.min(idx,tabs.size()-1)));
    }

    private void syncTabTitle(WebView v){
        int i=tabs.indexOf(v);
        if(i<0||i>=tabStrip.getChildCount())return;
        String t=v.getTitle();
        if(t==null||t.length()==0||t.startsWith("file://")) t="Neuer Tab";
        ((TextView)tabStrip.getChildAt(i)).setText(t);
    }

    private void refreshNav(){
        WebView w=cw();
        bBack.setAlpha(w!=null&&w.canGoBack()?1f:.35f);
        bFwd.setAlpha(w!=null&&w.canGoForward()?1f:.35f);
    }

    // =================== navigation ===================
    private void go(String raw){
        String t=normalize(raw);
        WebView w=cw(); if(w!=null&&t!=null){ w.loadUrl(t); hideKb(); }
    }
    private String normalize(String s){
        if(s==null)return null; s=s.trim(); if(s.length()==0)return null;
        if(s.startsWith("http://")||s.startsWith("https://")||s.startsWith("file:")||s.startsWith("about:")) return s;
        boolean looksUrl = s.matches("^[^\\s]+\\.[^\\s]{2,}(/.*)?$") && !s.contains(" ");
        if(looksUrl) return "https://"+s;
        String eng=getSharedPreferences("pn",MODE_PRIVATE).getString("engine","ddg");
        String base="https://duckduckgo.com/?q=";
        if("google".equals(eng)) base="https://www.google.com/search?q=";
        else if("brave".equals(eng)) base="https://search.brave.com/search?q=";
        else if("startpage".equals(eng)) base="https://www.startpage.com/sp/search?query=";
        return base+Uri.encode(s);
    }
    private void hideKb(){
        try{ InputMethodManager im=(InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
             im.hideSoftInputFromWindow(urlBar.getWindowToken(),0); urlBar.clearFocus(); }catch(Throwable t){}
    }

    // =================== blocking + media ===================
    private boolean isBlocked(String url){
        if(url==null)return false;
        try{
            Uri u=Uri.parse(url); String h=u.getHost(); if(h==null)return false; h=h.toLowerCase();
            for(String b:BLOCK){ if(h.equals(b)||h.endsWith("."+b)) return true; }
        }catch(Throwable t){}
        return false;
    }
    private void sniffMedia(int idx,String url){
        if(url==null||idx<0||idx>=tabMedia.size())return;
        String low=url.toLowerCase();
        for(String e:MEDIA_EXT){
            if(low.contains(e)){ tabMedia.set(idx,url); return; }
        }
    }

    // =================== downloads ===================
    private void enqueue(String url,String contentDisp,String mime){
        if(!ensureStoragePerm()){ Toast.makeText(this,"Speicher-Freigabe nötig",Toast.LENGTH_SHORT).show(); return; }
        try{
            String name=URLUtil.guessFileName(url,contentDisp,mime);
            DownloadManager.Request r=new DownloadManager.Request(Uri.parse(url));
            r.setTitle(name);
            r.setDescription("PhantomNet Download");
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,name);
            r.setAllowedOverRoaming(true);
            try{ r.allowScanningByMediaScanner(); }catch(Throwable t){}
            DownloadManager dm=(DownloadManager)getSystemService(DOWNLOAD_SERVICE);
            dm.enqueue(r);
            Toast.makeText(this,"⤓ "+name,Toast.LENGTH_SHORT).show();
        }catch(Throwable t){ Toast.makeText(this,"Download-Fehler: "+t.getMessage(),Toast.LENGTH_LONG).show(); }
    }
    private void grab(String hint){
        String target=null;
        if(cur>=0&&cur<tabMedia.size()) target=tabMedia.get(cur);
        if(target==null) target=hint;
        if(target==null){ Toast.makeText(this,"Kein Medien-Stream erkannt – Seite erst abspielen.",Toast.LENGTH_LONG).show(); return; }
        enqueue(target,null,null);
    }
    private void openDownloads(){
        try{ startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)); }
        catch(Throwable t){ Toast.makeText(this,"Keine Download-App",Toast.LENGTH_SHORT).show(); }
    }

    // =================== menu ===================
    private void menu(){
        final String[] items={
            incognito?"● Inkognito: AN":"○ Inkognito: aus",
            blocking?"● Tracker-Block: AN":"○ Tracker-Block: aus",
            desktop?"● Desktop-Seite: AN":"○ Desktop-Seite: aus",
            "Neuer Tab","Tab schließen","Downloads öffnen","Nach Update suchen","Über PhantomNet"
        };
        new AlertDialog.Builder(this).setTitle("PhantomNet").setItems(items,new android.content.DialogInterface.OnClickListener(){
            public void onClick(android.content.DialogInterface d,int i){
                switch(i){
                    case 0: setIncognito(!incognito); break;
                    case 1: blocking=!blocking; toast(blocking?"Tracker-Block AN":"Tracker-Block aus"); WebView w0=cw(); if(w0!=null)w0.reload(); break;
                    case 2: desktop=!desktop; WebView w=cw(); if(w!=null){ w.getSettings().setUserAgentString(desktop?UA_DESKTOP:null); w.reload(); } toast(desktop?"Desktop-Seite":"Mobil-Seite"); break;
                    case 3: newTab(HOME); break;
                    case 4: closeTab(cur); break;
                    case 5: openDownloads(); break;
                    case 6: checkUpdate(); break;
                    case 7: about(); break;
                }
            }
        }).show();
    }
    private void setIncognito(boolean on){
        incognito=on;
        CookieManager cm=CookieManager.getInstance();
        if(on){ cm.removeAllCookie(); }
        cm.setAcceptCookie(!on);
        WebView w=cw();
        if(w!=null){ w.getSettings().setCacheMode(on?WebSettings.LOAD_NO_CACHE:WebSettings.LOAD_DEFAULT); }
        toast(on?"Inkognito AN – keine Cookies/Cache":"Inkognito aus");
    }
    private void checkUpdate(){
        toast("Suche nach Update …");
        new Thread(new Runnable(){ public void run(){
            String neu=null,url=null,fehler=null;
            try{
                java.net.HttpURLConnection c=(java.net.HttpURLConnection)new java.net.URL("https://api.github.com/repos/Orgoner-DE/OrgonerKit/releases/tags/phantomnet-latest").openConnection();
                c.setConnectTimeout(10000); c.setReadTimeout(15000); c.setRequestProperty("User-Agent","PhantomNet");
                if(c.getResponseCode()!=200) throw new java.io.IOException("GitHub antwortet mit "+c.getResponseCode());
                org.json.JSONObject j=new org.json.JSONObject(new java.util.Scanner(c.getInputStream(),"UTF-8").useDelimiter("\\A").next());
                java.util.regex.Matcher m=java.util.regex.Pattern.compile("\\d+\\.\\d+\\.\\d+").matcher(j.optString("name"));
                if(m.find()) neu=m.group();
                org.json.JSONArray a=j.getJSONArray("assets");
                for(int i=0;i<a.length();i++) if(a.getJSONObject(i).getString("name").endsWith(".apk")) url=a.getJSONObject(i).getString("browser_download_url");
            }catch(Throwable t){ fehler=t.getMessage(); }
            final String v=neu,u=url,f=fehler;
            runOnUiThread(new Runnable(){ public void run(){
                if(isFinishing()) return;
                if(v==null||u==null){ toast("Update-Suche ging nicht"+(f==null?"":": "+f)); return; }
                if(rang(v)<=rang(VERSION)){ toast("Du hast die neueste Version (v"+VERSION+")"); return; }
                new AlertDialog.Builder(MainActivity.this).setTitle("Version "+v+" ist da")
                  .setMessage("Installiert ist v"+VERSION+". Nach dem Laden die Benachrichtigung antippen. Einstellungen bleiben erhalten.")
                  .setPositiveButton("Herunterladen",new android.content.DialogInterface.OnClickListener(){ public void onClick(android.content.DialogInterface d,int w){ enqueue(u,null,"application/vnd.android.package-archive"); } })
                  .setNegativeButton("Später",null).show();
            }});
        }}).start();
    }
    private static long rang(String v){
        long r=0; for(String t:v.split("\\.")) r=r*1000+Long.parseLong(t); return r;
    }
    private void about(){
        new AlertDialog.Builder(this)
          .setTitle("PhantomNet v"+VERSION)
          .setMessage("2HARD4YOU // Mittelthüringen 777\nStealth Browser 2027\n\nTracker-/Werbe-Block · Inkognito · integrierter Download-Manager mit Medien-Grabber.\n\nKein Tracking. Alles lokal.")
          .setPositiveButton("OK",null).show();
    }
    private void toast(String s){ Toast.makeText(this,s,Toast.LENGTH_SHORT).show(); }

    // =================== permissions / file chooser ===================
    private boolean ensureStoragePerm(){
        if(Build.VERSION.SDK_INT<23) return true;
        if(Build.VERSION.SDK_INT>=29) return true; // scoped / legacy public dir OK with targetSdk 23
        if(checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)==PackageManager.PERMISSION_GRANTED) return true;
        requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},RC_PERM);
        return false;
    }

    @Override protected void onActivityResult(int rc,int res,Intent data){
        super.onActivityResult(rc,res,data);
        if(rc==RC_FILE){
            if(fileCb==null)return;
            Uri[] out=null;
            if(res==RESULT_OK && data!=null){
                if(data.getDataString()!=null) out=new Uri[]{Uri.parse(data.getDataString())};
                else if(data.getClipData()!=null){
                    int n=data.getClipData().getItemCount(); out=new Uri[n];
                    for(int i=0;i<n;i++) out[i]=data.getClipData().getItemAt(i).getUri();
                }
            }
            fileCb.onReceiveValue(out); fileCb=null;
        }
    }

    @Override public void onBackPressed(){
        WebView w=cw();
        if(w!=null && w.canGoBack()){ w.goBack(); return; }
        if(tabs.size()>1){ closeTab(cur); return; }
        super.onBackPressed();
    }

    @Override protected void onDestroy(){
        for(WebView w:tabs){ try{ w.destroy(); }catch(Throwable t){} }
        super.onDestroy();
    }

    // =================== JS bridge (home page) ===================
    public class Bridge {
        @JavascriptInterface public void navigate(final String url){
            runOnUiThread(new Runnable(){ public void run(){ WebView w=cw(); if(w!=null&&url!=null) w.loadUrl(normalize(url)); }});
        }
        @JavascriptInterface public void download(final String url){
            runOnUiThread(new Runnable(){ public void run(){ enqueue(url,null,null); }});
        }
        @JavascriptInterface public void grabMedia(final String url){
            runOnUiThread(new Runnable(){ public void run(){ grab(url); }});
        }
        @JavascriptInterface public String version(){ return VERSION; }
    }
}
