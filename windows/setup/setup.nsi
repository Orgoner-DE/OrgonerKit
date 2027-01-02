Unicode true
SetCompressor /SOLID lzma
!ifndef VERSION
  !define VERSION "1.0.0"
!endif
!define APP "2H4Y Blauzahn"
!define UN "Software\Microsoft\Windows\CurrentVersion\Uninstall\2H4Y Blauzahn"
!include MUI2.nsh
!include x64.nsh
!include FileFunc.nsh
!include LogicLib.nsh
!include WinVer.nsh
Name "${APP}"
OutFile "..\2H4Y-Blauzahn-Setup-${VERSION}.exe"
InstallDir "$LOCALAPPDATA\Programs\2H4Y Blauzahn"
InstallDirRegKey HKCU "Software\2H4Y Blauzahn" "Dir"
RequestExecutionLevel user
ManifestDPIAware true
BrandingText "2HARD4YOU // Mittelthüringen 777"
VIProductVersion "${VERSION}.0"
VIAddVersionKey /LANG=1031 "ProductName" "${APP}"
VIAddVersionKey /LANG=1031 "CompanyName" "2h4ycompany"
VIAddVersionKey /LANG=1031 "FileDescription" "${APP} Setup"
VIAddVersionKey /LANG=1031 "FileVersion" "${VERSION}"
VIAddVersionKey /LANG=1031 "ProductVersion" "${VERSION}"
VIAddVersionKey /LANG=1031 "LegalCopyright" "© 2027 2h4ycompany"
!define MUI_ICON "..\res\app.ico"
!define MUI_UNICON "..\res\app.ico"
!define MUI_ABORTWARNING
!define MUI_FINISHPAGE_RUN "$INSTDIR\Blauzahn.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Blauzahn jetzt starten"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_COMPONENTS
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "German"
Var Upd

!macro WaitClosed un
Function ${un}WaitClosed
  ; Datei beschreibbar = Programm ist zu
  StrCpy $1 0
  again:
  IfFileExists "$INSTDIR\Blauzahn.exe" 0 done
  ClearErrors
  FileOpen $0 "$INSTDIR\Blauzahn.exe" a
  IfErrors locked
  FileClose $0
  Goto done
  locked:
  IntOp $1 $1 + 1
  Sleep 500
  ${If} $1 < 20
    Goto again
  ${EndIf}
  MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "Blauzahn läuft noch. Bitte das Programm beenden und dann auf Wiederholen klicken." /SD IDCANCEL IDRETRY retry
  SetErrorLevel 5
  Quit
  retry:
  StrCpy $1 18
  Goto again
  done:
FunctionEnd
!macroend
!insertmacro WaitClosed ""
!insertmacro WaitClosed "un."

Function .onInit
  ${GetParameters} $0
  ClearErrors
  ${GetOptions} $0 "/UPDATE" $1
  ${IfNot} ${Errors}
    StrCpy $Upd 1
  ${EndIf}
  ${IfNot} ${RunningX64}
    MessageBox MB_ICONSTOP "Blauzahn braucht Windows 10 oder 11 mit 64 Bit." /SD IDOK
    Abort
  ${EndIf}
  ${IfNot} ${AtLeastWin10}
    MessageBox MB_ICONSTOP "Blauzahn braucht Windows 10 oder 11." /SD IDOK
    Abort
  ${EndIf}
  ReadRegDWORD $0 HKLM "SOFTWARE\Microsoft\NET Framework Setup\NDP\v4\Full" "Release"
  ${If} $0 < 528040
    MessageBox MB_ICONSTOP "Es fehlt .NET Framework 4.8 oder neuer. Bitte Windows Update ausführen und das Setup erneut starten." /SD IDOK
    Abort
  ${EndIf}
FunctionEnd

Section "Blauzahn (erforderlich)" SecMain
  SectionIn RO
  Call WaitClosed
  SetOutPath "$INSTDIR"
  File /r "..\out\*.*"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateShortCut "$SMPROGRAMS\2H4Y Blauzahn.lnk" "$INSTDIR\Blauzahn.exe"
  WriteRegStr HKCU "Software\2H4Y Blauzahn" "Dir" "$INSTDIR"
  WriteRegStr HKCU "${UN}" "DisplayName" "${APP}"
  WriteRegStr HKCU "${UN}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${UN}" "Publisher" "2h4ycompany"
  WriteRegStr HKCU "${UN}" "DisplayIcon" "$INSTDIR\Blauzahn.exe"
  WriteRegStr HKCU "${UN}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${UN}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegStr HKCU "${UN}" "QuietUninstallString" '"$INSTDIR\Uninstall.exe" /S'
  WriteRegDWORD HKCU "${UN}" "NoModify" 1
  WriteRegDWORD HKCU "${UN}" "NoRepair" 1
  ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
  WriteRegDWORD HKCU "${UN}" "EstimatedSize" $0

  ${If} $Upd != 1
    ReadRegStr $0 HKLM "SOFTWARE\WOW6432Node\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}" "pv"
    ${If} $0 == ""
    ${OrIf} $0 == "0.0.0.0"
      ReadRegStr $0 HKCU "Software\Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}" "pv"
    ${EndIf}
    ${If} $0 == ""
    ${OrIf} $0 == "0.0.0.0"
      DetailPrint "Lade fehlende Microsoft-Komponente WebView2 ..."
      InitPluginsDir
      File "/oname=$PLUGINSDIR\webview2.ps1" "webview2.ps1"
      nsExec::Exec 'powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$PLUGINSDIR\webview2.ps1"'
      Pop $0
      ${If} $0 != 0
        MessageBox MB_ICONINFORMATION "Die Microsoft-Komponente WebView2 konnte nicht automatisch geladen werden. Blauzahn bietet beim ersten Start den Download an." /SD IDOK
      ${EndIf}
    ${EndIf}
  ${EndIf}
SectionEnd

Section "Verknüpfung auf dem Desktop" SecDesk
  ${If} $Upd != 1
    CreateShortCut "$DESKTOP\2H4Y Blauzahn.lnk" "$INSTDIR\Blauzahn.exe"
  ${EndIf}
SectionEnd

Function .onInstSuccess
  ${If} $Upd == 1
    Exec '"$INSTDIR\Blauzahn.exe"'
  ${EndIf}
FunctionEnd

Section "Uninstall"
  Call un.WaitClosed
  !include "files.nsh" ; vom Build erzeugt: genau die installierten Dateien
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  Delete "$SMPROGRAMS\2H4Y Blauzahn.lnk"
  Delete "$DESKTOP\2H4Y Blauzahn.lnk"
  RMDir /r "$LOCALAPPDATA\2H4Y Blauzahn\Update"
  MessageBox MB_YESNO|MB_ICONQUESTION|MB_DEFBUTTON2 "Auch Einstellungen und eigene Gerätenamen löschen?" /SD IDNO IDNO keep
  RMDir /r "$LOCALAPPDATA\2H4Y Blauzahn\WebView2"
  RMDir "$LOCALAPPDATA\2H4Y Blauzahn"
  keep:
  DeleteRegKey HKCU "${UN}"
  DeleteRegKey HKCU "Software\2H4Y Blauzahn"
SectionEnd
