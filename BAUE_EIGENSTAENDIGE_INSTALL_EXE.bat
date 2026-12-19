@echo off
setlocal
title 1312er BRETT PRO X - Erstelle einzelne Install.exe
cd /d "%~dp0"

set "SRCDIR=%~dp0"
if "%SRCDIR:~-1%"=="\" set "SRCDIR=%SRCDIR:~0,-1%"
set "SEDFILE=%SRCDIR%\build_installer.sed"
set "OUTEXE=%SRCDIR%\Install_1312er_BRETT_PRO_X.exe"

echo ========================================================
echo  Erstelle eigenstaendige Install_1312er_BRETT_PRO_X.exe
echo  mit Windows-Bordmittel (IExpress)...
echo ========================================================

(
echo [Version]
echo Class=IEXPRESS
echo SEDVersion=3
echo [Options]
echo PackagePurpose=InstallApp
echo ShowInstallProgramWindow=0
echo HideExtractAnimation=1
echo UseLongFileName=1
echo InsideCompressed=0
echo CAB_FixedSize=0
echo CAB_ResvCodeSigning=0
echo RebootMode=N
echo InstallPrompt=
echo DisplayLicense=
echo FinishMessage=
echo TargetName=%OUTEXE%
echo FriendlyName=1312er BRETT PRO X Setup
echo AppLaunched=cmd.exe /c SETUP_WINDOWS_10.bat
echo PostInstallCmd=^<None^>
echo AdminQuietInstCmd=
echo UserQuietInstCmd=
echo SourceFiles=SourceFiles
echo [Strings]
echo FILE0="1312er-BRETT-PRO-X.html"
echo FILE1="1312er_BRETT_PRO_X.ico"
echo FILE2="SETUP_WINDOWS_10.bat"
echo FILE3="setup_gui.ps1"
echo FILE4="uninstall_gui.ps1"
echo FILE5="PORTABLE_START.vbs"
echo FILE6="local_server.ps1"
echo [SourceFiles]
echo SourceFiles0=%SRCDIR%
echo [SourceFiles0]
echo %%FILE0%%=
echo %%FILE1%%=
echo %%FILE2%%=
echo %%FILE3%%=
echo %%FILE4%%=
echo %%FILE5%%=
echo %%FILE6%%=
) > "%SEDFILE%"

"%SystemRoot%\System32\iexpress.exe" /N "%SEDFILE%"

if exist "%OUTEXE%" (
    del "%SEDFILE%" >nul 2>&1
    echo.
    echo FERTIG! Deine Datei liegt bereit:
    echo %OUTEXE%
    echo.
    explorer /select,"%OUTEXE%"
) else (
    echo.
    echo FEHLER: IExpress konnte die EXE nicht erstellen.
    echo Du kannst jederzeit direkt SETUP_WINDOWS_10.bat starten!
)
pause
