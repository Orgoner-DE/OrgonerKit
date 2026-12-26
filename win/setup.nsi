; 2H4Y RC TANDEM - Windows Setup
; 2HARD4YOU // Mittelthueringen 777
Unicode true
!include "MUI2.nsh"

!define APPNAME "2H4Y RC TANDEM"
!define COMPANY "2HARD4YOU // Mittelthueringen 777"
!define VERSION "8.0.0"
!define SLUG "2H4Y RC TANDEM"

Name "${APPNAME}"
OutFile "..\out\2H4Y-RC-TANDEM-Setup.exe"
RequestExecutionLevel user
InstallDir "$LOCALAPPDATA\${SLUG}"
InstallDirRegKey HKCU "Software\${SLUG}" "InstallDir"
SetCompressor /SOLID lzma
BrandingText "${COMPANY}"

!define MUI_ICON "icon.ico"
!define MUI_UNICON "icon.ico"
!define MUI_ABORTWARNING

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!define MUI_FINISHPAGE_RUN "$INSTDIR\TandemLauncher.exe"
!define MUI_FINISHPAGE_RUN_TEXT "2H4Y RC TANDEM jetzt starten"
!insertmacro MUI_PAGE_FINISH

!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES

!insertmacro MUI_LANGUAGE "German"

Section "Install"
  SetOutPath "$INSTDIR"
  File "TandemLauncher.exe"
  File "game.html"
  File "icon.ico"
  WriteUninstaller "$INSTDIR\Uninstall.exe"

  ; Shortcuts
  CreateShortCut "$DESKTOP\${APPNAME}.lnk" "$INSTDIR\TandemLauncher.exe" "" "$INSTDIR\icon.ico" 0
  CreateDirectory "$SMPROGRAMS\${APPNAME}"
  CreateShortCut "$SMPROGRAMS\${APPNAME}\${APPNAME}.lnk" "$INSTDIR\TandemLauncher.exe" "" "$INSTDIR\icon.ico" 0
  CreateShortCut "$SMPROGRAMS\${APPNAME}\Deinstallieren.lnk" "$INSTDIR\Uninstall.exe"

  ; Registry (version + uninstall entry)
  WriteRegStr HKCU "Software\${SLUG}" "InstallDir" "$INSTDIR"
  WriteRegStr HKCU "Software\${SLUG}" "Version" "${VERSION}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SLUG}" "DisplayName" "${APPNAME}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SLUG}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SLUG}" "Publisher" "${COMPANY}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SLUG}" "DisplayIcon" "$INSTDIR\icon.ico"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SLUG}" "UninstallString" "$INSTDIR\Uninstall.exe"
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SLUG}" "NoModify" 1
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SLUG}" "NoRepair" 1
SectionEnd

Section "Uninstall"
  Delete "$INSTDIR\TandemLauncher.exe"
  Delete "$INSTDIR\game.html"
  Delete "$INSTDIR\icon.ico"
  Delete "$INSTDIR\Uninstall.exe"
  ; keep profile (save data) unless user removes dir manually
  RMDir "$INSTDIR"
  Delete "$DESKTOP\${APPNAME}.lnk"
  Delete "$SMPROGRAMS\${APPNAME}\${APPNAME}.lnk"
  Delete "$SMPROGRAMS\${APPNAME}\Deinstallieren.lnk"
  RMDir "$SMPROGRAMS\${APPNAME}"
  DeleteRegKey HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SLUG}"
  DeleteRegKey HKCU "Software\${SLUG}"
SectionEnd
