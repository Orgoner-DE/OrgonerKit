Unicode true
!include MUI2.nsh
!include LogicLib.nsh
!include FileFunc.nsh
!include x64.nsh
!include WinVer.nsh
Name "DeskBlick"
OutFile "${OUT}"
InstallDir "$LOCALAPPDATA\Programs\DeskBlick"
InstallDirRegKey HKCU "Software\DeskBlick" "Dir"
RequestExecutionLevel user
SetCompressor /SOLID lzma
SetCompressorDictSize 32
BrandingText "DeskBlick ${VERSION}  |  2HARD4YOU // Mittelthüringen 777"
VIProductVersion "${VERSION}.0"
VIAddVersionKey "ProductName" "DeskBlick"
VIAddVersionKey "FileDescription" "DeskBlick Setup"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "ProductVersion" "${VERSION}"
VIAddVersionKey "CompanyName" "2HARD4YOU // Mittelthueringen 777"
VIAddVersionKey "LegalCopyright" "2HARD4YOU"
!define MUI_ICON "${ICON}"
!define MUI_UNICON "${ICON}"
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TITLE "DeskBlick ${VERSION}"
!define MUI_WELCOMEPAGE_TEXT "Zeigt, was auf dem HP Mini los ist: auf seinem HDMI-Bildschirm, am zweiten PC oder am Handy.$\r$\n$\r$\nDie Installation braucht keine Administratorrechte. Bei einem Update bleiben alle Einstellungen erhalten."
!define MUI_FINISHPAGE_RUN "$INSTDIR\DeskBlick.exe"
!define MUI_FINISHPAGE_RUN_TEXT "DeskBlick starten"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "German"
!define UNKEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\DeskBlick"
Function .onInit
  ${IfNot} ${RunningX64}
    MessageBox MB_OK|MB_ICONSTOP "DeskBlick braucht ein 64-Bit-Windows." /SD IDOK
    Abort
  ${EndIf}
  ${IfNot} ${AtLeastWin10}
    MessageBox MB_OK|MB_ICONSTOP "DeskBlick braucht Windows 10 oder 11." /SD IDOK
    Abort
  ${EndIf}
FunctionEnd
Section
  ; warten, bis ein laufendes DeskBlick zu ist
  StrCpy $1 0
  ${Do}
    ClearErrors
    ${If} ${FileExists} "$INSTDIR\DeskBlick.exe"
      FileOpen $0 "$INSTDIR\DeskBlick.exe" a
      ${IfNot} ${Errors}
        FileClose $0
        ClearErrors
        ${If} ${FileExists} "$INSTDIR\resources\probe\Probe.exe"
          FileOpen $0 "$INSTDIR\resources\probe\Probe.exe" a
          ${IfNot} ${Errors}
            FileClose $0
            ${ExitDo}
          ${EndIf}
        ${Else}
          ${ExitDo}
        ${EndIf}
      ${EndIf}
    ${Else}
      ${ExitDo}
    ${EndIf}
    IntOp $1 $1 + 1
    ; laeuft es nach 3 Sekunden noch (Symbol unten rechts), selbst beenden: Einstellungen sind immer schon gespeichert
    ${If} $1 == 6
      nsExec::Exec 'taskkill /F /IM DeskBlick.exe'
      Pop $2
    ${EndIf}
    ${If} $1 > 24
      MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "Bitte beende DeskBlick (Symbol unten rechts, Rechtsklick, Beenden) und klicke dann auf „Wiederholen“." /SD IDCANCEL IDRETRY +2
      Abort
      StrCpy $1 0
    ${EndIf}
    Sleep 500
  ${Loop}
  RMDir /r "$INSTDIR\resources\app"
  SetOutPath "$INSTDIR"
  File /r "${SRC}\*.*"
  WriteUninstaller "$INSTDIR\Deinstallieren.exe"
  CreateShortcut "$SMPROGRAMS\DeskBlick.lnk" "$INSTDIR\DeskBlick.exe"
  ${IfNot} ${Silent}
    CreateShortcut "$DESKTOP\DeskBlick.lnk" "$INSTDIR\DeskBlick.exe"
  ${EndIf}
  WriteRegStr HKCU "Software\DeskBlick" "Dir" "$INSTDIR"
  WriteRegStr HKCU "${UNKEY}" "DisplayName" "DeskBlick"
  WriteRegStr HKCU "${UNKEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${UNKEY}" "Publisher" "2HARD4YOU // Mittelthueringen 777"
  WriteRegStr HKCU "${UNKEY}" "DisplayIcon" "$INSTDIR\DeskBlick.exe"
  WriteRegStr HKCU "${UNKEY}" "UninstallString" '"$INSTDIR\Deinstallieren.exe"'
  WriteRegDWORD HKCU "${UNKEY}" "NoModify" 1
  WriteRegDWORD HKCU "${UNKEY}" "NoRepair" 1
  ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
  WriteRegDWORD HKCU "${UNKEY}" "EstimatedSize" $0
  ; nach einem Update aus der App heraus (/R) gleich wieder starten
  ${GetParameters} $0
  ClearErrors
  ${GetOptions} $0 "/R" $1
  ${IfNot} ${Errors}
    Exec '"$INSTDIR\DeskBlick.exe" --updated'
  ${EndIf}
SectionEnd
Section "Uninstall"
  ${IfNot} ${FileExists} "$INSTDIR\DeskBlick.exe"
    Abort
  ${EndIf}
  nsExec::Exec 'taskkill /F /IM DeskBlick.exe'
  Pop $2
  Sleep 1500
  RMDir /r "$INSTDIR\resources"
  RMDir /r "$INSTDIR\locales"
  Delete "$INSTDIR\*.*"
  RMDir "$INSTDIR"
  Delete "$SMPROGRAMS\DeskBlick.lnk"
  Delete "$DESKTOP\DeskBlick.lnk"
  DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "de.h4y.deskblick"
  DeleteRegKey HKCU "${UNKEY}"
  DeleteRegKey HKCU "Software\DeskBlick"
SectionEnd
