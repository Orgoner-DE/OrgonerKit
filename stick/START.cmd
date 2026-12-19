@echo off
title 2H4Y // STICKDOC
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp02H4Y\WIN\StickDoc.ps1" %*
