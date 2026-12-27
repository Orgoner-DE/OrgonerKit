/* 2H4Y RC TANDEM — Windows Launcher
   2HARD4YOU // Mittelthueringen 777
   Serves game.html from a tiny localhost HTTP server (http origin => persistent
   localStorage save data) and opens Edge/Chrome in frameless --app mode with a
   dedicated profile (so wheels/gamepads + settings persist, low latency).
*/
#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include <shlwapi.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#pragma comment(lib,"ws2_32.lib")
#pragma comment(lib,"shlwapi.lib")

static char *g_html = NULL;
static long  g_htmlLen = 0;
static int   g_port = 0;
static SOCKET g_listen = INVALID_SOCKET;

static void loadHtml(void){
    /* 1) embedded resource (self-contained / portable exe) */
    HRSRC res=FindResourceA(NULL,MAKEINTRESOURCEA(1),RT_RCDATA);
    if(res){ HGLOBAL hg=LoadResource(NULL,res); DWORD sz=SizeofResource(NULL,res); void*pp=LockResource(hg);
        if(pp&&sz){ g_html=(char*)malloc(sz+1); memcpy(g_html,pp,sz); g_html[sz]=0; g_htmlLen=(long)sz; return; } }
    /* 2) game.html next to the exe (dev / installed-with-file) */
    char exePath[MAX_PATH]; GetModuleFileNameA(NULL,exePath,MAX_PATH);
    char dir[MAX_PATH]; strcpy(dir,exePath); PathRemoveFileSpecA(dir);
    char htmlPath[MAX_PATH]; snprintf(htmlPath,MAX_PATH,"%s\\game.html",dir);
    FILE *f=fopen(htmlPath,"rb");
    if(!f){
        const char *msg="<!doctype html><meta charset=utf-8><body style='background:#07070c;color:#ff2bd6;font-family:sans-serif;text-align:center;padding-top:20vh'><h1>2H4Y RC TANDEM</h1><p style='color:#8da2b5'>game.html nicht gefunden.</p>";
        g_htmlLen=(long)strlen(msg); g_html=(char*)malloc(g_htmlLen+1); memcpy(g_html,msg,g_htmlLen+1); return;
    }
    fseek(f,0,SEEK_END); g_htmlLen=ftell(f); fseek(f,0,SEEK_SET);
    g_html=(char*)malloc(g_htmlLen+1); fread(g_html,1,g_htmlLen,f); g_html[g_htmlLen]=0; fclose(f);
}

static DWORD WINAPI serverThread(LPVOID p){
    (void)p;
    char header[256];
    for(;;){
        SOCKET c=accept(g_listen,NULL,NULL);
        if(c==INVALID_SOCKET) continue;
        char req[2048]; int n=recv(c,req,sizeof(req)-1,0);
        if(n>0) req[n]=0; else { closesocket(c); continue; }
        /* favicon -> 204 */
        if(strstr(req,"GET /favicon")){
            const char *r="HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n";
            send(c,r,(int)strlen(r),0); closesocket(c); continue;
        }
        int hl=snprintf(header,sizeof(header),
            "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n"
            "Cache-Control: no-store\r\nContent-Length: %ld\r\nConnection: close\r\n\r\n",g_htmlLen);
        send(c,header,hl,0);
        long sent=0;
        while(sent<g_htmlLen){ int s=send(c,g_html+sent,(int)(g_htmlLen-sent),0); if(s<=0)break; sent+=s; }
        closesocket(c);
    }
    return 0;
}

static int startServer(void){
    WSADATA w; if(WSAStartup(MAKEWORD(2,2),&w)!=0) return 0;
    g_listen=socket(AF_INET,SOCK_STREAM,0); if(g_listen==INVALID_SOCKET) return 0;
    struct sockaddr_in a; memset(&a,0,sizeof(a)); a.sin_family=AF_INET;
    a.sin_addr.s_addr=inet_addr("127.0.0.1");
    int port;
    for(port=8787; port<8820; port++){
        a.sin_port=htons(port);
        if(bind(g_listen,(struct sockaddr*)&a,sizeof(a))==0){ g_port=port; break; }
    }
    if(g_port==0) return 0;
    if(listen(g_listen,8)!=0) return 0;
    CreateThread(NULL,0,serverThread,NULL,0,NULL);
    return 1;
}

static int fileExists(const char*p){ DWORD a=GetFileAttributesA(p); return (a!=INVALID_FILE_ATTRIBUTES && !(a&FILE_ATTRIBUTE_DIRECTORY)); }

static int findBrowser(char*out){
    const char*pf=getenv("ProgramFiles");
    const char*px=getenv("ProgramFiles(x86)");
    const char*la=getenv("LOCALAPPDATA");
    char p[MAX_PATH];
    /* Edge */
    if(px){ snprintf(p,MAX_PATH,"%s\\Microsoft\\Edge\\Application\\msedge.exe",px); if(fileExists(p)){strcpy(out,p);return 1;} }
    if(pf){ snprintf(p,MAX_PATH,"%s\\Microsoft\\Edge\\Application\\msedge.exe",pf); if(fileExists(p)){strcpy(out,p);return 1;} }
    /* Chrome */
    if(pf){ snprintf(p,MAX_PATH,"%s\\Google\\Chrome\\Application\\chrome.exe",pf); if(fileExists(p)){strcpy(out,p);return 1;} }
    if(px){ snprintf(p,MAX_PATH,"%s\\Google\\Chrome\\Application\\chrome.exe",px); if(fileExists(p)){strcpy(out,p);return 1;} }
    if(la){ snprintf(p,MAX_PATH,"%s\\Google\\Chrome\\Application\\chrome.exe",la); if(fileExists(p)){strcpy(out,p);return 1;} }
    /* Brave */
    if(pf){ snprintf(p,MAX_PATH,"%s\\BraveSoftware\\Brave-Browser\\Application\\brave.exe",pf); if(fileExists(p)){strcpy(out,p);return 1;} }
    return 0;
}

int WINAPI WinMain(HINSTANCE h,HINSTANCE hp,LPSTR cmd,int show){
    (void)h;(void)hp;(void)cmd;(void)show;
    loadHtml();
    if(!startServer()){
        MessageBoxA(NULL,"Konnte lokalen Server nicht starten.","2H4Y RC TANDEM",MB_ICONERROR); return 1;
    }
    char browser[MAX_PATH];
    char url[64]; snprintf(url,sizeof(url),"http://127.0.0.1:%d/",g_port);
    /* dedicated profile dir for persistent save + wheel */
    const char*la=getenv("LOCALAPPDATA"); char prof[MAX_PATH];
    snprintf(prof,MAX_PATH,"%s\\2H4Y RC TANDEM\\profile", la?la:".");

    if(findBrowser(browser)){
        char args[1024];
        snprintf(args,sizeof(args),
            "\"%s\" --app=%s --window-size=1280,800 --user-data-dir=\"%s\" "
            "--no-first-run --no-default-browser-check --disable-features=Translate,PrivacySandboxSettings4 "
            "--autoplay-policy=no-user-gesture-required",
            browser,url,prof);
        STARTUPINFOA si; PROCESS_INFORMATION pi; memset(&si,0,sizeof(si)); si.cb=sizeof(si);
        if(CreateProcessA(NULL,args,NULL,NULL,FALSE,0,NULL,NULL,&si,&pi)){
            WaitForSingleObject(pi.hProcess,INFINITE);
            CloseHandle(pi.hProcess); CloseHandle(pi.hThread);
            ExitProcess(0);
        }
    }
    /* fallback: default browser (no app mode) */
    ShellExecuteA(NULL,"open",url,NULL,NULL,SW_SHOWNORMAL);
    MessageBoxA(NULL,"2H4Y RC TANDEM laeuft im Browser.\nFenster schliessen beendet das Spiel.\n\nTipp: Mit Edge oder Chrome startet es als App-Fenster.","2H4Y RC TANDEM",MB_OK|MB_ICONINFORMATION);
    return 0;
}
