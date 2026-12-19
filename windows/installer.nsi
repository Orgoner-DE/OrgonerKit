; 2H4Y Sample Live 10 – Windows-Setup (ohne Adminrechte)
Unicode true
!define APP "2H4Y Sample Live 10"
!ifndef VER
  !define VER "1.3.0"
!endif
!define KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\2H4YSampleLive10"
Name "${APP} ${VER}"
OutFile "out\SampleLive10-Setup-${VER}.exe"
InstallDir "$LOCALAPPDATA\2H4Y\SampleLive10"
RequestExecutionLevel user
SetCompressor /SOLID lzma
Icon "..\art\icon.ico"
UninstallIcon "..\art\icon.ico"
VIProductVersion "${VER}.0"
VIAddVersionKey "ProductName" "${APP}"
VIAddVersionKey "FileVersion" "${VER}"
VIAddVersionKey "CompanyName" "2HARD4YOU // Mittelthueringen 777"
VIAddVersionKey "FileDescription" "${APP} Setup"
VIAddVersionKey "LegalCopyright" "2HARD4YOU"

!include "MUI2.nsh"
!define MUI_ICON "..\art\icon.ico"
!define MUI_UNICON "..\art\icon.ico"
!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_TEXT "${APP} jetzt starten"
!define MUI_FINISHPAGE_RUN_FUNCTION StartApp
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "German"

Var Browser

; Chromium-Browser mit Web-MIDI suchen: Edge, sonst Chrome
Function FindBrowser
  StrCpy $Browser ""
  ReadRegStr $0 HKLM "SOFTWARE\Microsoft\Windows\CurrentVersion\App Paths\msedge.exe" ""
  StrCmp $0 "" 0 found
  ReadRegStr $0 HKCU "SOFTWARE\Microsoft\Windows\CurrentVersion\App Paths\msedge.exe" ""
  StrCmp $0 "" 0 found
  ReadRegStr $0 HKLM "SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\App Paths\msedge.exe" ""
  StrCmp $0 "" 0 found
  IfFileExists "$PROGRAMFILES32\Microsoft\Edge\Application\msedge.exe" 0 +3
    StrCpy $0 "$PROGRAMFILES32\Microsoft\Edge\Application\msedge.exe"
    Goto found
  IfFileExists "$PROGRAMFILES64\Microsoft\Edge\Application\msedge.exe" 0 +3
    StrCpy $0 "$PROGRAMFILES64\Microsoft\Edge\Application\msedge.exe"
    Goto found
  ReadRegStr $0 HKLM "SOFTWARE\Microsoft\Windows\CurrentVersion\App Paths\chrome.exe" ""
  StrCmp $0 "" 0 found
  ReadRegStr $0 HKCU "SOFTWARE\Microsoft\Windows\CurrentVersion\App Paths\chrome.exe" ""
  StrCmp $0 "" 0 found
  Return
  found:
  IfFileExists "$0" 0 +2
    StrCpy $Browser "$0"
FunctionEnd

Function StartApp
  Exec '"$INSTDIR\SampleLive10.cmd"'
FunctionEnd

Section "Installieren"
  SetOutPath "$INSTDIR"
  File "..\web\index.html"
  File "..\web\version.json"
  File "..\art\icon.ico"

  ; fehlende Laufzeit automatisch nachladen (winget, ist ab Windows 10 1809 dabei)
  Call FindBrowser
  StrCmp $Browser "" 0 browser_ok
    DetailPrint "Kein Edge/Chrome gefunden – lade Microsoft Edge über winget ..."
    nsExec::ExecToLog 'winget install -e --id Microsoft.Edge --silent --accept-package-agreements --accept-source-agreements'
    Pop $1
    Call FindBrowser
    StrCmp $Browser "" 0 browser_ok
      MessageBox MB_ICONEXCLAMATION "Microsoft Edge oder Google Chrome wird benötigt und konnte nicht automatisch installiert werden.$\r$\nBitte installiere Edge von microsoft.com/edge und starte das Setup erneut."
      Abort
  browser_ok:
  DetailPrint "Browser: $Browser"

  ; Starter: eigenes App-Fenster, eigenes Profil (Einstellungen bleiben bei Updates erhalten)
  FileOpen $2 "$INSTDIR\SampleLive10.cmd" w
  FileWrite $2 '@echo off$\r$\n'
  FileWrite $2 'start "" "$Browser" --app="file:///%~dp0index.html" --user-data-dir="%~dp0profil" --no-first-run --no-default-browser-check --disable-extensions --autoplay-policy=no-user-gesture-required --window-size=1280,860$\r$\n'
  FileClose $2

  CreateDirectory "$SMPROGRAMS\2H4Y"
  CreateShortCut "$SMPROGRAMS\2H4Y\${APP}.lnk" "$INSTDIR\SampleLive10.cmd" "" "$INSTDIR\icon.ico" 0 SW_SHOWMINIMIZED
  CreateShortCut "$DESKTOP\${APP}.lnk" "$INSTDIR\SampleLive10.cmd" "" "$INSTDIR\icon.ico" 0 SW_SHOWMINIMIZED

  WriteUninstaller "$INSTDIR\Deinstallieren.exe"
  WriteRegStr HKCU "${KEY}" "DisplayName" "${APP}"
  WriteRegStr HKCU "${KEY}" "DisplayVersion" "${VER}"
  WriteRegStr HKCU "${KEY}" "Publisher" "2HARD4YOU"
  WriteRegStr HKCU "${KEY}" "DisplayIcon" "$INSTDIR\icon.ico"
  WriteRegStr HKCU "${KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${KEY}" "UninstallString" '"$INSTDIR\Deinstallieren.exe"'
  WriteRegDWORD HKCU "${KEY}" "NoModify" 1
  WriteRegDWORD HKCU "${KEY}" "NoRepair" 1
SectionEnd

Section "Uninstall"
  Delete "$SMPROGRAMS\2H4Y\${APP}.lnk"
  RMDir "$SMPROGRAMS\2H4Y"
  Delete "$DESKTOP\${APP}.lnk"
  Delete "$INSTDIR\index.html"
  Delete "$INSTDIR\version.json"
  Delete "$INSTDIR\icon.ico"
  Delete "$INSTDIR\SampleLive10.cmd"
  Delete "$INSTDIR\Deinstallieren.exe"
  MessageBox MB_YESNO "Auch gespeicherte Pattern und Einstellungen löschen?" IDNO keep
    RMDir /r "$INSTDIR\profil"
  keep:
  RMDir "$INSTDIR"
  DeleteRegKey HKCU "${KEY}"
SectionEnd
