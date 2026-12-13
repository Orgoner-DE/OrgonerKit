@echo off
rem Baut DiskScope.exe mit dem in Windows eingebauten C#-Compiler (.NET Framework 4.x)
cd /d "%~dp0"
set CSC=%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\csc.exe
if not exist "%CSC%" set CSC=%WINDIR%\Microsoft.NET\Framework\v4.0.30319\csc.exe
"%CSC%" /nologo /target:winexe /platform:x64 /optimize+ /codepage:65001 /win32icon:icon.ico /win32manifest:app.manifest /r:System.Windows.Forms.dll /r:System.Drawing.dll /r:System.Core.dll /r:System.Management.dll /r:System.IO.Compression.dll /r:System.IO.Compression.FileSystem.dll /out:DiskScope.exe DiskScope.cs Backup.cs
if errorlevel 1 (echo. & echo BUILD FEHLGESCHLAGEN & pause & exit /b 1)
echo Fertig: DiskScope.exe
pause
