@echo off
rem 2H4Y // STICKDOC - laeuft einmal nach der ersten Anmeldung im neuen Windows 10
start "" ms-settings:windowsupdate
if exist "%1:\2H4Y\WIN\StickDoc.ps1" powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%1:\2H4Y\WIN\StickDoc.ps1" -Run Check
