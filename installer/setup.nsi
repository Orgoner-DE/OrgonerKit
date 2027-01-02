; 2H4Y // AUTO-INSTALL - Installer (NSIS)  -  2HARD4YOU // MITTELTHUERINGEN 777
Unicode true
!ifndef VERSION
  !define VERSION "1.0.0"
!endif
!define APP "2H4Y AutoInstall"
!define KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\2H4Y-AutoInstall"
!include "MUI2.nsh"
!include "FileFunc.nsh"

Name "${APP} ${VERSION}"
OutFile "..\out\2H4Y-AutoInstall-${VERSION}-Setup.exe"
InstallDir "$PROGRAMFILES64\2H4Y AutoInstall"
RequestExecutionLevel admin
SetCompressor /SOLID lzma
VIProductVersion "${VERSION}.0"
VIAddVersionKey "ProductName" "${APP}"
VIAddVersionKey "CompanyName" "2h4ycompany"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "FileDescription" "${APP} Setup"
VIAddVersionKey "LegalCopyright" "Hergestellt von 2h4ycompany - alle Rechte vorbehalten"

!define MUI_ICON "..\app\app.ico"
!define MUI_UNICON "..\app\app.ico"
!define MUI_FINISHPAGE_RUN "$INSTDIR\AutoInstall.exe"
!define MUI_FINISHPAGE_RUN_TEXT "2H4Y AutoInstall jetzt starten"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "German"

Section "Programm"
  SetRegView 64
  SetShellVarContext all
  SetOutPath "$INSTDIR"
  ; laufendes Programm beenden (Update)
  nsExec::Exec 'taskkill /F /IM AutoInstall.exe'
  File "..\build\AutoInstall.exe"
  File "..\engine\AutoInstall.ps1"
  File "..\engine\2H4Y-Dev.ps1"
  File "..\app\app.ico"
  File "..\LIESMICH.txt"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateDirectory "$SMPROGRAMS\2H4Y"
  CreateShortcut "$SMPROGRAMS\2H4Y\2H4Y AutoInstall.lnk" "$INSTDIR\AutoInstall.exe" "" "$INSTDIR\app.ico"
  CreateShortcut "$DESKTOP\2H4Y AutoInstall.lnk" "$INSTDIR\AutoInstall.exe" "" "$INSTDIR\app.ico"
  WriteRegStr HKLM "${KEY}" "DisplayName" "${APP}"
  WriteRegStr HKLM "${KEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKLM "${KEY}" "Publisher" "2HARD4YOU // Mittelthueringen 777"
  WriteRegStr HKLM "${KEY}" "DisplayIcon" "$INSTDIR\app.ico"
  WriteRegStr HKLM "${KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKLM "${KEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegStr HKLM "${KEY}" "QuietUninstallString" '"$INSTDIR\Uninstall.exe" /S'
  WriteRegDWORD HKLM "${KEY}" "NoModify" 1
  WriteRegDWORD HKLM "${KEY}" "NoRepair" 1
  ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
  WriteRegDWORD HKLM "${KEY}" "EstimatedSize" $0
  ; nach stillem Update (/S /RUN) das Programm wieder starten
  ${GetParameters} $R0
  ${GetOptions} $R0 "/RUN" $R1
  IfErrors +2 0
    Exec '"$INSTDIR\AutoInstall.exe"'
SectionEnd

Section "Uninstall"
  SetRegView 64
  SetShellVarContext all
  nsExec::Exec 'taskkill /F /IM AutoInstall.exe'
  Delete "$INSTDIR\AutoInstall.exe"
  Delete "$INSTDIR\AutoInstall.ps1"
  Delete "$INSTDIR\2H4Y-Dev.ps1"
  Delete "$INSTDIR\app.ico"
  Delete "$INSTDIR\LIESMICH.txt"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  Delete "$SMPROGRAMS\2H4Y\2H4Y AutoInstall.lnk"
  RMDir "$SMPROGRAMS\2H4Y"
  Delete "$DESKTOP\2H4Y AutoInstall.lnk"
  DeleteRegKey HKLM "${KEY}"
SectionEnd
