Unicode true
!include "MUI2.nsh"

!define APPNAME "SIGNAL//NOISE"
!define SAFE "SignalNoise"
!define COMPANY "2HARD4YOU // Mittelthueringen 777"
!define VERSION "1.0.0"
!define EXE "SIGNALNOISE.exe"

Name "${APPNAME}"
OutFile "../out/SignalNoise-Setup-${VERSION}.exe"
InstallDir "$LOCALAPPDATA\Programs\${SAFE}"
InstallDirRegKey HKCU "Software\${SAFE}" "InstallDir"
RequestExecutionLevel user
SetCompressor /SOLID lzma
BrandingText "${COMPANY}"

!define MUI_ICON "build\icon.ico"
!define MUI_UNICON "build\icon.ico"
!define MUI_ABORTWARNING
!define MUI_FINISHPAGE_RUN "$INSTDIR\${EXE}"
!define MUI_FINISHPAGE_RUN_TEXT "SIGNAL//NOISE jetzt starten"

!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "German"
!insertmacro MUI_LANGUAGE "English"

Section "Install"
  SetOutPath "$INSTDIR"
  File /r "dist\win-unpacked\*"
  CreateDirectory "$SMPROGRAMS\${SAFE}"
  CreateShortCut "$SMPROGRAMS\${SAFE}\SIGNAL-NOISE.lnk" "$INSTDIR\${EXE}" "" "$INSTDIR\${EXE}" 0
  CreateShortCut "$DESKTOP\SIGNAL-NOISE.lnk" "$INSTDIR\${EXE}" "" "$INSTDIR\${EXE}" 0
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  WriteRegStr HKCU "Software\${SAFE}" "InstallDir" "$INSTDIR"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SAFE}" "DisplayName" "${APPNAME}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SAFE}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SAFE}" "Publisher" "${COMPANY}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SAFE}" "DisplayIcon" "$INSTDIR\${EXE}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SAFE}" "UninstallString" "$INSTDIR\Uninstall.exe"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SAFE}" "InstallLocation" "$INSTDIR"
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SAFE}" "NoModify" 1
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SAFE}" "NoRepair" 1
SectionEnd

Section "Uninstall"
  Delete "$DESKTOP\SIGNAL-NOISE.lnk"
  Delete "$SMPROGRAMS\${SAFE}\SIGNAL-NOISE.lnk"
  RMDir "$SMPROGRAMS\${SAFE}"
  RMDir /r "$INSTDIR"
  DeleteRegKey HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\${SAFE}"
  DeleteRegKey HKCU "Software\${SAFE}"
SectionEnd
