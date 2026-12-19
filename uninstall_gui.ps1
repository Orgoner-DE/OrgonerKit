Add-Type -AssemblyName System.Windows.Forms
$AppName = "1312er BRETT PRO X"
$InstallDir = Split-Path -Parent $MyInvocation.MyCommand.Path

$res = [System.Windows.Forms.MessageBox]::Show(
    "Möchtest du $AppName samt Desktop- und Startmenü-Verknüpfungen vollständig entfernen?",
    "$AppName Deinstallation",
    "YesNo",
    "Question"
)
if ($res -ne "Yes") { exit }

$deskLnk = Join-Path ([Environment]::GetFolderPath("Desktop")) "$AppName.lnk"
if (Test-Path $deskLnk) { Remove-Item $deskLnk -Force -ErrorAction SilentlyContinue }

$smDir = Join-Path ([Environment]::GetFolderPath("Programs")) $AppName
if (Test-Path $smDir) { Remove-Item $smDir -Recurse -Force -ErrorAction SilentlyContinue }

$regPath = "HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\1312erBrettProX"
if (Test-Path $regPath) { Remove-Item $regPath -Recurse -Force -ErrorAction SilentlyContinue }

[System.Windows.Forms.MessageBox]::Show("$AppName wurde erfolgreich deinstalliert.", "$AppName Deinstallation", "OK", "Information") | Out-Null
Start-Process "cmd.exe" -WindowStyle Hidden -ArgumentList "/c ping 127.0.0.1 -n 3 >nul & rmdir /s /q `"$InstallDir`""
