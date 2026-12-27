; SPDX-License-Identifier: AGPL-3.0-only
Unicode true
!include MUI2.nsh
!include LogicLib.nsh
!include FileFunc.nsh
Name "SchichtWerk"
OutFile "${OUT}"
InstallDir "$LOCALAPPDATA\Programs\SchichtWerk"
InstallDirRegKey HKCU "Software\SchichtWerk" "Dir"
RequestExecutionLevel user
SetCompressor /SOLID lzma
SetCompressorDictSize 32
BrandingText "SchichtWerk ${VERSION}  |  2HARD4YOU // Mittelthueringen 777"
VIProductVersion "${VERSION}.0"
VIAddVersionKey "ProductName" "SchichtWerk"
VIAddVersionKey "FileDescription" "SchichtWerk Setup"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "ProductVersion" "${VERSION}"
VIAddVersionKey "CompanyName" "2HARD4YOU // Mittelthueringen 777"
VIAddVersionKey "LegalCopyright" "AGPL-3.0"
!define MUI_ICON "${ICON}"
!define MUI_UNICON "${ICON}"
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TITLE "SchichtWerk ${VERSION}"
!define MUI_WELCOMEPAGE_TEXT "Der G-Code-Slicer für deine Bambu-Drucker.$\r$\n$\r$\nDie Installation braucht keine Administratorrechte. Bei einem Update bleiben Einstellungen und eigene Profile erhalten.$\r$\n$\r$\nFreie Software unter der GNU AGPL 3."
!define MUI_FINISHPAGE_RUN "$INSTDIR\SchichtWerk.exe"
!define MUI_FINISHPAGE_RUN_TEXT "SchichtWerk starten"
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_DIRECTORY
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "German"
!define UNKEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\SchichtWerk"
Section
  ; Laufende App schliessen lassen, bevor Dateien ersetzt werden
  StrCpy $1 0
  ${Do}
    ClearErrors
    ${If} ${FileExists} "$INSTDIR\SchichtWerk.exe"
      FileOpen $0 "$INSTDIR\SchichtWerk.exe" a
      ${IfNot} ${Errors}
        FileClose $0
        ${ExitDo}
      ${EndIf}
    ${Else}
      ${ExitDo}
    ${EndIf}
    IntOp $1 $1 + 1
    ${If} $1 > 12
      MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "Bitte schließe SchichtWerk und klicke dann auf „Wiederholen“." /SD IDCANCEL IDRETRY +2
      Abort
      StrCpy $1 0
    ${EndIf}
    Sleep 500
  ${Loop}
  RMDir /r "$INSTDIR\resources\app"
  SetOutPath "$INSTDIR"
  File /r "${SRC}\*.*"
  WriteUninstaller "$INSTDIR\Deinstallieren.exe"
  CreateShortcut "$SMPROGRAMS\SchichtWerk.lnk" "$INSTDIR\SchichtWerk.exe"
  CreateShortcut "$DESKTOP\SchichtWerk.lnk" "$INSTDIR\SchichtWerk.exe"
  WriteRegStr HKCU "Software\SchichtWerk" "Dir" "$INSTDIR"
  ; Im Menue "Oeffnen mit" anbieten, ohne bestehende Zuordnungen zu aendern
  WriteRegStr HKCU "Software\Classes\SchichtWerk.Datei" "" "3D-Modell"
  WriteRegStr HKCU "Software\Classes\SchichtWerk.Datei\DefaultIcon" "" "$INSTDIR\SchichtWerk.exe,0"
  WriteRegStr HKCU "Software\Classes\SchichtWerk.Datei\shell\open\command" "" '"$INSTDIR\SchichtWerk.exe" "%1"'
  WriteRegNone HKCU "Software\Classes\.stl\OpenWithProgids" "SchichtWerk.Datei"
  WriteRegNone HKCU "Software\Classes\.3mf\OpenWithProgids" "SchichtWerk.Datei"
  WriteRegNone HKCU "Software\Classes\.obj\OpenWithProgids" "SchichtWerk.Datei"
  WriteRegNone HKCU "Software\Classes\.step\OpenWithProgids" "SchichtWerk.Datei"
  WriteRegNone HKCU "Software\Classes\.gcode\OpenWithProgids" "SchichtWerk.Datei"
  WriteRegStr HKCU "${UNKEY}" "DisplayName" "SchichtWerk"
  WriteRegStr HKCU "${UNKEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${UNKEY}" "Publisher" "2HARD4YOU // Mittelthueringen 777"
  WriteRegStr HKCU "${UNKEY}" "DisplayIcon" "$INSTDIR\SchichtWerk.exe"
  WriteRegStr HKCU "${UNKEY}" "UninstallString" '"$INSTDIR\Deinstallieren.exe"'
  WriteRegDWORD HKCU "${UNKEY}" "NoModify" 1
  WriteRegDWORD HKCU "${UNKEY}" "NoRepair" 1
  ${GetSize} "$INSTDIR" "/S=0K" $0 $1 $2
  WriteRegDWORD HKCU "${UNKEY}" "EstimatedSize" $0
SectionEnd
Section "Uninstall"
  ${IfNot} ${FileExists} "$INSTDIR\SchichtWerk.exe"
    Abort
  ${EndIf}
  RMDir /r "$INSTDIR\resources"
  RMDir /r "$INSTDIR\locales"
  Delete "$INSTDIR\*.*"
  RMDir "$INSTDIR"
  Delete "$SMPROGRAMS\SchichtWerk.lnk"
  Delete "$DESKTOP\SchichtWerk.lnk"
  DeleteRegKey HKCU "${UNKEY}"
  DeleteRegKey HKCU "Software\SchichtWerk"
  DeleteRegKey HKCU "Software\Classes\SchichtWerk.Datei"
  DeleteRegValue HKCU "Software\Classes\.stl\OpenWithProgids" "SchichtWerk.Datei"
  DeleteRegValue HKCU "Software\Classes\.3mf\OpenWithProgids" "SchichtWerk.Datei"
  DeleteRegValue HKCU "Software\Classes\.obj\OpenWithProgids" "SchichtWerk.Datei"
  DeleteRegValue HKCU "Software\Classes\.step\OpenWithProgids" "SchichtWerk.Datei"
  DeleteRegValue HKCU "Software\Classes\.gcode\OpenWithProgids" "SchichtWerk.Datei"
SectionEnd
