<#
  2H4Y // STICKDOC  -  2HARD4YOU // MITTELTHUERINGEN 777
  Werkzeugkasten fuer Windows 10/11 auf dem USB-Stick.

  Kategorien:
    1  Allgemeine Fehlerbehebung
    2  Start & Boot (Fehler 1962, Bootreihenfolge, Wiederherstellung)
    3  Windows 10 (bootfaehiger Installationsstick mit Autoskript, Rueckkehr von Windows 11)
    4  2H4Y System (eigene Linux-Umgebung: in Windows als WSL und beim Booten vom Stick)
    V  Visual Studio 2026 / VS Code: jetzt installieren oder fuer neue Windows-Installationen einschalten
    5  Security - Microsoft (Defender, Offline-Scan vor dem Windows-Start, Safety Scanner)
    6  Autostart (laeuft von allein: bei jedem Windows-Start und/oder beim Einstecken)
    7  Update
    8  Komplett-Check (alles Ungefaehrliche automatisch, mit Bericht)

  Aufruf:  START.cmd  (Doppelklick)   oder   StickDoc.ps1 [-Run <Id|Check>] [-NoPause] [-SelfTest]
#>
[CmdletBinding()]
param(
    [string]$Run = '',
    [switch]$NoPause,
    [string]$Iso = '',
    [ValidateSet('','Pro','Home')][string]$Edition = '',
    [switch]$Yes,
    [switch]$FullAuto,
    [int]$TargetDisk = -1,
    [switch]$InstallAutostart,
    [switch]$RemoveAutostart,
    [switch]$SelfTest
)

Set-StrictMode -Version 2
$ErrorActionPreference = 'Continue'

# ------------------------------------------------------------------ Grundwerte
$script:Here      = Split-Path -Parent $MyInvocation.MyCommand.Path          # ...\2H4Y\WIN
$script:StickRoot = Split-Path -Parent (Split-Path -Parent $script:Here)     # Stick-Wurzel
$script:Version   = (Get-Content -LiteralPath (Join-Path $script:Here 'VERSION') -ErrorAction SilentlyContinue | Select-Object -First 1)
if (-not $script:Version) { $script:Version = '1.0.0' }
$script:UpdateRepo   = 'Orgoner-DE/OrgonerKit'
$script:UpdatePrefix = 'stickdoc-'
$script:TaskName     = '2H4Y StickDoc AutoGuard'
$script:InstallDir   = Join-Path $env:ProgramData '2H4Y\StickDoc'
$script:ConfigPath   = Join-Path $script:Here 'config.json'
$script:Results      = New-Object System.Collections.ArrayList
$script:StartedAt    = Get-Date

# Berichte auf den Stick, sonst nach ProgramData
$script:ReportDir = Join-Path $script:StickRoot '2H4Y\REPORTS'
try { New-Item -ItemType Directory -Force -Path $script:ReportDir -ErrorAction Stop | Out-Null }
catch { $script:ReportDir = Join-Path $script:InstallDir 'REPORTS'; New-Item -ItemType Directory -Force -Path $script:ReportDir | Out-Null }

try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch {}
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

# ------------------------------------------------------------------ Konfiguration
function Get-DefaultConfig {
    [ordered]@{
        AutoOnBoot          = $true    # Autostart-Pruefung bei jedem Windows-Start
        AutoOnPlug          = $true    # Autostart-Pruefung beim Einstecken eines Sticks
        AutoUpdateSignatures= $true    # Defender-Signaturen aktualisieren
        AutoQuickScan       = $true    # Defender-Schnellscan
        AutoScanSticks      = $true    # jeden eingesteckten Wechseldatentraeger scannen
        AutoHealthReport    = $true    # kurzer Gesundheitsbericht
        AutoBootOrderCheck  = $true    # Bootreihenfolge (Fehler 1962) pruefen, nur melden
        UpdateCheckOnStart  = $true    # beim Start nach neuer StickDoc-Version schauen
    }
}

function Read-Config {
    $cfg = Get-DefaultConfig
    if (Test-Path -LiteralPath $script:ConfigPath) {
        try {
            $j = Get-Content -LiteralPath $script:ConfigPath -Raw -Encoding UTF8 | ConvertFrom-Json
            foreach ($k in @($cfg.Keys)) { if ($j.PSObject.Properties.Name -contains $k) { $cfg[$k] = [bool]$j.$k } }
        } catch { Write-Warn "config.json defekt - nehme Standardwerte." }
    }
    return $cfg
}

function Save-Config($cfg) {
    try { ($cfg | ConvertTo-Json) | Set-Content -LiteralPath $script:ConfigPath -Encoding UTF8 -ErrorAction Stop }
    catch { Write-Warn "Konnte config.json nicht speichern: $($_.Exception.Message)" }
}

# ------------------------------------------------------------------ Ausgabe
function Write-Line([string]$t, [string]$c = 'Gray') { Write-Host $t -ForegroundColor $c }
function Write-Ok([string]$t)   { Write-Host "  [OK]   $t" -ForegroundColor Green }
function Write-Warn([string]$t) { Write-Host "  [!!]   $t" -ForegroundColor Yellow }
function Write-Bad([string]$t)  { Write-Host "  [XX]   $t" -ForegroundColor Red }
function Write-Info([string]$t) { Write-Host "  [..]   $t" -ForegroundColor Cyan }

function Add-Result([string]$Cat, [string]$Title, [ValidateSet('OK','WARN','FAIL','INFO')][string]$Status, [string]$Detail = '') {
    [void]$script:Results.Add([pscustomobject]@{ Time = (Get-Date); Cat = $Cat; Title = $Title; Status = $Status; Detail = $Detail })
    switch ($Status) {
        'OK'   { Write-Ok   "$Title  $Detail" }
        'WARN' { Write-Warn "$Title  $Detail" }
        'FAIL' { Write-Bad  "$Title  $Detail" }
        'INFO' { Write-Info "$Title  $Detail" }
    }
}

function Show-Banner {
    Clear-Host
    Write-Line '  ____  _   _ _  _ __   __   ____ _____ ___ ____ _  ______   ___   ____ ' Magenta
    Write-Line ' |___ \| | | | || |\ \ / /  / ___|_   _|_ _/ ___| |/ /  _ \ / _ \ / ___|' Magenta
    Write-Line '   __) | |_| | || |_\ V /   \___ \ | |  | | |   | '' /| | | | | | | |    ' Cyan
    Write-Line '  / __/|  _  |__   _|| |     ___) || |  | | |___| . \| |_| | |_| | |___ ' Cyan
    Write-Line ' |_____|_| |_|  |_|  |_|    |____/ |_| |___\____|_|\_\____/ \___/ \____|' Cyan
    Write-Line "        2HARD4YOU // MITTELTHUERINGEN 777          v$($script:Version)" DarkMagenta
    Write-Line ''
}

function Confirm-Step([string]$Question) {
    if ($script:AutoYes) { Write-Line "  $Question -> ja (automatisch)" DarkGray; return $true }
    $a = Read-Host "  $Question [j/N]"
    return ($a -match '^(j|ja|y|yes)$')
}

function Test-Admin {
    $id = [Security.Principal.WindowsIdentity]::GetCurrent()
    return (New-Object Security.Principal.WindowsPrincipal($id)).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

# Externes Programm live laufen lassen, Exitcode zurueck
function Invoke-Native([string]$Exe, [string[]]$Arguments) {
    Write-Line "  > $Exe $($Arguments -join ' ')" DarkGray
    & $Exe @Arguments
    return $LASTEXITCODE
}

# Externes Programm, Ausgabe einsammeln
function Get-NativeOutput([string]$Exe, [string[]]$Arguments) {
    $out = & $Exe @Arguments 2>&1 | Out-String
    return $out
}

# ================================================================== AKTIONEN
# Kind: info = nur lesen | repair = aendert etwas | reboot = startet neu
$script:Actions = @()
function Register-Action([string]$Id, [string]$Cat, [string]$Title, [string]$Kind, [scriptblock]$Do, [switch]$InCheck) {
    $script:Actions += [pscustomobject]@{ Id = $Id; Cat = $Cat; Title = $Title; Kind = $Kind; Do = $Do; InCheck = [bool]$InCheck }
}

$script:Categories = [ordered]@{
    'A' = 'Allgemeine Fehlerbehebung'
    'B' = 'Start & Boot (Fehler 1962)'
    'W' = 'Windows 10 (Installationsstick / zurueck von 11)'
    'L' = '2H4Y System (Linux - auch beim Booten)'
    'V' = 'Visual Studio / VS Code (Entwicklung)'
    'C' = 'Security - Microsoft'
    'D' = 'Autostart (laeuft von allein)'
    'E' = 'Update'
}

# ---------------------------------------------------------------- A Allgemein
Register-Action 'A1' 'A' 'Systembericht (Windows, Speicher, Laufwerke)' 'info' {
    $os = Get-CimInstance Win32_OperatingSystem
    $cs = Get-CimInstance Win32_ComputerSystem
    $up = (Get-Date) - $os.LastBootUpTime
    Add-Result 'A' 'Windows' 'INFO' ("{0} {1} (Build {2})" -f $os.Caption, $os.OSArchitecture, $os.BuildNumber)
    Add-Result 'A' 'Rechner' 'INFO' ("{0} {1}, RAM {2:N1} GB, laeuft seit {3}d {4}h" -f $cs.Manufacturer, $cs.Model, ($cs.TotalPhysicalMemory/1GB), $up.Days, $up.Hours)
    $fw = $env:firmware_type; if (-not $fw) { $fw = 'unbekannt' }
    Add-Result 'A' 'Firmware' 'INFO' $fw
    foreach ($v in Get-Volume | Where-Object { $_.DriveLetter -and $_.DriveType -eq 'Fixed' -and $_.Size -gt 0 }) {
        $free = $v.SizeRemaining / $v.Size * 100
        $st = 'OK'; if ($free -lt 10) { $st = 'WARN' }
        Add-Result 'A' "Laufwerk $($v.DriveLetter):" $st ("{0:N0} GB frei von {1:N0} GB ({2:N0} %), Zustand: {3}" -f ($v.SizeRemaining/1GB), ($v.Size/1GB), $free, $v.HealthStatus)
    }
    foreach ($d in Get-PhysicalDisk -ErrorAction SilentlyContinue) {
        $st = 'OK'; if ($d.HealthStatus -ne 'Healthy') { $st = 'WARN' }
        Add-Result 'A' "Datentraeger $($d.FriendlyName)" $st ("{0}, {1}, {2:N0} GB" -f $d.MediaType, $d.HealthStatus, ($d.Size/1GB))
    }
} -InCheck

Register-Action 'A2' 'A' 'Systemdateien reparieren (SFC)' 'repair' {
    $rc = Invoke-Native "$env:windir\System32\sfc.exe" @('/scannow')
    if ($rc -eq 0) { Add-Result 'A' 'SFC' 'OK' 'fertig - Details: C:\Windows\Logs\CBS\CBS.log' }
    else { Add-Result 'A' 'SFC' 'WARN' "Exitcode $rc - danach A3 (DISM) laufen lassen und SFC wiederholen" }
}

Register-Action 'A3' 'A' 'Windows-Abbild reparieren (DISM RestoreHealth)' 'repair' {
    $rc = Invoke-Native "$env:windir\System32\dism.exe" @('/Online','/Cleanup-Image','/RestoreHealth')
    if ($rc -eq 0) { Add-Result 'A' 'DISM' 'OK' 'Komponentenspeicher repariert/intakt' }
    else { Add-Result 'A' 'DISM' 'FAIL' "Exitcode $rc - Internet noetig; Log: C:\Windows\Logs\DISM\dism.log" }
}

Register-Action 'A4' 'A' 'Laufwerk C: pruefen und reparieren' 'repair' {
    $r = Repair-Volume -DriveLetter C -Scan -ErrorAction SilentlyContinue
    if ($r -eq 'NoErrorsFound') { Add-Result 'A' 'Laufwerk C:' 'OK' 'keine Fehler'; return }
    Add-Result 'A' 'Laufwerk C:' 'WARN' "Scan: $r"
    if (Confirm-Step 'Fehler jetzt beheben (SpotFix, kurz offline)?') {
        $f = Repair-Volume -DriveLetter C -SpotFix -ErrorAction SilentlyContinue
        Add-Result 'A' 'Laufwerk C: SpotFix' 'INFO' "$f"
    }
}

Register-Action 'A5' 'A' 'Netzwerk zuruecksetzen (DNS, Winsock, IP)' 'repair' {
    [void](Invoke-Native 'ipconfig.exe' @('/flushdns'))
    [void](Invoke-Native 'netsh.exe' @('winsock','reset'))
    [void](Invoke-Native 'netsh.exe' @('int','ip','reset'))
    Add-Result 'A' 'Netzwerk' 'OK' 'zurueckgesetzt - wirkt nach dem Neustart'
}

Register-Action 'A6' 'A' 'Windows Update reparieren' 'repair' {
    $svc = 'wuauserv','bits','cryptsvc','msiserver'
    foreach ($s in $svc) { Stop-Service -Name $s -Force -ErrorAction SilentlyContinue }
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    foreach ($p in @("$env:windir\SoftwareDistribution", "$env:windir\System32\catroot2")) {
        if (Test-Path -LiteralPath $p) {
            try { Rename-Item -LiteralPath $p -NewName ((Split-Path $p -Leaf) + ".bak-$stamp") -ErrorAction Stop; Write-Ok "$p gesichert" }
            catch { Write-Warn "$p nicht umbenennbar: $($_.Exception.Message)" }
        }
    }
    foreach ($s in $svc) { Start-Service -Name $s -ErrorAction SilentlyContinue }
    Add-Result 'A' 'Windows Update' 'OK' "Cache neu angelegt (alte Ordner *.bak-$stamp)"
}

Register-Action 'A7' 'A' 'Temp-Dateien aufraeumen' 'repair' {
    $before = 0
    $paths = @($env:TEMP, "$env:windir\Temp")
    foreach ($p in $paths) {
        Get-ChildItem -LiteralPath $p -Recurse -Force -File -ErrorAction SilentlyContinue |
            Where-Object { $_.LastWriteTime -lt (Get-Date).AddDays(-1) } |
            ForEach-Object { $before += $_.Length; Remove-Item -LiteralPath $_.FullName -Force -ErrorAction SilentlyContinue }
    }
    Add-Result 'A' 'Temp aufgeraeumt' 'OK' ("ca. {0:N0} MB frei geworden" -f ($before/1MB))
}

Register-Action 'A8' 'A' 'Geraete und Treiber mit Problemen' 'info' {
    $bad = @(Get-PnpDevice -ErrorAction SilentlyContinue | Where-Object { $_.Status -in 'Error','Degraded','Unknown' -and $_.Present })
    if ($bad.Count -eq 0) { Add-Result 'A' 'Geraete' 'OK' 'alle Geraete ohne Fehler' }
    else { foreach ($d in $bad) { $n = $d.FriendlyName; if (-not $n) { $n = $d.InstanceId }; Add-Result 'A' "Geraet: $n" 'WARN' "$($d.Class) - $($d.Status)" } }
} -InCheck

Register-Action 'A9' 'A' 'Kritische Fehler im Ereignisprotokoll (7 Tage)' 'info' {
    $ev = @(Get-WinEvent -FilterHashtable @{ LogName = 'System'; Level = 1,2; StartTime = (Get-Date).AddDays(-7) } -MaxEvents 300 -ErrorAction SilentlyContinue)
    if ($ev.Count -eq 0) { Add-Result 'A' 'Ereignisprotokoll' 'OK' 'keine kritischen Fehler'; return }
    $grp = $ev | Group-Object ProviderName, Id | Sort-Object Count -Descending | Select-Object -First 8
    foreach ($g in $grp) {
        $e = $g.Group[0]
        $msg = ($e.Message -split "`r?`n")[0]; if ($msg.Length -gt 120) { $msg = $msg.Substring(0,120) + '...' }
        Add-Result 'A' "$($e.ProviderName) #$($e.Id)" 'WARN' "$($g.Count)x - $msg"
    }
} -InCheck

# ---------------------------------------------------------------- B Boot
$script:BootMgrGuid = '{9dea862c-5cdd-4e70-acc1-f32b344d4795}'

function Get-FirmwareOrder {
    $txt = Get-NativeOutput 'bcdedit.exe' @('/enum','{fwbootmgr}','/v')
    $guids = @(); $inOrder = $false
    foreach ($l in ($txt -split "`r?`n")) {
        if ($l -match '^\s*displayorder\s+(\{[0-9a-fA-F-]+\})') { $inOrder = $true; $guids += $Matches[1].ToLower(); continue }
        if ($inOrder -and $l -match '^\s+(\{[0-9a-fA-F-]+\})\s*$') { $guids += $Matches[1].ToLower(); continue }
        if ($inOrder) { $inOrder = $false }
    }
    return ,$guids
}

function Get-FwEntries {
    $txt = Get-NativeOutput 'bcdedit.exe' @('/enum', 'firmware')
    $out = @(); $cur = $null
    foreach ($l in ($txt -split "`r?`n")) {
        if ($l -match '^\S+\s+(\{[0-9a-fA-F-]+\})\s*$') { $cur = $Matches[1] }
        elseif ($cur -and $l -match '^description\s+(.+)$') { $out += [pscustomobject]@{ Id = $cur.ToLower(); Desc = $Matches[1].Trim() }; $cur = $null }
    }
    return ,$out
}

function Get-FwDesc([string]$Id) {
    $e = (Get-FwEntries) | Where-Object { $_.Id -eq $Id.ToLower() } | Select-Object -First 1
    if ($e) { return $e.Desc } else { return '' }
}

Register-Action 'B1' 'B' 'Startkonfiguration (BCD) auf den Stick sichern' 'info' {
    $f = Join-Path $script:ReportDir ("BCD-{0}-{1}.bak" -f $env:COMPUTERNAME, (Get-Date -Format 'yyyyMMdd-HHmmss'))
    $rc = Invoke-Native 'bcdedit.exe' @('/export', $f)
    if ($rc -eq 0) { Add-Result 'B' 'BCD-Sicherung' 'OK' $f } else { Add-Result 'B' 'BCD-Sicherung' 'FAIL' "Exitcode $rc" }
}

Register-Action 'B2' 'B' 'Bootreihenfolge pruefen (Fehler 1962)' 'repair' {
    if ($env:firmware_type -ne 'UEFI') { Add-Result 'B' 'Bootreihenfolge' 'INFO' "BIOS/Legacy-Start ($env:firmware_type) - Reihenfolge im BIOS-Setup (F1/F2) pruefen"; return }
    $order = Get-FirmwareOrder
    if ($order.Count -eq 0) { Add-Result 'B' 'Bootreihenfolge' 'WARN' 'konnte die Firmware-Reihenfolge nicht lesen'; return }
    if ($order -notcontains $script:BootMgrGuid) {
        Add-Result 'B' 'Bootreihenfolge' 'FAIL' 'Windows Boot Manager fehlt in der Firmware-Liste (typisch fuer Fehler 1962)'
    } elseif ($order[0] -eq $script:BootMgrGuid) {
        Add-Result 'B' 'Bootreihenfolge' 'OK' 'Windows Boot Manager steht an erster Stelle'; return
    } elseif ((Get-FwDesc $order[0]) -match '2H4Y') {
        Add-Result 'B' 'Bootreihenfolge' 'OK' ("Stick-Start erzwungen ('{0}' zuerst, Windows Boot Manager an Stelle {1}) - ohne Stick startet Windows" -f (Get-FwDesc $order[0]), ([array]::IndexOf($order,$script:BootMgrGuid)+1)); return
    } else {
        Add-Result 'B' 'Bootreihenfolge' 'WARN' "Windows Boot Manager steht an Stelle $([array]::IndexOf($order,$script:BootMgrGuid)+1)"
    }
    if ($script:Unattended) { return }
    if (Confirm-Step 'Windows Boot Manager an die erste Stelle setzen?') {
        $rc = Invoke-Native 'bcdedit.exe' @('/set','{fwbootmgr}','displayorder','{bootmgr}','/addfirst')
        if ($rc -eq 0) { Add-Result 'B' 'Bootreihenfolge' 'OK' 'Windows Boot Manager jetzt an erster Stelle' }
        else { Add-Result 'B' 'Bootreihenfolge' 'FAIL' "Exitcode $rc - dann den Stick mit Variante Boot-Doktor nutzen" }
    }
} -InCheck

Register-Action 'B3' 'B' 'Wiederherstellungsumgebung (WinRE) pruefen/aktivieren' 'repair' {
    $txt = Get-NativeOutput 'reagentc.exe' @('/info')
    if ($txt -match '(Enabled|Aktiviert)') { Add-Result 'B' 'WinRE' 'OK' 'aktiv'; return }
    Add-Result 'B' 'WinRE' 'WARN' 'nicht aktiv'
    if ($script:Unattended) { return }
    if (Confirm-Step 'WinRE aktivieren?') {
        $rc = Invoke-Native 'reagentc.exe' @('/enable')
        if ($rc -eq 0) { Add-Result 'B' 'WinRE' 'OK' 'aktiviert' } else { Add-Result 'B' 'WinRE' 'FAIL' "Exitcode $rc" }
    }
} -InCheck

Register-Action 'B4' 'B' 'Wiederherstellungspunkt erstellen' 'repair' {
    try {
        Enable-ComputerRestore -Drive "$env:SystemDrive\" -ErrorAction SilentlyContinue
        Checkpoint-Computer -Description ("2H4Y StickDoc " + (Get-Date -Format 'yyyy-MM-dd HH:mm')) -RestorePointType MODIFY_SETTINGS -ErrorAction Stop
        Add-Result 'B' 'Wiederherstellungspunkt' 'OK' 'erstellt'
    } catch { Add-Result 'B' 'Wiederherstellungspunkt' 'WARN' $_.Exception.Message }
}

Register-Action 'B5' 'B' 'Neustart in die erweiterten Startoptionen' 'reboot' {
    [void](Invoke-Native 'shutdown.exe' @('/r','/o','/t','15'))
    Add-Result 'B' 'Neustart' 'INFO' 'in 15 s in die erweiterten Startoptionen (abbrechen: shutdown /a)'
}

Register-Action 'B6' 'B' 'Abgesicherter Modus beim naechsten Start EIN/AUS' 'reboot' {
    $cur = Get-NativeOutput 'bcdedit.exe' @('/enum','{current}')
    if ($cur -match 'safeboot') {
        $rc = Invoke-Native 'bcdedit.exe' @('/deletevalue','{current}','safeboot')
        Add-Result 'B' 'Abgesicherter Modus' 'OK' "AUS (Exitcode $rc) - naechster Start normal"
    } else {
        $rc = Invoke-Native 'bcdedit.exe' @('/set','{current}','safeboot','minimal')
        Add-Result 'B' 'Abgesicherter Modus' 'OK' "EIN (Exitcode $rc) - bleibt an, bis du hier wieder AUS waehlst"
    }
}

Register-Action 'B7' 'B' 'Ist dieser Stick bootfaehig?' 'info' {
    $efi = Test-Path -LiteralPath (Join-Path $script:StickRoot 'EFI\BOOT\BOOTX64.EFI')
    $doc = Test-Path -LiteralPath (Join-Path $script:StickRoot '2H4Y\BOOTDOC')
    if ($efi) { Add-Result 'B' 'Stick' 'OK' 'bootfaehig (UEFI) - beim PC-Start F12 druecken und den Stick waehlen' }
    else { Add-Result 'B' 'Stick' 'INFO' 'nicht bootfaehig - in der App 2H4Y USB Format die Variante Boot-Doktor oder Boot-Virenscan waehlen' }
    if ($doc) { Add-Result 'B' 'Boot-Doktor' 'INFO' 'Boot-Doktor ist auf dem Stick' }
} -InCheck

# ---------------------------------------------------------------- C Security
function Test-DefenderActive {
    try { $s = Get-MpComputerStatus -ErrorAction Stop; return ($s.AMServiceEnabled -and $s.AntivirusEnabled -and $s.AMRunningMode -ne 'Passive Mode') }
    catch { return $false }
}

Register-Action 'C1' 'C' 'Defender-Status' 'info' {
    try { $s = Get-MpComputerStatus -ErrorAction Stop } catch { Add-Result 'C' 'Defender' 'FAIL' 'Defender nicht erreichbar (anderer Virenschutz aktiv?)'; return }
    $mode = ''; if ($s.PSObject.Properties.Name -contains 'AMRunningMode') { $mode = $s.AMRunningMode }
    Add-Result 'C' 'Defender aktiv' $(if ($s.AntivirusEnabled) {'OK'} else {'FAIL'}) "Modus: $mode"
    Add-Result 'C' 'Echtzeitschutz' $(if ($s.RealTimeProtectionEnabled) {'OK'} else {'FAIL'}) ''
    Add-Result 'C' 'Manipulationsschutz' $(if ($s.IsTamperProtected) {'OK'} else {'WARN'}) ''
    Add-Result 'C' 'Signaturen' $(if ($s.AntivirusSignatureAge -le 2) {'OK'} else {'WARN'}) ("{0} Tage alt, Version {1}" -f $s.AntivirusSignatureAge, $s.AntivirusSignatureVersion)
    Add-Result 'C' 'Letzter Schnellscan' 'INFO' ("vor {0} Tagen" -f $s.QuickScanAge)
    Add-Result 'C' 'Letzter Komplettscan' 'INFO' ("vor {0} Tagen" -f $s.FullScanAge)
} -InCheck

Register-Action 'C2' 'C' 'Defender-Signaturen aktualisieren' 'repair' {
    try { Update-MpSignature -ErrorAction Stop; Add-Result 'C' 'Signaturen' 'OK' 'aktualisiert' }
    catch {
        $rc = Invoke-Native "$env:ProgramFiles\Windows Defender\MpCmdRun.exe" @('-SignatureUpdate')
        if ($rc -eq 0) { Add-Result 'C' 'Signaturen' 'OK' 'aktualisiert (MpCmdRun)' } else { Add-Result 'C' 'Signaturen' 'FAIL' "Exitcode $rc - Internet?" }
    }
} -InCheck

Register-Action 'C3' 'C' 'Defender-Schnellscan' 'repair' {
    try { Start-MpScan -ScanType QuickScan -ErrorAction Stop; Add-Result 'C' 'Schnellscan' 'OK' 'fertig' }
    catch { Add-Result 'C' 'Schnellscan' 'FAIL' $_.Exception.Message }
} -InCheck

Register-Action 'C4' 'C' 'Defender-Komplettscan (dauert lange)' 'repair' {
    try { Start-MpScan -ScanType FullScan -ErrorAction Stop; Add-Result 'C' 'Komplettscan' 'OK' 'fertig' }
    catch { Add-Result 'C' 'Komplettscan' 'FAIL' $_.Exception.Message }
}

Register-Action 'C5' 'C' 'Diesen Stick scannen' 'repair' {
    try { Start-MpScan -ScanType CustomScan -ScanPath $script:StickRoot -ErrorAction Stop; Add-Result 'C' "Stick $($script:StickRoot)" 'OK' 'gescannt' }
    catch { Add-Result 'C' 'Stick-Scan' 'FAIL' $_.Exception.Message }
} -InCheck

Register-Action 'C6' 'C' 'Microsoft Defender Offline-Scan VOR dem Windows-Start (Neustart!)' 'reboot' {
    if (-not (Test-DefenderActive)) { Add-Result 'C' 'Offline-Scan' 'FAIL' 'Defender ist nicht der aktive Virenschutz - Offline-Scan nicht moeglich'; return }
    if (-not (Get-Command Start-MpWDOScan -ErrorAction SilentlyContinue)) { Add-Result 'C' 'Offline-Scan' 'FAIL' 'Start-MpWDOScan fehlt (Windows zu alt)'; return }
    Write-Warn 'Der PC startet SOFORT neu. Defender scannt dann ca. 15 Minuten, bevor Windows hochfaehrt.'
    Write-Warn 'Alles speichern! Ergebnis danach: Windows-Sicherheit > Schutzverlauf.'
    Add-Result 'C' 'Offline-Scan' 'INFO' 'angestossen - PC startet neu'
    Save-Report | Out-Null
    Start-MpWDOScan
}

Register-Action 'C7' 'C' 'Microsoft Safety Scanner (msert) laden und scannen' 'repair' {
    $toolDir = Join-Path $script:StickRoot '2H4Y\TOOLS'
    New-Item -ItemType Directory -Force -Path $toolDir -ErrorAction SilentlyContinue | Out-Null
    $exe = Join-Path $toolDir 'msert.exe'
    $url = 'https://go.microsoft.com/fwlink/?LinkId=212732'      # 64 Bit
    if (-not [Environment]::Is64BitOperatingSystem) { $url = 'https://go.microsoft.com/fwlink/?LinkId=212733' }
    $old = Get-Item -LiteralPath $exe -ErrorAction SilentlyContinue
    if (-not $old -or $old.LastWriteTime -lt (Get-Date).AddDays(-9)) {
        Write-Info 'lade aktuelle Version von Microsoft (ca. 200 MB) ...'
        try {
            $pp = $ProgressPreference; $ProgressPreference = 'SilentlyContinue'
            Invoke-WebRequest -Uri $url -OutFile "$exe.part" -UseBasicParsing -ErrorAction Stop
            $ProgressPreference = $pp
            Move-Item -LiteralPath "$exe.part" -Destination $exe -Force
        } catch { Add-Result 'C' 'Safety Scanner' 'FAIL' "Download fehlgeschlagen: $($_.Exception.Message)"; return }
    }
    $sig = Get-AuthenticodeSignature -LiteralPath $exe
    if ($sig.Status -ne 'Valid' -or $sig.SignerCertificate.Subject -notmatch 'O=Microsoft Corporation') {
        Remove-Item -LiteralPath $exe -Force -ErrorAction SilentlyContinue
        Add-Result 'C' 'Safety Scanner' 'FAIL' 'Signatur NICHT von Microsoft - Datei geloescht'; return
    }
    Add-Result 'C' 'Safety Scanner' 'OK' 'Microsoft-Signatur gueltig'
    $msArgs = @('/Q')
    if (-not $script:Unattended -and (Confirm-Step 'Vollstaendig scannen (dauert lange)? Nein = Schnellscan')) { $msArgs = @('/Q','/F') }
    Write-Info 'Scan laeuft ... (Fenster kann still wirken)'
    $p = Start-Process -FilePath $exe -ArgumentList $msArgs -Wait -PassThru
    $log = "$env:windir\debug\msert.log"
    $tail = ''
    if (Test-Path -LiteralPath $log) {
        Copy-Item -LiteralPath $log -Destination (Join-Path $script:ReportDir ("msert-{0}-{1}.log" -f $env:COMPUTERNAME,(Get-Date -Format 'yyyyMMdd-HHmmss'))) -ErrorAction SilentlyContinue
        $tail = ((Get-Content -LiteralPath $log -Tail 6 -ErrorAction SilentlyContinue) -join ' | ')
    }
    $st = 'OK'; if ($tail -match 'infected|Infiziert|Detected|Threat') { $st = 'WARN' }
    Add-Result 'C' 'Safety Scanner Ergebnis' $st "Exitcode $($p.ExitCode) $tail"
}

Register-Action 'C8' 'C' 'Bedrohungsverlauf (Defender)' 'info' {
    $d = @(Get-MpThreatDetection -ErrorAction SilentlyContinue | Where-Object { $_.InitialDetectionTime -gt (Get-Date).AddDays(-30) })
    if ($d.Count -eq 0) { Add-Result 'C' 'Bedrohungen (30 Tage)' 'OK' 'keine'; return }
    $names = @{}; foreach ($t in Get-MpThreat -ErrorAction SilentlyContinue) { $names[[string]$t.ThreatID] = $t.ThreatName }
    foreach ($x in $d | Select-Object -First 15) {
        $n = $names[[string]$x.ThreatID]; if (-not $n) { $n = "ID $($x.ThreatID)" }
        Add-Result 'C' "Bedrohung: $n" 'WARN' ("{0:dd.MM. HH:mm} - {1}" -f $x.InitialDetectionTime, (($x.Resources | Select-Object -First 1) -as [string]))
    }
} -InCheck

Register-Action 'C9' 'C' 'Autostart-Eintraege pruefen (unsignierte melden)' 'info' {
    $items = @()
    foreach ($k in 'HKLM:\Software\Microsoft\Windows\CurrentVersion\Run','HKLM:\Software\WOW6432Node\Microsoft\Windows\CurrentVersion\Run','HKCU:\Software\Microsoft\Windows\CurrentVersion\Run') {
        $p = Get-ItemProperty -LiteralPath $k -ErrorAction SilentlyContinue
        if ($p) { foreach ($n in $p.PSObject.Properties | Where-Object { $_.Name -notlike 'PS*' }) { $items += [pscustomobject]@{ Name = $n.Name; Cmd = [string]$n.Value } } }
    }
    foreach ($f in "$env:ProgramData\Microsoft\Windows\Start Menu\Programs\StartUp", "$env:APPDATA\Microsoft\Windows\Start Menu\Programs\Startup") {
        Get-ChildItem -LiteralPath $f -File -ErrorAction SilentlyContinue | ForEach-Object { $items += [pscustomobject]@{ Name = $_.Name; Cmd = $_.FullName } }
    }
    $flag = 0
    foreach ($i in $items) {
        $path = $i.Cmd.Trim()
        if ($path -match '^"([^"]+)"') { $path = $Matches[1] } elseif ($path -match '^(\S+\.(exe|dll|cmd|bat|ps1|vbs|js|lnk))') { $path = $Matches[1] }
        $path = [Environment]::ExpandEnvironmentVariables($path)
        $st = 'INFO'; $info = $i.Cmd
        if (Test-Path -LiteralPath $path -PathType Leaf) {
            $sig = Get-AuthenticodeSignature -LiteralPath $path -ErrorAction SilentlyContinue
            if ($sig -and $sig.Status -eq 'Valid') { $st = 'OK'; $info = ($sig.SignerCertificate.Subject -replace '^CN=([^,]+).*','$1') }
            elseif ($path -notmatch '\.lnk$') { $st = 'WARN'; $flag++; $info = "UNSIGNIERT: $path" }
        }
        Add-Result 'C' "Autostart: $($i.Name)" $st $info
    }
    $tasks = @(Get-ScheduledTask -ErrorAction SilentlyContinue | Where-Object { $_.TaskPath -notlike '\Microsoft\*' -and $_.State -ne 'Disabled' })
    foreach ($t in $tasks) { Add-Result 'C' "Aufgabe: $($t.TaskPath)$($t.TaskName)" 'INFO' (($t.Actions | Select-Object -First 1).Execute) }
    if ($flag -eq 0) { Add-Result 'C' 'Autostart' 'OK' "$($items.Count) Eintraege, keine unsignierten" }
} -InCheck

Register-Action 'C10' 'C' 'Firewall und SmartScreen' 'info' {
    foreach ($p in Get-NetFirewallProfile -ErrorAction SilentlyContinue) {
        Add-Result 'C' "Firewall $($p.Name)" $(if ($p.Enabled) {'OK'} else {'FAIL'}) $(if ($p.Enabled) {'an'} else {'AUS'})
    }
    $ss = $null
    try { $ss = Get-ItemPropertyValue -Path 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Explorer' -Name SmartScreenEnabled -ErrorAction Stop } catch { $ss = 'Standard' }
    if ($ss -eq 'Off') { Add-Result 'C' 'SmartScreen' 'WARN' 'aus' } else { Add-Result 'C' 'SmartScreen' 'OK' "an ($ss)" }
} -InCheck

# ---------------------------------------------------------------- D Autostart
function Get-StickId {
    $f = Join-Path $script:StickRoot '2H4Y\STICK.ID'
    if (-not (Test-Path -LiteralPath $f)) { try { [guid]::NewGuid().ToString() | Set-Content -LiteralPath $f -Encoding ASCII } catch {} }
    return (Get-Content -LiteralPath $f -ErrorAction SilentlyContinue | Select-Object -First 1)
}

Register-Action 'D1' 'D' 'Autostart einrichten / aendern' 'repair' {
    $cfg = Read-Config
    if (-not $script:Unattended) { Write-Line '  Was soll von allein laufen? (Enter = so lassen)' Cyan }
    foreach ($k in @($cfg.Keys)) {
        if ($script:Unattended) { break }
        if ($k -eq 'UpdateCheckOnStart') { continue }
        $cur = if ($cfg[$k]) { 'j' } else { 'n' }
        $a = Read-Host ("   {0,-22} [{1}]" -f $k, $cur)
        if ($a -match '^(j|y)') { $cfg[$k] = $true } elseif ($a -match '^n') { $cfg[$k] = $false }
    }
    Save-Config $cfg
    if (-not ($cfg.AutoOnBoot -or $cfg.AutoOnPlug)) { Add-Result 'D' 'Autostart' 'INFO' 'kein Ausloeser gewaehlt - nichts eingerichtet'; return }

    # Lokale, geschuetzte Kopie: die Aufgabe startet NIE Code direkt vom Stick
    New-Item -ItemType Directory -Force -Path $script:InstallDir | Out-Null
    # Ordner nur fuer SYSTEM + Administratoren; Dateien erben das
    & icacls.exe $script:InstallDir /inheritance:r /grant:r '*S-1-5-18:(OI)(CI)F' '*S-1-5-32-544:(OI)(CI)F' /Q | Out-Null
    Get-ChildItem -LiteralPath $script:InstallDir -Force -ErrorAction SilentlyContinue | ForEach-Object { & icacls.exe $_.FullName /reset /T /Q | Out-Null }
    Copy-Item -LiteralPath (Join-Path $script:Here 'AutoGuard.ps1') -Destination $script:InstallDir -Force
    Copy-Item -LiteralPath (Join-Path $script:Here 'VERSION') -Destination $script:InstallDir -Force
    ($cfg | ConvertTo-Json) | Set-Content -LiteralPath (Join-Path $script:InstallDir 'config.json') -Encoding UTF8
    (Get-StickId) | Set-Content -LiteralPath (Join-Path $script:InstallDir 'STICK.ID') -Encoding ASCII

    $triggers = @()
    if ($cfg.AutoOnBoot) { $t = New-ScheduledTaskTrigger -AtStartup; $t.Delay = 'PT2M'; $triggers += $t }
    if ($cfg.AutoOnPlug) {
        & wevtutil.exe sl 'Microsoft-Windows-Partition/Diagnostic' /e:true 2>$null | Out-Null
        $cls = Get-CimClass -ClassName MSFT_TaskEventTrigger -Namespace 'Root/Microsoft/Windows/TaskScheduler'
        $et = New-CimInstance -CimClass $cls -ClientOnly
        $et.Enabled = $true
        $et.Subscription = '<QueryList><Query Id="0" Path="Microsoft-Windows-Partition/Diagnostic"><Select Path="Microsoft-Windows-Partition/Diagnostic">*[System[(EventID=1006)]]</Select></Query></QueryList>'
        $triggers += $et
    }
    $ps = "$env:windir\System32\WindowsPowerShell\v1.0\powershell.exe"
    $act = New-ScheduledTaskAction -Execute $ps -Argument ('-NoProfile -NonInteractive -ExecutionPolicy Bypass -WindowStyle Hidden -File "{0}"' -f (Join-Path $script:InstallDir 'AutoGuard.ps1'))
    $pr  = New-ScheduledTaskPrincipal -UserId 'S-1-5-18' -RunLevel Highest
    $set = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable -MultipleInstances IgnoreNew -ExecutionTimeLimit (New-TimeSpan -Hours 3)
    try {
        Register-ScheduledTask -TaskName $script:TaskName -TaskPath '\2H4Y\' -Action $act -Trigger $triggers -Principal $pr -Settings $set -Description '2H4Y StickDoc: automatische Pruefung (Defender, Sticks, Gesundheit). Entfernen: StickDoc > Autostart > entfernen.' -Force -ErrorAction Stop | Out-Null
        $w = @(); if ($cfg.AutoOnBoot) { $w += 'bei jedem Windows-Start' }; if ($cfg.AutoOnPlug) { $w += 'beim Einstecken' }
        Add-Result 'D' 'Autostart' 'OK' ("eingerichtet: " + ($w -join ' + '))
    } catch { Add-Result 'D' 'Autostart' 'FAIL' $_.Exception.Message }
}

Register-Action 'D2' 'D' 'Autostart-Status und letzte Laeufe' 'info' {
    $t = Get-ScheduledTask -TaskName $script:TaskName -TaskPath '\2H4Y\' -ErrorAction SilentlyContinue
    if (-not $t) { Add-Result 'D' 'Autostart' 'INFO' 'nicht eingerichtet'; return }
    $i = $t | Get-ScheduledTaskInfo
    Add-Result 'D' 'Autostart' 'OK' ("Status {0}, letzter Lauf {1}, Ergebnis {2}" -f $t.State, $i.LastRunTime, $i.LastTaskResult)
    $log = Join-Path $script:InstallDir 'AutoGuard.log'
    if (Test-Path -LiteralPath $log) { Get-Content -LiteralPath $log -Tail 15 | ForEach-Object { Write-Line "   $_" DarkGray } }
} -InCheck

Register-Action 'D3' 'D' 'Autostart entfernen' 'repair' {
    Unregister-ScheduledTask -TaskName $script:TaskName -TaskPath '\2H4Y\' -Confirm:$false -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $script:InstallDir -Recurse -Force -ErrorAction SilentlyContinue
    Add-Result 'D' 'Autostart' 'OK' 'entfernt'
}

# ---------------------------------------------------------------- E Update
function Get-RemoteText([string]$Url) {
    # GitHub liefert .sha256 als application/octet-stream -> Content ist dann ein Byte-Array
    $c = (Invoke-WebRequest -Uri $Url -UseBasicParsing -ErrorAction Stop).Content
    if ($c -is [byte[]]) { return [Text.Encoding]::UTF8.GetString($c) }
    return [string]$c
}

function Get-LatestRelease {
    $h = @{ 'User-Agent' = '2H4Y-StickDoc'; 'Accept' = 'application/vnd.github+json' }
    $rel = Invoke-RestMethod -Uri "https://api.github.com/repos/$($script:UpdateRepo)/releases?per_page=50" -Headers $h -TimeoutSec 8 -ErrorAction Stop
    $best = $null
    foreach ($r in $rel) {
        if ($r.draft -or -not $r.tag_name.StartsWith($script:UpdatePrefix)) { continue }
        $v = $r.tag_name.Substring($script:UpdatePrefix.Length)
        try { $vv = [version]$v } catch { continue }
        if (-not $best -or $vv -gt $best.V) { $best = [pscustomobject]@{ V = $vv; Release = $r } }
    }
    return $best
}

function Test-UpdateQuiet {
    try {
        $b = Get-LatestRelease
        if ($b -and $b.V -gt [version]$script:Version) { return $b.V.ToString() }
    } catch {}
    return $null
}

Register-Action 'E1' 'E' 'Nach Updates suchen und installieren' 'repair' {
    try { $b = Get-LatestRelease } catch { Add-Result 'E' 'Update' 'FAIL' "GitHub nicht erreichbar: $($_.Exception.Message)"; return }
    if (-not $b) { Add-Result 'E' 'Update' 'INFO' 'noch keine Version auf GitHub'; return }
    if ($b.V -le [version]$script:Version) { Add-Result 'E' 'Update' 'OK' "aktuell (v$($script:Version))"; return }
    Write-Line "  Neue Version v$($b.V):" Magenta
    ($b.Release.body -split "`r?`n") | Select-Object -First 15 | ForEach-Object { Write-Line "   $_" Gray }
    if (-not (Confirm-Step "Jetzt auf v$($b.V) aktualisieren? (Einstellungen bleiben)")) { return }
    $zipA = $b.Release.assets | Where-Object { $_.name -like '*.zip' } | Select-Object -First 1
    $shaA = $b.Release.assets | Where-Object { $_.name -like '*.sha256' } | Select-Object -First 1
    if (-not $zipA -or -not $shaA) { Add-Result 'E' 'Update' 'FAIL' 'Release unvollstaendig'; return }
    $tmp = Join-Path $env:TEMP ("stickdoc-upd-" + [guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $tmp | Out-Null
    try {
        $zip = Join-Path $tmp $zipA.name
        Invoke-WebRequest -Uri $zipA.browser_download_url -OutFile $zip -UseBasicParsing -ErrorAction Stop
        $want = (Get-RemoteText $shaA.browser_download_url).Trim().Split(' ')[0].ToLower()
        $have = (Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash.ToLower()
        if ($want -ne $have) { Add-Result 'E' 'Update' 'FAIL' 'Pruefsumme falsch - abgebrochen, nichts geaendert'; return }
        Expand-Archive -LiteralPath $zip -DestinationPath (Join-Path $tmp 'x') -Force
        $src = Join-Path $tmp 'x'
        Get-ChildItem -LiteralPath $src -Recurse -File | Unblock-File -ErrorAction SilentlyContinue
        # alles kopieren ausser der eigenen config.json
        Get-ChildItem -LiteralPath $src -Recurse -File | ForEach-Object {
            $rel = $_.FullName.Substring($src.Length).TrimStart('\')
            if ($rel -ieq '2H4Y\WIN\config.json' -and (Test-Path -LiteralPath $script:ConfigPath)) { return }
            $dst = Join-Path $script:StickRoot $rel
            New-Item -ItemType Directory -Force -Path (Split-Path $dst) | Out-Null
            Copy-Item -LiteralPath $_.FullName -Destination $dst -Force
        }
        # neue Schalter in die eigene Konfiguration uebernehmen
        Save-Config (Read-Config)
        # installierten Autostart mitziehen
        if (Test-Path -LiteralPath (Join-Path $script:InstallDir 'AutoGuard.ps1')) {
            Copy-Item -LiteralPath (Join-Path $script:Here 'AutoGuard.ps1') -Destination $script:InstallDir -Force
            Copy-Item -LiteralPath (Join-Path $script:Here 'VERSION') -Destination $script:InstallDir -Force
        }
        Add-Result 'E' 'Update' 'OK' "auf v$($b.V) aktualisiert - StickDoc bitte neu starten"
        $script:Restart = $true
    } catch { Add-Result 'E' 'Update' 'FAIL' $_.Exception.Message }
    finally { Remove-Item -LiteralPath $tmp -Recurse -Force -ErrorAction SilentlyContinue }
}

# ---------------------------------------------------------------- W Windows 10
# Installationsstick (bootfaehig, mit Autoskript) + Rueckkehr von Windows 11 auf 10

$script:Win10Keys = @{                      # generische Installationsschluessel von Microsoft (aktivieren nichts, waehlen nur die Edition)
    'Pro'  = 'VK7JG-NPHTM-C97JM-9MPGT-3V66T'
    'Home' = 'YTMG3-N6DKC-DKB77-7M9GH-8HVX7'
}
$script:Win10Items = @('boot','efi','sources','support','bootmgr','bootmgr.efi','setup.exe','autounattend.xml')

function Get-CurrentEdition {
    $e = (Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion' -ErrorAction SilentlyContinue).EditionID
    if ($e -match '^Core') { return 'Home' }
    return 'Pro'
}

function Get-StickInfo {
    $dl = $script:StickRoot.Substring(0, 1)
    $vol = Get-Volume -DriveLetter $dl -ErrorAction SilentlyContinue
    $part = Get-Partition -DriveLetter $dl -ErrorAction SilentlyContinue
    $disk = $null; if ($part) { $disk = $part | Get-Disk -ErrorAction SilentlyContinue }
    return [pscustomobject]@{ Letter = $dl; Volume = $vol; Partition = $part; Disk = $disk }
}

function Select-IsoFile {
    if ($script:IsoArg) { return $script:IsoArg }
    $cand = @()
    foreach ($p in @((Join-Path $script:StickRoot '2H4Y\ISO'), "$env:USERPROFILE\Downloads", "$env:USERPROFILE\Desktop")) {
        $cand += @(Get-ChildItem -LiteralPath $p -Filter *.iso -File -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending)
    }
    if ($cand.Count) {
        Write-Line '  Gefundene ISO-Dateien:' Cyan
        for ($i = 0; $i -lt [math]::Min($cand.Count, 9); $i++) { Write-Line ("   [{0}] {1}  ({2:N1} GB)" -f ($i + 1), $cand[$i].FullName, ($cand[$i].Length / 1GB)) White }
    }
    Write-Line '   [D] Datei auswaehlen ...' White
    $a = Read-Host '  Auswahl'
    $n = 0
    if ([int]::TryParse($a, [ref]$n) -and $n -ge 1 -and $n -le $cand.Count) { return $cand[$n - 1].FullName }
    if ($a -match '^[dD]') {
        Add-Type -AssemblyName System.Windows.Forms
        $dlg = New-Object System.Windows.Forms.OpenFileDialog
        $dlg.Filter = 'Windows-ISO (*.iso)|*.iso'
        $dlg.Title = 'Windows-10-ISO waehlen'
        if ($dlg.ShowDialog() -eq 'OK') { return $dlg.FileName }
    }
    return $null
}

Register-Action 'W1' 'W' 'Vorbereitung: Lizenz, Edition, BitLocker, Festplatten' 'info' {
    $cv = Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion'
    $build = [int]$cv.CurrentBuildNumber
    $name = if ($build -ge 22000) { 'Windows 11' } else { 'Windows 10' }
    Add-Result 'W' 'Installiert' 'INFO' ("{0} {1} ({2}, Build {3})" -f $name, $cv.EditionID, $cv.DisplayVersion, $build)
    Add-Result 'W' 'Passende Win10-Edition' 'INFO' ("Windows 10 {0} - dann aktiviert die digitale Lizenz von allein" -f (Get-CurrentEdition))
    $lic = Get-CimInstance SoftwareLicensingProduct -Filter "PartialProductKey IS NOT NULL AND Name LIKE 'Windows%'" -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($lic) { Add-Result 'W' 'Aktivierung' $(if ($lic.LicenseStatus -eq 1) {'OK'} else {'WARN'}) $(if ($lic.LicenseStatus -eq 1) {'aktiviert - Lizenz haengt an der Hardware'} else {"nicht aktiviert (Status $($lic.LicenseStatus))"}) }
    $oem = (Get-CimInstance SoftwareLicensingService -ErrorAction SilentlyContinue).OA3xOriginalProductKeyDescription
    if ($oem) { Add-Result 'W' 'Schluessel im BIOS' 'OK' "$oem - wird automatisch genutzt" }
    foreach ($b in @(Get-BitLockerVolume -ErrorAction SilentlyContinue | Where-Object { $_.ProtectionStatus -eq 'On' })) {
        Add-Result 'W' "BitLocker $($b.MountPoint)" 'WARN' 'verschluesselt - bei Neuinstallation sind die Daten weg; vorher sichern'
    }
    $fw = $env:firmware_type
    $sb = $null; try { $sb = Confirm-SecureBootUEFI -ErrorAction Stop } catch {}
    Add-Result 'W' 'Start-Modus' 'INFO' ("{0}, Secure Boot {1} - der Win10-Stick startet in beiden Faellen" -f $fw, $(if ($sb) {'an'} elseif ($sb -eq $false) {'aus'} else {'unbekannt'}))
    foreach ($d in Get-Disk | Sort-Object Number) {
        $st = 'INFO'; $hint = ''
        if ($d.BusType -ne 'USB' -and $d.IsBoot) { $st = 'WARN'; $hint = '  <= HIER ist Windows drauf: in der Setup-Partitionsauswahl die Partitionen dieses Datentraegers loeschen' }
        Add-Result 'W' ("Datentraeger {0}" -f $d.Number) $st ("{0}, {1:N0} GB, {2}{3}" -f $d.FriendlyName, ($d.Size / 1GB), $d.BusType, $hint)
    }
    $uw = Get-NativeOutput 'dism.exe' @('/Online', '/Get-OSUninstallWindow')
    if ($LASTEXITCODE -eq 0 -and $build -ge 22000) { Add-Result 'W' 'Rueckkehr zu Windows 10' 'OK' 'moeglich ohne Neuinstallation - Aktion "Zurueck zu Windows 10"' }
    Add-Result 'W' 'Sicherheitsupdates Win10' 'INFO' 'Nach der Installation unter Windows Update fuer "Erweiterte Sicherheitsupdates (ESU)" anmelden - sonst keine Sicherheitsupdates mehr'
} -InCheck

Register-Action 'W2' 'W' 'Windows-10-ISO von Microsoft holen (Media Creation Tool)' 'repair' {
    $dir = Join-Path $env:TEMP '2H4Y-MCT'; New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $exe = Join-Path $dir 'MediaCreationTool.exe'
    try {
        $pp = $ProgressPreference; $ProgressPreference = 'SilentlyContinue'
        Invoke-WebRequest -Uri 'https://go.microsoft.com/fwlink/?LinkId=691209' -OutFile $exe -UseBasicParsing -ErrorAction Stop
        $ProgressPreference = $pp
    } catch { Add-Result 'W' 'Media Creation Tool' 'FAIL' "Download: $($_.Exception.Message)"; return }
    $sig = Get-AuthenticodeSignature -LiteralPath $exe
    if ($sig.Status -ne 'Valid' -or $sig.SignerCertificate.Subject -notmatch 'O=Microsoft Corporation') {
        Remove-Item -LiteralPath $exe -Force; Add-Result 'W' 'Media Creation Tool' 'FAIL' 'Signatur NICHT von Microsoft - geloescht'; return
    }
    Add-Result 'W' 'Media Creation Tool' 'OK' 'Microsoft-Signatur gueltig'
    $ed = if ((Get-CurrentEdition) -eq 'Home') { 'Core' } else { 'Professional' }
    Write-Warn 'Im Tool waehlen: "Installationsmedien fuer einen anderen PC" > "ISO-Datei" > in Downloads speichern.'
    Write-Warn 'NICHT "USB-Speicherstick" waehlen - das wuerde diesen Stick samt StickDoc loeschen.'
    Start-Process -FilePath $exe -ArgumentList @('/Eula', 'Accept', '/Retail', '/MediaArch', 'x64', '/MediaLangCode', 'de-DE', '/MediaEdition', $ed) -Wait
    $iso = Get-ChildItem "$env:USERPROFILE\Downloads", "$env:USERPROFILE\Desktop" -Filter *.iso -File -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($iso -and $iso.LastWriteTime -gt (Get-Date).AddHours(-3)) { Add-Result 'W' 'Windows-10-ISO' 'OK' $iso.FullName }
    else { Add-Result 'W' 'Windows-10-ISO' 'INFO' 'keine neue ISO gefunden - beim naechsten Schritt Datei selbst auswaehlen' }
}

function Get-Win10IsoLink([string]$Lang = 'German', [string]$Locale = 'de-DE') {
    # wie Fido (pbatard/Fido): Sitzung anmelden, SKU der Sprache holen, 64-Bit-Link (24 h gueltig)
    $ua = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36'
    $sid = [guid]::NewGuid().ToString()
    $prof = '606624d44113'
    try { Invoke-WebRequest -Uri "https://vlscppe.microsoft.com/tags?org_id=y6jn8c31&session_id=$sid" -UserAgent $ua -UseBasicParsing -TimeoutSec 20 | Out-Null } catch {}
    try {
        $js = (Invoke-WebRequest -Uri "https://ov-df.microsoft.com/mdt.js?instanceId=560dc9f3-1aa5-4a2f-b63c-9e18f8d0e175&PageId=si&session_id=$sid" -UserAgent $ua -UseBasicParsing -TimeoutSec 20).Content
        $w = [regex]::Match($js, '[?&]w=([A-F0-9]+)').Groups[1].Value
        $rt = [regex]::Match($js, 'rticks="\+?(\d+)').Groups[1].Value
        if ($w -and $rt) { Invoke-WebRequest -Uri ("https://ov-df.microsoft.com/?session_id=$sid&CustomerId=560dc9f3-1aa5-4a2f-b63c-9e18f8d0e175&PageId=si&w=$w&mdt=" + [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds() + "&rticks=$rt") -UserAgent $ua -UseBasicParsing -TimeoutSec 20 | Out-Null }
    } catch {}
    $sku = $null
    foreach ($try in 1..3) {
        try {
            $r = Invoke-RestMethod -Uri "https://www.microsoft.com/software-download-connector/api/getskuinformationbyproductedition?profile=$prof&productEditionId=2618&SKU=undefined&friendlyFileName=undefined&Locale=$Locale&sessionID=$sid" -UserAgent $ua -TimeoutSec 30
            $sku = $r.Skus | Where-Object { $_.Language -eq $Lang } | Select-Object -First 1
            if ($sku) { break }
        } catch {}
        Start-Sleep 2
    }
    if (-not $sku) { throw 'Microsoft liefert keine Sprachliste (Sperre gegen Automaten?)' }
    $r = Invoke-RestMethod -Uri "https://www.microsoft.com/software-download-connector/api/GetProductDownloadLinksBySku?profile=$prof&productEditionId=undefined&SKU=$($sku.Id)&friendlyFileName=undefined&Locale=$Locale&sessionID=$sid" -UserAgent $ua -Headers @{ Referer = 'https://www.microsoft.com/de-de/software-download/windows10ISO' } -TimeoutSec 30
    if ($r.PSObject.Properties.Name -contains 'Errors' -and $r.Errors) { throw ('Microsoft: ' + (($r.Errors | ForEach-Object { $_.Value }) -join ' ')) }
    $o = $r.ProductDownloadOptions | Where-Object { $_.Uri -match 'x64' } | Select-Object -First 1
    if (-not $o) { throw 'kein 64-Bit-Link in der Antwort' }
    return $o.Uri
}

Register-Action 'W7' 'W' 'Windows-10-ISO automatisch laden (direkt von Microsoft, ohne Tool)' 'repair' {
    $dst = Join-Path "$env:USERPROFILE\Downloads" 'Win10_22H2_German_x64.iso'
    if ((Test-Path -LiteralPath $dst) -and (Get-Item -LiteralPath $dst).Length -gt 3GB) { Add-Result 'W' 'Windows-10-ISO' 'OK' "schon da: $dst"; return }
    $free = (Get-PSDrive -Name ($env:USERPROFILE.Substring(0, 1))).Free
    if ($free -lt 8GB) { Add-Result 'W' 'Windows-10-ISO' 'FAIL' ("zu wenig Platz auf Laufwerk {0}: ({1:N1} GB frei, 8 GB noetig)" -f $env:USERPROFILE.Substring(0, 1), ($free / 1GB)); return }
    Write-Info 'frage bei Microsoft nach dem Download-Link (Windows 10 22H2, Deutsch, 64 Bit) ...'
    try { $url = Get-Win10IsoLink } catch {
        Add-Result 'W' 'Download-Link' 'FAIL' ("{0} - Ersatz: Aktion 'ISO von Microsoft holen (Media Creation Tool)'" -f $_.Exception.Message); return
    }
    Add-Result 'W' 'Download-Link' 'OK' 'von Microsoft erhalten (24 h gueltig)'
    Write-Info 'lade ca. 6 GB - je nach Leitung 10-60 Minuten ...'
    $part = "$dst.part"
    try {
        Import-Module BitsTransfer -ErrorAction Stop
        Start-BitsTransfer -Source $url -Destination $part -DisplayName '2H4Y Windows 10' -Priority Foreground -ErrorAction Stop
    } catch {
        Write-Warn "BITS nicht moeglich ($($_.Exception.Message)) - normaler Download"
        try {
            $pp = $ProgressPreference; $ProgressPreference = 'SilentlyContinue'
            Invoke-WebRequest -Uri $url -OutFile $part -UseBasicParsing -ErrorAction Stop
            $ProgressPreference = $pp
        } catch { Add-Result 'W' 'Download' 'FAIL' $_.Exception.Message; return }
    }
    if ((Get-Item -LiteralPath $part).Length -lt 3GB) { Add-Result 'W' 'Download' 'FAIL' 'Datei zu klein - Download kaputt'; return }
    Move-Item -LiteralPath $part -Destination $dst -Force
    try { $m = Mount-DiskImage -ImagePath $dst -PassThru -ErrorAction Stop; $ok = Test-Path -LiteralPath ((($m | Get-Volume).DriveLetter) + ':\sources\boot.wim'); Dismount-DiskImage -ImagePath $dst | Out-Null } catch { $ok = $false }
    if (-not $ok) { Add-Result 'W' 'Windows-10-ISO' 'FAIL' 'ISO laesst sich nicht oeffnen - geloescht'; Remove-Item -LiteralPath $dst -Force; return }
    Add-Result 'W' 'Windows-10-ISO' 'OK' $dst
}

function Write-Autounattend([string]$Path, [string]$Edition) {
    $key = $script:Win10Keys[$Edition]
    $intl = @'
      <InputLocale>0407:00000407</InputLocale>
      <SystemLocale>de-DE</SystemLocale>
      <UILanguage>de-DE</UILanguage>
      <UserLocale>de-DE</UserLocale>
'@
    $ns = 'xmlns:wcm="http://schemas.microsoft.com/WMIConfig/2002/State" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"'
    $cmp = 'processorArchitecture="amd64" publicKeyToken="31bf3856ad364e35" language="neutral" versionScope="nonSxS"'
    $xml = @"
<?xml version="1.0" encoding="utf-8"?>
<!-- 2H4Y // STICKDOC - Windows 10 $Edition Autoskript. Datentraeger-Auswahl bleibt bewusst manuell (Schutz gegen Loeschen der falschen Platte). -->
<unattend xmlns="urn:schemas-microsoft-com:unattend">
  <settings pass="windowsPE">
    <component name="Microsoft-Windows-International-Core-WinPE" $cmp $ns>
      <SetupUILanguage><UILanguage>de-DE</UILanguage></SetupUILanguage>
$intl    </component>
    <component name="Microsoft-Windows-Setup" $cmp $ns>
      <UserData>
        <AcceptEula>true</AcceptEula>
        <ProductKey><Key>$key</Key><WillShowUI>OnError</WillShowUI></ProductKey>
      </UserData>
      <ImageInstall>
        <OSImage>
          <InstallFrom><MetaData wcm:action="add"><Key>/IMAGE/INDEX</Key><Value>1</Value></MetaData></InstallFrom>
          <WillShowUI>OnError</WillShowUI>
        </OSImage>
      </ImageInstall>
      <DiskConfiguration><WillShowUI>Always</WillShowUI></DiskConfiguration>
      <RunSynchronous>
        <RunSynchronousCommand wcm:action="add">
          <Order>1</Order>
          <Description>2H4Y Vollautomatik (nur fuer den vorbereiteten PC)</Description>
          <Path>cmd /c "for %d in (C D E F G H I J K L M N O P Q R S T U V W X Y Z) do @if exist %d:\2H4Y\WIN10\autoinstall.cmd call %d:\2H4Y\WIN10\autoinstall.cmd %d"</Path>
        </RunSynchronousCommand>
      </RunSynchronous>
    </component>
  </settings>
  <settings pass="specialize">
    <component name="Microsoft-Windows-Shell-Setup" $cmp $ns>
      <TimeZone>W. Europe Standard Time</TimeZone>
    </component>
  </settings>
  <settings pass="oobeSystem">
    <component name="Microsoft-Windows-International-Core" $cmp $ns>
$intl    </component>
    <component name="Microsoft-Windows-Shell-Setup" $cmp $ns>
      <OOBE>
        <HideEULAPage>true</HideEULAPage>
        <HideOEMRegistrationScreen>true</HideOEMRegistrationScreen>
        <HideOnlineAccountScreens>true</HideOnlineAccountScreens>
        <ProtectYourPC>3</ProtectYourPC>
      </OOBE>
      <FirstLogonCommands>
        <SynchronousCommand wcm:action="add">
          <Order>1</Order>
          <Description>2H4Y StickDoc nach der Installation</Description>
          <CommandLine>cmd /c "for %d in (D E F G H I J K L M N O P Q R S T U V W X Y Z) do @if exist %d:\2H4Y\WIN10\NachInstallation.cmd call %d:\2H4Y\WIN10\NachInstallation.cmd %d"</CommandLine>
        </SynchronousCommand>
        <SynchronousCommand wcm:action="add">
          <Order>2</Order>
          <Description>2H4Y Dev: Visual Studio einrichten, falls eingeschaltet</Description>
          <CommandLine>cmd /c if exist %WINDIR%\Setup\Scripts\2H4Y-Dev.txt start "2H4Y Dev" powershell.exe -NoProfile -ExecutionPolicy Bypass -File %WINDIR%\Setup\Scripts\2H4Y-Dev.ps1 -Auto</CommandLine>
        </SynchronousCommand>
      </FirstLogonCommands>
    </component>
  </settings>
</unattend>
"@
    [IO.File]::WriteAllText($Path, $xml, (New-Object Text.UTF8Encoding($false)))
}

function Write-PostInstall([string]$Dir) {
    New-Item -ItemType Directory -Force -Path $Dir | Out-Null
    $cmd = @(
        '@echo off'
        'rem 2H4Y // STICKDOC - laeuft einmal nach der ersten Anmeldung im neuen Windows 10'
        'start "" ms-settings:windowsupdate'
        'powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%1:\2H4Y\WIN\StickDoc.ps1" -Run Check'
    ) -join "`r`n"
    [IO.File]::WriteAllText((Join-Path $Dir 'NachInstallation.cmd'), $cmd + "`r`n", [Text.Encoding]::ASCII)
}

# ---------------------------------------------------------------- Vollautomatik
# Bindet die Installation an EINE Festplatte (per Datentraeger-Kennung, nicht per Nummer).
# Im Windows-Setup sucht autoinstall.cmd genau diese Platte; findet es sie nicht, laeuft das normale Setup.
function Get-DiskIdString($disk) {
    if ($disk.PartitionStyle -eq 'GPT' -and $disk.Guid) { return $disk.Guid.ToUpper() }
    if ($disk.PartitionStyle -eq 'MBR' -and $disk.Signature) { return ('{0:X8}' -f [uint32]$disk.Signature) }
    return $null
}

function Write-FullAuto([string]$Root, [string]$Edition, $Disk) {
    $dir = Join-Path $Root '2H4Y\WIN10'
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $id = Get-DiskIdString $Disk
    if (-not $id) { throw "Zielplatte $($Disk.Number) hat keine Kennung (nicht initialisiert)" }
    Remove-Item -LiteralPath (Join-Path $dir 'target.done') -Force -ErrorAction SilentlyContinue
    [IO.File]::WriteAllText((Join-Path $dir 'target.txt'), $id + "`r`n", [Text.Encoding]::ASCII)
    [IO.File]::WriteAllText((Join-Path $dir 'target-info.txt'), ("{0} | {1} | {2:N0} GB | Datentraeger {3} | {4} | {5}`r`n" -f $env:COMPUTERNAME, $Disk.FriendlyName, ($Disk.Size / 1GB), $Disk.Number, $id, (Get-Date -Format 'yyyy-MM-dd HH:mm')), [Text.Encoding]::ASCII)
    $cmd = @'
@echo off
rem 2H4Y // VOLLAUTOMATIK - laeuft im Windows-Setup vor der Partitionsauswahl.
rem Nur wenn die vorbereitete Zielplatte (2H4Y\WIN10\target.txt) gefunden wird - sonst normales Setup.
setlocal EnableExtensions EnableDelayedExpansion
if "%~1"=="" exit /b 0
set "S=%~1:"
set "D=%S%\2H4Y\WIN10"
if not exist "%D%\target.txt" exit /b 0
set /p TID=<"%D%\target.txt"
set "LOG=%D%\autoinstall.log"
set "T=%TEMP%"
if not defined T set "T=X:\Windows\Temp"
>>"%LOG%" echo %date% %time% Start, gesuchte Kennung %TID%
cls
echo.
echo   2H4Y // VOLLAUTOMATIK  -  2HARD4YOU // MITTELTHUERINGEN 777
echo   =========================================================
echo   Suche die vorbereitete Festplatte (Kennung %TID%) ...
set "TN="
for /L %%n in (0,1,15) do (
  if not defined TN (
    > "%T%\h4y-dd.txt" (echo select disk %%n& echo detail disk)
    diskpart /s "%T%\h4y-dd.txt" > "%T%\h4y-ddo.txt" 2>&1
    findstr /i /c:"%TID%" "%T%\h4y-ddo.txt" >nul && set "TN=%%n"
  )
)
if not defined TN (
  echo   Nicht gefunden - das ist ein anderer PC. Es folgt das normale Setup ^(Partitionen von Hand^).
  >>"%LOG%" echo %date% %time% Zielplatte nicht gefunden - normales Setup
  ping -n 8 127.0.0.1 >nul
  exit /b 0
)
dism /English /? >nul 2>&1 || (echo   DISM fehlt - normales Setup.& >>"%LOG%" echo %date% %time% DISM fehlt& ping -n 8 127.0.0.1 >nul& exit /b 0)
set "FW=UEFI"
if not defined H4Y_TEST wpeutil UpdateBootInfo >nul 2>&1
for /f "tokens=3" %%a in ('reg query HKLM\System\CurrentControlSet\Control /v PEFirmwareType 2^>nul ^| find "PEFirmwareType"') do if "%%a"=="0x1" set "FW=BIOS"
if defined H4Y_FW set "FW=%H4Y_FW%"
echo.
echo   ###############################################################
echo   #  ACHTUNG: Datentraeger %TN% wird KOMPLETT GELOESCHT und         #
echo   #  Windows 10 automatisch installiert  (%FW%-Modus).            #
echo   #  ABBRECHEN: PC JETZT ausschalten  (20 Sekunden)              #
echo   ###############################################################
set "W=20"
if defined H4Y_TEST set "W=1"
ping -n %W% 127.0.0.1 >nul
>>"%LOG%" echo %date% %time% Datentraeger %TN% gefunden, %FW%, loesche
set "SL="
for %%l in (R Q P O N M) do if not defined SL if not exist %%l:\ set "SL=%%l"
set "WL="
for %%l in (W V U T K J) do if not defined WL if not exist %%l:\ set "WL=%%l"
> "%T%\h4y-dp.txt" (
  echo select disk %TN%
  echo clean
  if "%FW%"=="UEFI" (
    echo convert gpt
    echo create partition efi size=300
    echo format quick fs=fat32 label="System"
    echo assign letter=%SL%
    echo create partition msr size=16
  ) else (
    echo convert mbr
    echo create partition primary size=500
    echo format quick fs=ntfs label="System"
    echo active
    echo assign letter=%SL%
  )
  echo create partition primary
  echo format quick fs=ntfs label="Windows"
  echo assign letter=%WL%
  echo exit
)
echo   Partitioniere ...
diskpart /s "%T%\h4y-dp.txt" >>"%LOG%" 2>&1
if not exist %WL%:\ (echo   FEHLER beim Partitionieren - siehe 2H4Y\WIN10\autoinstall.log& ping -n 30 127.0.0.1 >nul& exit /b 0)
set /p IDX=<"%D%\index.txt"
if not defined IDX set "IDX=1"
echo   Installiere Windows 10 (das dauert 10-30 Minuten) ...
if exist "%S%\sources\install.swm" (
  dism /Apply-Image /ImageFile:"%S%\sources\install.swm" /SWMFile:"%S%\sources\install*.swm" /Index:%IDX% /ApplyDir:%WL%:\
) else (
  dism /Apply-Image /ImageFile:"%S%\sources\install.wim" /Index:%IDX% /ApplyDir:%WL%:\
)
if errorlevel 1 (>>"%LOG%" echo %date% %time% DISM Fehler !errorlevel!& echo   FEHLER beim Entpacken - siehe Protokoll& ping -n 30 127.0.0.1 >nul& exit /b 0)
if not defined H4Y_TEST (
  %WL%:\Windows\System32\bcdboot.exe %WL%:\Windows /s %SL%: /f %FW% /l de-DE >>"%LOG%" 2>&1 || (>>"%LOG%" echo %date% %time% bcdboot Fehler& echo   FEHLER beim Startbereich& ping -n 30 127.0.0.1 >nul& exit /b 0)
)
mkdir %WL%:\Windows\Panther 2>nul
copy /y "%D%\postapply.xml" %WL%:\Windows\Panther\unattend.xml >nul
rem Schleifenschutz: nur einmal pro Vorbereitung
ren "%D%\target.txt" target.done
del "%S%\2H4Y\WINLOAD\ready" 2>nul
>>"%LOG%" echo %date% %time% FERTIG Datentraeger %TN%
echo.
echo   FERTIG.  Stick jetzt ABZIEHEN - der PC startet in 15 Sekunden neu
echo   und richtet Windows 10 von allein ein.
if defined H4Y_TEST exit /b 0
ping -n 16 127.0.0.1 >nul
wpeutil reboot
'@
    [IO.File]::WriteAllText((Join-Path $dir 'autoinstall.cmd'), ($cmd -replace "`r?`n", "`r`n"), [Text.Encoding]::ASCII)
    [IO.File]::WriteAllText((Join-Path $dir 'index.txt'), "1`r`n", [Text.Encoding]::ASCII)
    # Einstellungen fuer das fertig entpackte Windows (statt Setup-Phase)
    $key = $script:Win10Keys[$Edition]
    $intl = "      <InputLocale>0407:00000407</InputLocale>`r`n      <SystemLocale>de-DE</SystemLocale>`r`n      <UILanguage>de-DE</UILanguage>`r`n      <UserLocale>de-DE</UserLocale>`r`n"
    $ns = 'xmlns:wcm="http://schemas.microsoft.com/WMIConfig/2002/State" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"'
    $cmp = 'processorArchitecture="amd64" publicKeyToken="31bf3856ad364e35" language="neutral" versionScope="nonSxS"'
    $x = @"
<?xml version="1.0" encoding="utf-8"?>
<!-- 2H4Y // VOLLAUTOMATIK - Einstellungen nach dem Entpacken (Windows 10 $Edition) -->
<unattend xmlns="urn:schemas-microsoft-com:unattend">
  <settings pass="specialize">
    <component name="Microsoft-Windows-Shell-Setup" $cmp $ns>
      <ComputerName>*</ComputerName>
      <ProductKey>$key</ProductKey>
      <TimeZone>W. Europe Standard Time</TimeZone>
    </component>
    <component name="Microsoft-Windows-International-Core" $cmp $ns>
$intl    </component>
  </settings>
  <settings pass="oobeSystem">
    <component name="Microsoft-Windows-International-Core" $cmp $ns>
$intl    </component>
    <component name="Microsoft-Windows-Shell-Setup" $cmp $ns>
      <OOBE>
        <HideEULAPage>true</HideEULAPage>
        <HideOEMRegistrationScreen>true</HideOEMRegistrationScreen>
        <HideOnlineAccountScreens>true</HideOnlineAccountScreens>
        <ProtectYourPC>3</ProtectYourPC>
      </OOBE>
      <FirstLogonCommands>
        <SynchronousCommand wcm:action="add">
          <Order>1</Order>
          <Description>2H4Y StickDoc nach der Installation</Description>
          <CommandLine>cmd /c "for %d in (D E F G H I J K L M N O P Q R S T U V W X Y Z) do @if exist %d:\2H4Y\WIN10\NachInstallation.cmd call %d:\2H4Y\WIN10\NachInstallation.cmd %d"</CommandLine>
        </SynchronousCommand>
        <SynchronousCommand wcm:action="add">
          <Order>2</Order>
          <Description>2H4Y Dev: Visual Studio einrichten, falls eingeschaltet</Description>
          <CommandLine>cmd /c if exist %WINDIR%\Setup\Scripts\2H4Y-Dev.txt start "2H4Y Dev" powershell.exe -NoProfile -ExecutionPolicy Bypass -File %WINDIR%\Setup\Scripts\2H4Y-Dev.ps1 -Auto</CommandLine>
        </SynchronousCommand>
      </FirstLogonCommands>
    </component>
  </settings>
</unattend>
"@
    [IO.File]::WriteAllText((Join-Path $dir 'postapply.xml'), ($x -replace "`r?`n", "`r`n"), (New-Object Text.UTF8Encoding($false)))
    return $id
}

Register-Action 'W3' 'W' 'Stick zum Windows-10-Installationsstick machen (bootfaehig + Autoskript)' 'repair' {
    $s = Get-StickInfo
    if (-not $s.Volume) { Add-Result 'W' 'Stick' 'FAIL' 'Stick-Laufwerk nicht gefunden'; return }
    $usbOk = ($s.Disk -and ($s.Disk.BusType -eq 'USB')) -or $env:STICKDOC_TEST -eq '1'
    if (-not $usbOk) { Add-Result 'W' 'Stick' 'FAIL' 'StickDoc laeuft nicht von einem USB-Stick - abgebrochen (Schutz der internen Platte)'; return }
    if ($s.Volume.FileSystem -ne 'FAT32') { Add-Result 'W' 'Stick' 'FAIL' "Dateisystem $($s.Volume.FileSystem) - UEFI startet nur von FAT32. Erst mit der App 2H4Y USB Format formatieren, StickDoc wieder draufkopieren."; return }
    if ($s.Volume.Size -lt 7GB) { Add-Result 'W' 'Stick' 'FAIL' 'mindestens 8 GB noetig'; return }

    $iso = Select-IsoFile
    if (-not $iso -or -not (Test-Path -LiteralPath $iso)) { Add-Result 'W' 'ISO' 'INFO' 'keine ISO gewaehlt - erst "Windows-10-ISO holen"'; return }

    $edition = if ($script:EditionArg) { $script:EditionArg } else { Get-CurrentEdition }
    if (-not $script:AutoYes) {
        $a = Read-Host "  Edition: [P]ro oder [H]ome? (Enter = $edition, passend zur Lizenz dieses PCs)"
        if ($a -match '^[pP]') { $edition = 'Pro' } elseif ($a -match '^[hH]') { $edition = 'Home' }
    }

    $mounted = $null; $src = $iso; $tmpWim = $null
    try {
        if ((Get-Item -LiteralPath $iso).PSIsContainer -eq $false) {
            $mounted = Mount-DiskImage -ImagePath $iso -PassThru -ErrorAction Stop
            $src = (($mounted | Get-Volume).DriveLetter + ':\')
        }
        $img = @('sources\install.wim', 'sources\install.esd') | ForEach-Object { Join-Path $src $_ } | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
        if (-not $img) { Add-Result 'W' 'ISO' 'FAIL' 'keine Windows-Installations-ISO (sources\install.wim/esd fehlt)'; return }
        $images = @(Get-WindowsImage -ImagePath $img -ErrorAction Stop)
        $pick = $images | Where-Object { $_.ImageName -match "Windows 10 $Edition$" } | Select-Object -First 1
        if (-not $pick -and $images.Count -eq 1) { $pick = $images[0] }
        if (-not $pick) { Add-Result 'W' 'ISO' 'FAIL' ("Edition Windows 10 $Edition nicht in der ISO (" + (($images | ForEach-Object ImageName) -join ', ') + ')'); return }
        $det = Get-WindowsImage -ImagePath $img -Index $pick.ImageIndex
        $bld = 0; if ($det.Version) { $bld = ([version]$det.Version).Build }
        if ($bld -ge 22000 -and $env:STICKDOC_TEST -ne '1') { Add-Result 'W' 'ISO' 'FAIL' "Das ist eine Windows-11-ISO (Build $bld) - bitte Windows 10 nehmen"; return }
        Add-Result 'W' 'ISO' 'OK' ("{0} (Build {1})" -f $pick.ImageName, $bld)

        $need = (Get-ChildItem -LiteralPath $src -Recurse -File | Measure-Object Length -Sum).Sum + 300MB
        if ($s.Volume.SizeRemaining -lt $need) { Add-Result 'W' 'Stick' 'FAIL' ("zu wenig Platz: {0:N1} GB frei, {1:N1} GB noetig" -f ($s.Volume.SizeRemaining / 1GB), ($need / 1GB)); return }
        if (-not (Confirm-Step "Windows-10-$Edition-Installation auf den Stick schreiben? StickDoc und Berichte bleiben drauf")) { return }

        $root = $script:StickRoot
        # 2H4Y System / WinLoader auf dem Stick: deren Startmenue bleibt, Windows-Setup wird eingehaengt
        $own = Test-Path -LiteralPath (Join-Path $root '2H4Y\BOOT\winloader.id')
        $shimBak = $null
        if ($own) {
            $shimBak = Join-Path $env:TEMP ('h4yshim-' + [guid]::NewGuid().ToString('N'))
            Copy-Item -LiteralPath (Join-Path $root 'EFI\BOOT\BOOTX64.EFI') -Destination $shimBak -Force
            Add-Result 'W' '2H4Y-Startmenue' 'INFO' 'bleibt - Windows-Setup wird dort eingehaengt'
        }
        # vorhandenen Boot-Doktor / alten Bootloader sichern
        elseif (Test-Path -LiteralPath (Join-Path $root 'EFI')) {
            $bk = Join-Path $root ('2H4Y\BOOT-BACKUP-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
            New-Item -ItemType Directory -Force -Path $bk | Out-Null
            foreach ($it in 'EFI', 'boot', 'syslinux', 'bootmgr', 'bootmgr.efi') {
                $p = Join-Path $root $it; if (Test-Path -LiteralPath $p) { Move-Item -LiteralPath $p -Destination $bk -Force }
            }
            Add-Result 'W' 'Alter Bootloader' 'INFO' "gesichert nach $bk (zurueck mit Aktion 'Windows-10-Teile entfernen')"
        }

        Write-Info 'kopiere Installationsdateien ...'
        $rs = $src.TrimEnd('\'); if ($rs -match '^[A-Za-z]:$') { $rs += '\.' }
        $rd = $root.TrimEnd('\'); if ($rd -match '^[A-Za-z]:$') { $rd += '\.' }
        & robocopy.exe $rs $rd /E /XF install.wim install.esd autorun.inf /R:1 /W:1 /NFL /NDL /NJH /NP | Out-Null
        $rcCopy = $LASTEXITCODE
        if ($own) {
            New-Item -ItemType Directory -Force -Path (Join-Path $root 'EFI\2H4Y') | Out-Null
            $winEfi = Join-Path $src 'efi\boot\bootx64.efi'
            if (Test-Path -LiteralPath $winEfi) { Copy-Item -LiteralPath $winEfi -Destination (Join-Path $root 'EFI\2H4Y\winsetup.efi') -Force }
            Copy-Item -LiteralPath $shimBak -Destination (Join-Path $root 'EFI\BOOT\BOOTX64.EFI') -Force
            Remove-Item -LiteralPath $shimBak -Force -ErrorAction SilentlyContinue
        }
        if ($rcCopy -ge 8) { Add-Result 'W' 'Kopieren' 'FAIL' "robocopy Fehler $rcCopy"; return }
        Get-ChildItem -LiteralPath $root -Recurse -Force -ErrorAction SilentlyContinue | Where-Object { $_.FullName -notmatch '\\2H4Y\\' -and ($_.Attributes -band [IO.FileAttributes]::ReadOnly) } | ForEach-Object { $_.Attributes = $_.Attributes -bxor [IO.FileAttributes]::ReadOnly }

        Write-Info "bereite Windows 10 $Edition vor (Export, bei Bedarf in 3,8-GB-Teile fuer FAT32) ..."
        $tmpWim = Join-Path $env:TEMP ('2h4y-install-' + [guid]::NewGuid().ToString('N') + '.wim')
        Export-WindowsImage -SourceImagePath $img -SourceIndex $pick.ImageIndex -DestinationImagePath $tmpWim -CompressionType max -ErrorAction Stop | Out-Null
        $dstSrc = Join-Path $root 'sources'
        Remove-Item -LiteralPath (Join-Path $dstSrc 'install.wim'), (Join-Path $dstSrc 'install.swm') -Force -ErrorAction SilentlyContinue
        Get-ChildItem -LiteralPath $dstSrc -Filter 'install*.swm' -ErrorAction SilentlyContinue | Remove-Item -Force
        if ((Get-Item -LiteralPath $tmpWim).Length -lt 3.95GB) {
            Copy-Item -LiteralPath $tmpWim -Destination (Join-Path $dstSrc 'install.wim') -Force
        } else {
            $rc = Invoke-Native 'dism.exe' @('/Split-Image', "/ImageFile:$tmpWim", "/SWMFile:$(Join-Path $dstSrc 'install.swm')", '/FileSize:3800')
            if ($rc -ne 0) { Add-Result 'W' 'Aufteilen' 'FAIL' "DISM Exitcode $rc"; return }
        }
        Add-Result 'W' 'Windows-Abbild' 'OK' "Windows 10 $Edition auf dem Stick"

        # BIOS/Legacy-Start zusaetzlich zu UEFI
        $bs = Join-Path $src 'boot\bootsect.exe'
        if ((Test-Path -LiteralPath $bs) -and $s.Disk.BusType -eq 'USB' -and -not $own) {
            $rc = Invoke-Native $bs @('/nt60', "$($s.Letter):", '/force', '/mbr')
            if ($s.Disk.PartitionStyle -eq 'MBR' -and $s.Partition) { Set-Partition -DriveLetter $s.Letter -IsActive $true -ErrorAction SilentlyContinue }
            Add-Result 'W' 'Startbereich (BIOS)' $(if ($rc -eq 0) {'OK'} else {'WARN'}) $(if ($rc -eq 0) {'BIOS- und UEFI-Start'} else {"bootsect Exitcode $rc - UEFI-Start geht trotzdem"})
        }

        Write-Autounattend (Join-Path $root 'autounattend.xml') $Edition
        Write-PostInstall (Join-Path $root '2H4Y\WIN10')
        # Vollautomatik nur fuer DIESEN PC (oder per -TargetDisk im Test)
        $fa = $script:FullAutoArg
        $tdisk = $null
        if ($script:TargetDiskArg -ge 0) { $tdisk = Get-Disk -Number $script:TargetDiskArg -ErrorAction SilentlyContinue }
        else { $tdisk = Get-Disk | Where-Object { $_.IsBoot -and $_.BusType -ne 'USB' } | Select-Object -First 1 }
        if (-not $fa -and -not $script:AutoYes -and $tdisk) {
            Write-Warn ("Vollautomatik: beim Start vom Stick wird an DIESEM PC die Platte '{0}' ({1:N0} GB) komplett geloescht und Windows ohne Klick installiert." -f $tdisk.FriendlyName, ($tdisk.Size / 1GB))
            $fa = Confirm-Step 'Vollautomatik fuer diesen PC einschalten? (Andere PCs: normales Setup)'
        }
        Remove-Item -LiteralPath (Join-Path $root '2H4Y\WIN10\target.txt') -Force -ErrorAction SilentlyContinue
        if ($fa) {
            if (-not $tdisk) { Add-Result 'W' 'Vollautomatik' 'FAIL' 'Zielplatte nicht gefunden' }
            else {
                try {
                    $tid = Write-FullAuto $root $Edition $tdisk
                    Add-Result 'W' 'Vollautomatik' 'OK' ("an fuer '{0}' ({1:N0} GB, Kennung {2}) - nur an diesem PC, einmalig" -f $tdisk.FriendlyName, ($tdisk.Size / 1GB), $tid)
                } catch { Add-Result 'W' 'Vollautomatik' 'FAIL' $_.Exception.Message }
            }
        }
        if ($own) { New-Item -ItemType Directory -Force -Path (Join-Path $root '2H4Y\WINLOAD') | Out-Null; Set-Content -LiteralPath (Join-Path $root '2H4Y\WINLOAD\ready') -Value 'von StickDoc' -Encoding ASCII }
        [xml](Get-Content -LiteralPath (Join-Path $root 'autounattend.xml') -Raw) | Out-Null
        Add-Result 'W' 'Autoskript' 'OK' 'autounattend.xml: Deutsch, Lizenzvertrag, Edition, Datenschutz und Online-Konto werden automatisch erledigt; nach dem ersten Anmelden laeuft der StickDoc-Check'
        @{ Edition = $Edition; Built = (Get-Date).ToString('o'); Iso = (Split-Path $iso -Leaf) } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $root '2H4Y\WIN10\stick.json') -Encoding UTF8
        Add-Result 'W' 'Fertig' 'OK' 'PC neu starten, Boot-Menue (F12/F11/Esc/F8), Stick waehlen. In der Partitionsauswahl die Partitionen der internen Platte loeschen, "Nicht zugewiesener Speicher" > Weiter.'
    } catch { Add-Result 'W' 'Windows-10-Stick' 'FAIL' $_.Exception.Message }
    finally {
        if ($mounted) { Dismount-DiskImage -ImagePath $iso -ErrorAction SilentlyContinue | Out-Null }
        if ($tmpWim) { Remove-Item -LiteralPath $tmpWim -Force -ErrorAction SilentlyContinue }
    }
}

Register-Action 'W4' 'W' 'Zurueck zu Windows 10 ohne Neuinstallation (innerhalb der Frist)' 'reboot' {
    $build = [int](Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion').CurrentBuildNumber
    if ($build -lt 22000) { Add-Result 'W' 'Rueckkehr' 'INFO' 'hier laeuft schon Windows 10'; return }
    $out = Get-NativeOutput 'dism.exe' @('/Online', '/Get-OSUninstallWindow')
    if ($LASTEXITCODE -ne 0) {
        Add-Result 'W' 'Rueckkehr' 'INFO' 'Frist abgelaufen oder Windows.old fehlt - dann Neuinstallation mit dem Windows-10-Stick'
        return
    }
    $days = ''; if ($out -match '(\d+)\s*$') { $days = $Matches[1] }
    Add-Result 'W' 'Rueckkehr' 'OK' "moeglich (Frist $days Tage). Dateien und die meisten Einstellungen bleiben, nach dem Upgrade installierte Programme muessen neu."
    Write-Warn 'Der PC startet gleich neu und stellt Windows 10 wieder her. Laptop ans Netzteil! Alles speichern.'
    if (-not (Confirm-Step 'Jetzt zu Windows 10 zurueckkehren?')) { return }
    Save-Report | Out-Null
    [void](Invoke-Native 'dism.exe' @('/Online', '/Initiate-OSUninstall', '/Quiet'))
}

Register-Action 'W5' 'W' 'Rueckkehr-Frist auf 60 Tage verlaengern (vorsorglich)' 'repair' {
    $out = Get-NativeOutput 'dism.exe' @('/Online', '/Get-OSUninstallWindow')
    if ($LASTEXITCODE -ne 0) { Add-Result 'W' 'Rueckkehr-Frist' 'INFO' 'keine Rueckkehr moeglich (kein frisches Upgrade)'; return }
    $rc = Invoke-Native 'dism.exe' @('/Online', '/Set-OSUninstallWindow', '/Value:60')
    Add-Result 'W' 'Rueckkehr-Frist' $(if ($rc -eq 0) {'OK'} else {'FAIL'}) $(if ($rc -eq 0) {'60 Tage ab dem Upgrade'} else {"Exitcode $rc"})
}

Register-Action 'W6' 'W' 'Windows-10-Teile vom Stick entfernen (Boot-Doktor zurueck)' 'repair' {
    $root = $script:StickRoot
    if (-not (Test-Path -LiteralPath (Join-Path $root 'sources\boot.wim')) -and -not (Test-Path -LiteralPath (Join-Path $root 'autounattend.xml'))) { Add-Result 'W' 'Entfernen' 'INFO' 'keine Windows-10-Installation auf dem Stick'; return }
    if (-not (Confirm-Step 'Windows-10-Installationsdateien vom Stick loeschen?')) { return }
    if (Test-Path -LiteralPath (Join-Path $root '2H4Y\BOOT\winloader.id')) {
        foreach ($it in $script:Win10Items) { if ($it -ne 'efi') { Remove-Item -LiteralPath (Join-Path $root $it) -Recurse -Force -ErrorAction SilentlyContinue } }
        foreach ($it in 'EFI\Microsoft', 'EFI\2H4Y', '2H4Y\WIN10', '2H4Y\WINLOAD\ready') { Remove-Item -LiteralPath (Join-Path $root $it) -Recurse -Force -ErrorAction SilentlyContinue }
        Add-Result 'W' 'Entfernen' 'OK' 'Windows 10 entfernt - das 2H4Y-Startmenue bleibt'
        return
    }
    foreach ($it in $script:Win10Items) { Remove-Item -LiteralPath (Join-Path $root $it) -Recurse -Force -ErrorAction SilentlyContinue }
    Remove-Item -LiteralPath (Join-Path $root '2H4Y\WIN10') -Recurse -Force -ErrorAction SilentlyContinue
    $bk = Get-ChildItem -LiteralPath (Join-Path $root '2H4Y') -Directory -Filter 'BOOT-BACKUP-*' -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -First 1
    if ($bk) {
        Get-ChildItem -LiteralPath $bk.FullName -Force | Move-Item -Destination $root -Force
        Remove-Item -LiteralPath $bk.FullName -Recurse -Force -ErrorAction SilentlyContinue
        Add-Result 'W' 'Entfernen' 'OK' 'Windows 10 entfernt, vorheriger Bootloader (Boot-Doktor) wiederhergestellt'
    } else { Add-Result 'W' 'Entfernen' 'OK' 'Windows 10 entfernt' }
}

# ---------------------------------------------------------------- L 2H4Y System (Linux)
# Dieselbe Linux-Umgebung wie beim Booten vom Stick - in Windows als WSL-Distribution "2H4Y".

$script:WslName = '2H4Y'
$script:WslDir  = Join-Path $env:ProgramData '2H4Y\Linux'
$script:WslLnk  = Join-Path ([Environment]::GetFolderPath('CommonDesktopDirectory')) '2H4Y System.lnk'

function Test-WslPresent {
    if (-not (Get-Command wsl.exe -ErrorAction SilentlyContinue)) { return $false }
    $env:WSL_UTF8 = '1'
    & wsl.exe --status *> $null
    return ($LASTEXITCODE -eq 0)
}

function Get-WslDistros {
    $env:WSL_UTF8 = '1'
    $raw = & wsl.exe -l -q 2>$null
    return @($raw | ForEach-Object { ($_ -replace "`0", '').Trim() } | Where-Object { $_ })
}

function Test-H4yInstalled { return (Test-WslPresent) -and ((Get-WslDistros) -contains $script:WslName) }

function Get-H4yWslPackage {
    # 1. vom Stick, 2. von GitHub (Release system-*)
    $local = Get-ChildItem -LiteralPath (Join-Path $script:StickRoot '2H4Y\SYSTEM') -Filter '2H4Y-System-*-wsl.tar.gz' -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -First 1
    if ($local) { return $local.FullName }
    $h = @{ 'User-Agent' = '2H4Y-StickDoc' }
    $rels = Invoke-RestMethod -Uri "https://api.github.com/repos/$($script:UpdateRepo)/releases?per_page=50" -Headers $h -TimeoutSec 15 -ErrorAction Stop
    $best = $null
    foreach ($r in $rels) {
        if ($r.draft -or -not $r.tag_name.StartsWith('system-')) { continue }
        try { $v = [version]$r.tag_name.Substring(7) } catch { continue }
        if (-not $best -or $v -gt $best.V) { $best = [pscustomobject]@{ V = $v; R = $r } }
    }
    if (-not $best) { throw 'kein 2H4Y System auf GitHub gefunden' }
    $tar = $best.R.assets | Where-Object { $_.name -like '*-wsl.tar.gz' } | Select-Object -First 1
    $sha = $best.R.assets | Where-Object { $_.name -eq "$($tar.name).sha256" } | Select-Object -First 1
    if (-not $tar) { throw 'WSL-Paket fehlt im Release' }
    $dl = Join-Path $script:WslDir 'download'; New-Item -ItemType Directory -Force -Path $dl | Out-Null
    $file = Join-Path $dl $tar.name
    if (-not (Test-Path -LiteralPath $file)) {
        Write-Info "lade $($tar.name) ($([math]::Round($tar.size/1MB)) MB) ..."
        $pp = $ProgressPreference; $ProgressPreference = 'SilentlyContinue'
        Invoke-WebRequest -Uri $tar.browser_download_url -OutFile "$file.part" -UseBasicParsing -ErrorAction Stop
        $ProgressPreference = $pp
        Move-Item -LiteralPath "$file.part" -Destination $file -Force
    }
    if ($sha) {
        $want = (Get-RemoteText $sha.browser_download_url).Trim().Split(' ')[0].ToLower()
        if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLower() -ne $want) { Remove-Item -LiteralPath $file -Force; throw 'Pruefsumme falsch - Download verworfen' }
    }
    return $file
}

function New-H4yShortcut {
    try {
        $ico = Join-Path $script:WslDir 'stickdoc.ico'
        Copy-Item -LiteralPath (Join-Path $script:Here 'stickdoc.ico') -Destination $ico -Force -ErrorAction SilentlyContinue
        $sh = New-Object -ComObject WScript.Shell
        $l = $sh.CreateShortcut($script:WslLnk)
        $l.TargetPath = "$env:windir\System32\wsl.exe"
        $l.Arguments = "-d $($script:WslName) -u root -- /usr/local/bin/2h4y"
        $l.Description = '2H4Y System (Linux) - 2HARD4YOU // MITTELTHUERINGEN 777'
        if (Test-Path -LiteralPath $ico) { $l.IconLocation = $ico }
        $l.Save()
        return $true
    } catch { return $false }
}

Register-Action 'L1' 'L' 'Status: Linux-Subsystem und 2H4Y System' 'info' {
    if (-not (Get-Command wsl.exe -ErrorAction SilentlyContinue)) { Add-Result 'L' 'WSL' 'INFO' 'nicht vorhanden - Aktion "In Windows installieren" richtet es ein'; return }
    if (Test-WslPresent) { Add-Result 'L' 'WSL' 'OK' 'Linux-Subsystem vorhanden' } else { Add-Result 'L' 'WSL' 'INFO' 'Linux-Subsystem noch nicht eingerichtet' ; return }
    if (Test-H4yInstalled) {
        $env:WSL_UTF8 = '1'
        $v = (& wsl.exe -d $script:WslName -u root -- cat /usr/lib/2h4y/VERSION 2>$null | Select-Object -First 1)
        Add-Result 'L' '2H4Y System' 'OK' ("installiert (v{0}) - Verknuepfung '2H4Y System' auf dem Desktop" -f $v)
    } else { Add-Result 'L' '2H4Y System' 'INFO' 'nicht installiert' }
    $stickSys = Test-Path -LiteralPath (Join-Path $script:StickRoot '2H4Y\SYSTEM\system.sfs')
    Add-Result 'L' 'Boot-System auf dem Stick' $(if ($stickSys) {'OK'} else {'INFO'}) $(if ($stickSys) {'vorhanden - startet beim Booten vom Stick'} else {'nicht drauf - mit der Handy-App StickFlash aufspielen'})
} -InCheck

Register-Action 'L2' 'L' '2H4Y System in Windows installieren / aktualisieren' 'repair' {
    if (-not (Test-WslPresent)) {
        Write-Warn 'Das Linux-Subsystem (WSL) von Microsoft fehlt noch. Es wird jetzt eingerichtet (Internet noetig).'
        if (-not (Confirm-Step 'WSL jetzt installieren? Danach ist ein Neustart noetig.')) { return }
        $rc = Invoke-Native 'wsl.exe' @('--install', '--no-distribution')
        if ($rc -ne 0) { $rc = Invoke-Native 'dism.exe' @('/online', '/enable-feature', '/featurename:Microsoft-Windows-Subsystem-Linux', '/all', '/norestart'); [void](Invoke-Native 'dism.exe' @('/online', '/enable-feature', '/featurename:VirtualMachinePlatform', '/all', '/norestart')) }
        Add-Result 'L' 'WSL' 'INFO' 'eingerichtet - PC neu starten, dann diese Aktion nochmal ausfuehren'
        return
    }
    try { $pkg = Get-H4yWslPackage } catch { Add-Result 'L' '2H4Y System' 'FAIL' $_.Exception.Message; return }
    Add-Result 'L' 'Paket' 'OK' (Split-Path $pkg -Leaf)
    if (Test-H4yInstalled) {
        Write-Warn 'Update ersetzt die Linux-Umgebung. Eigene Dateien in Linux (/root) gehen dabei verloren; Berichte liegen in C:\Users\Public\2H4Y.'
        if (-not (Confirm-Step '2H4Y System ersetzen?')) { return }
        [void](Invoke-Native 'wsl.exe' @('--unregister', $script:WslName))
    }
    $disk = Join-Path $script:WslDir 'disk'
    New-Item -ItemType Directory -Force -Path $disk | Out-Null
    $rc = Invoke-Native 'wsl.exe' @('--import', $script:WslName, $disk, $pkg, '--version', '2')
    if ($rc -ne 0) {
        Write-Warn 'WSL 2 nicht moeglich (Virtualisierung aus?) - versuche WSL 1'
        $rc = Invoke-Native 'wsl.exe' @('--import', $script:WslName, $disk, $pkg, '--version', '1')
    }
    if ($rc -ne 0) { Add-Result 'L' '2H4Y System' 'FAIL' "Import fehlgeschlagen (Exitcode $rc) - Virtualisierung im BIOS einschalten (Intel VT-x / AMD SVM)"; return }
    $lnk = New-H4yShortcut
    Add-Result 'L' '2H4Y System' 'OK' ("installiert" + $(if ($lnk) { " - Verknuepfung '2H4Y System' auf dem Desktop" } else { '' }))
}

Register-Action 'L3' 'L' '2H4Y System starten (in Windows)' 'info' {
    if (-not (Test-H4yInstalled)) {
        Add-Result 'L' '2H4Y System' 'INFO' 'noch nicht installiert'
        if (-not $script:Unattended -and (Confirm-Step 'Jetzt installieren?')) { & ($script:Actions | Where-Object Id -eq 'L2').Do }
        if (-not (Test-H4yInstalled)) { return }
    }
    Start-Process -FilePath 'wsl.exe' -ArgumentList @('-d', $script:WslName, '-u', 'root', '--', '/usr/local/bin/2h4y')
    Add-Result 'L' '2H4Y System' 'OK' 'gestartet (eigenes Fenster)'
}

function Get-H4yRelease([string]$Suffix) {
    $h = @{ 'User-Agent' = '2H4Y-StickDoc' }
    $rels = Invoke-RestMethod -Uri "https://api.github.com/repos/$($script:UpdateRepo)/releases?per_page=50" -Headers $h -TimeoutSec 15 -ErrorAction Stop
    $best = $null
    foreach ($r in $rels) {
        if ($r.draft -or -not $r.tag_name.StartsWith('system-')) { continue }
        try { $v = [version]$r.tag_name.Substring(7) } catch { continue }
        if (-not $best -or $v -gt $best.V) { $best = [pscustomobject]@{ V = $v; R = $r } }
    }
    if (-not $best) { throw 'kein 2H4Y System auf GitHub gefunden' }
    $f = $best.R.assets | Where-Object { $_.name -like "*$Suffix" } | Select-Object -First 1
    $c = $best.R.assets | Where-Object { $_.name -eq "$($f.name).sha256" } | Select-Object -First 1
    if (-not $f) { throw "Datei *$Suffix fehlt im Release" }
    return [pscustomobject]@{ Version = $best.V.ToString(); File = $f; Sha = $c }
}

Register-Action 'L6' 'L' '2H4Y System auf den Stick spielen / aktualisieren (Boot)' 'repair' {
    $s = Get-StickInfo
    if (-not $s.Volume) { Add-Result 'L' 'Stick' 'FAIL' 'Stick-Laufwerk nicht gefunden'; return }
    $usbOk = ($s.Disk -and ($s.Disk.BusType -eq 'USB')) -or $env:STICKDOC_TEST -eq '1'
    if (-not $usbOk) { Add-Result 'L' 'Stick' 'FAIL' 'StickDoc laeuft nicht von einem USB-Stick - abgebrochen'; return }
    if ($s.Volume.FileSystem -ne 'FAT32') { Add-Result 'L' 'Stick' 'FAIL' "Dateisystem $($s.Volume.FileSystem) - der PC startet nur von FAT32. Mit 2H4Y USB Format formatieren."; return }
    try { $rel = Get-H4yRelease '-boot.zip' } catch { Add-Result 'L' 'GitHub' 'FAIL' $_.Exception.Message; return }
    $root = $script:StickRoot
    $have = (Get-Content -LiteralPath (Join-Path $root '2H4Y\BOOT\system.version') -ErrorAction SilentlyContinue | Select-Object -First 1)
    Add-Result 'L' 'Version' 'INFO' ("GitHub: v{0}   Stick: {1}" -f $rel.Version, $(if ($have) { "v$have" } else { 'noch nicht drauf' }))
    $need = $rel.File.size + 1100MB
    if ($s.Volume.SizeRemaining -lt $need) { Add-Result 'L' 'Stick' 'FAIL' ("zu wenig Platz: {0:N1} GB frei, ca. {1:N1} GB noetig" -f ($s.Volume.SizeRemaining / 1GB), ($need / 1GB)); return }
    if (-not (Confirm-Step ("2H4Y System v{0} ({1:N0} MB) auf den Stick spielen? StickDoc, Berichte und Windows-Dateien bleiben." -f $rel.Version, ($rel.File.size / 1MB)))) { return }
    $tmp = Join-Path $env:TEMP ('h4ysys-' + [guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $tmp | Out-Null
    try {
        $zip = Join-Path $tmp $rel.File.name
        Write-Info ("lade {0} ..." -f $rel.File.name)
        $pp = $ProgressPreference; $ProgressPreference = 'SilentlyContinue'
        Invoke-WebRequest -Uri $rel.File.browser_download_url -OutFile $zip -UseBasicParsing -ErrorAction Stop
        $ProgressPreference = $pp
        if ($rel.Sha) {
            $want = (Get-RemoteText $rel.Sha.browser_download_url).Trim().Split(' ')[0].ToLower()
            if ((Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash.ToLower() -ne $want) { Add-Result 'L' 'Download' 'FAIL' 'Pruefsumme falsch - nichts veraendert'; return }
            Add-Result 'L' 'Download' 'OK' 'SHA-256 geprueft'
        }
        $x = Join-Path $tmp 'x'
        Expand-Archive -LiteralPath $zip -DestinationPath $x -Force
        $own = Test-Path -LiteralPath (Join-Path $root '2H4Y\BOOT\winloader.id')
        $winOnStick = (Test-Path -LiteralPath (Join-Path $root 'autounattend.xml')) -and (Test-Path -LiteralPath (Join-Path $root 'sources'))
        if (-not $own -and (Test-Path -LiteralPath (Join-Path $root 'EFI\BOOT'))) {
            if ($winOnStick -and (Test-Path -LiteralPath (Join-Path $root 'EFI\BOOT\BOOTX64.EFI'))) {
                New-Item -ItemType Directory -Force -Path (Join-Path $root 'EFI\2H4Y'), (Join-Path $root '2H4Y\WINLOAD') | Out-Null
                Copy-Item -LiteralPath (Join-Path $root 'EFI\BOOT\BOOTX64.EFI') -Destination (Join-Path $root 'EFI\2H4Y\winsetup.efi') -Force
                Set-Content -LiteralPath (Join-Path $root '2H4Y\WINLOAD\ready') -Value 'von StickDoc' -Encoding ASCII
                Add-Result 'L' 'Windows-Setup' 'OK' 'bleibt startbar - das 2H4Y-Startmenue startet es automatisch'
            } else {
                $bk = Join-Path $root ('2H4Y\BOOT-BACKUP-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
                New-Item -ItemType Directory -Force -Path $bk | Out-Null
                Move-Item -LiteralPath (Join-Path $root 'EFI') -Destination $bk -Force
                Add-Result 'L' 'Alter Bootloader' 'INFO' "gesichert nach $bk"
            }
        }
        if (Test-Path -LiteralPath (Join-Path $root '2H4Y\WINLOAD\winload.conf')) { Remove-Item -LiteralPath (Join-Path $x '2H4Y\WINLOAD\winload.conf') -Force -ErrorAction SilentlyContinue }
        Write-Info 'schreibe auf den Stick ...'
        & robocopy.exe $x ($root.TrimEnd('\') + '\.') /E /R:1 /W:1 /NFL /NDL /NJH /NP | Out-Null
        if ($LASTEXITCODE -ge 8) { Add-Result 'L' 'Kopieren' 'FAIL' "robocopy Fehler $LASTEXITCODE"; return }
        if ($have -and $have -ne $rel.Version -and (Test-Path -LiteralPath (Join-Path $root '2H4Y\SYSTEM\persist.img'))) {
            Set-Content -LiteralPath (Join-Path $root '2H4Y\SYSTEM\persist.reset') -Value "Update von $have auf $($rel.Version)" -Encoding ASCII
            Add-Result 'L' 'Gespeicherte Aenderungen' 'INFO' 'werden beim naechsten Start zurueckgesetzt (passen nicht zur neuen Version)'
        }
        Add-Result 'L' '2H4Y System' 'OK' ("v{0} auf dem Stick - PC vom Stick starten (F12/F11/Esc/F8) oder Aktion 'Neustart ins Boot-System'" -f $rel.Version)
    } catch { Add-Result 'L' '2H4Y System' 'FAIL' $_.Exception.Message }
    finally { Remove-Item -LiteralPath $tmp -Recurse -Force -ErrorAction SilentlyContinue }
}

function Find-StickFwEntry {
    # 1. eigener Eintrag "2H4Y Stick" (vom 2H4Y System angelegt), 2. Modellname des Sticks, 3. USB-Stichworte (ohne Netzwerk-Boot)
    $entries = Get-FwEntries
    $own = $entries | Where-Object { $_.Desc -match '2H4Y' } | Select-Object -First 1
    if ($own) { return $own }
    $model = ''
    try { $model = ((Get-StickInfo).Disk.FriendlyName -split '\s+')[0] } catch {}
    $cand = $entries | Where-Object { $_.Desc -notmatch 'Windows Boot Manager|PXE|IPv4|IPv6|Network|Netzwerk|LAN|Shell|Setup|Diagnos' }
    if ($model.Length -ge 3) { $m = $cand | Where-Object { $_.Desc -match [regex]::Escape($model) } | Select-Object -First 1; if ($m) { return $m } }
    return ($cand | Where-Object { $_.Desc -match 'USB|Removable|Wechsel|Flash|Stick|UEFI:\s' } | Select-Object -First 1)
}

Register-Action 'L7' 'L' 'Stick-Start erzwingen: PC immer zuerst vom Stick starten' 'repair' {
    if ($env:firmware_type -ne 'UEFI') {
        Add-Result 'L' 'Stick-Start' 'INFO' 'BIOS/Legacy-PC: Reihenfolge nur im BIOS-Setup (F2/Entf) - USB an die erste Stelle'; return
    }
    $e = Find-StickFwEntry
    if (-not $e) {
        Add-Result 'L' 'Stick-Start' 'INFO' 'Die Firmware hat (noch) keinen festen Eintrag fuer den Stick. Einmal vom Stick starten ("Neustart ins Boot-System") und dort im Menue F > AN waehlen - das legt den Eintrag an.'
        return
    }
    Write-Warn ("Ab jetzt startet dieser PC zuerst '{0}'. Steckt der Stick nicht, startet Windows wie gewohnt." -f $e.Desc)
    if (-not (Confirm-Step 'Stick-Start dauerhaft erzwingen?')) { return }
    $before = (Get-FirmwareOrder) -join ','
    $rc = Invoke-Native 'bcdedit.exe' @('/set', '{fwbootmgr}', 'displayorder', $e.Id, '/addfirst')
    $order = Get-FirmwareOrder
    if ($rc -eq 0 -and $order.Count -gt 0 -and $order[0] -eq $e.Id) {
        Add-Content -LiteralPath (Join-Path $script:ReportDir 'Bootreihenfolge.log') -Value ("{0} {1} vorher: {2}" -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), $env:COMPUTERNAME, $before) -ErrorAction SilentlyContinue
        Add-Result 'L' 'Stick-Start' 'OK' ("erzwungen: '{0}' steht an erster Stelle. Startet trotzdem Windows: im BIOS-Setup 'Fast Boot' aus, 'USB Boot' an." -f $e.Desc)
        if ($e.Desc -notmatch '2H4Y') { Add-Result 'L' 'Hinweis' 'INFO' 'Das ist ein Eintrag der Firmware - manche PCs loeschen ihn ohne Stick. Dauerhafter: im 2H4Y System Menue F > AN.' }
    } else { Add-Result 'L' 'Stick-Start' 'FAIL' "Firmware hat die Reihenfolge nicht uebernommen (Exitcode $rc) - dann im BIOS-Setup USB nach oben" }
}

Register-Action 'L8' 'L' 'Stick-Start aufheben (wieder normal starten)' 'repair' {
    if ($env:firmware_type -ne 'UEFI') { Add-Result 'L' 'Stick-Start' 'INFO' 'BIOS/Legacy-PC: Reihenfolge im BIOS-Setup zuruecksetzen'; return }
    $rc = Invoke-Native 'bcdedit.exe' @('/set', '{fwbootmgr}', 'displayorder', '{bootmgr}', '/addfirst')
    $order = Get-FirmwareOrder
    if ($rc -eq 0 -and $order.Count -gt 0 -and $order[0] -eq $script:BootMgrGuid) { Add-Result 'L' 'Stick-Start' 'OK' 'aufgehoben - Windows Boot Manager wieder an erster Stelle' }
    else { Add-Result 'L' 'Stick-Start' 'FAIL' "nicht moeglich (Exitcode $rc)" }
}

Register-Action 'L4' 'L' 'Neustart ins Boot-System vom Stick' 'reboot' {
    if (-not (Test-Path -LiteralPath (Join-Path $script:StickRoot '2H4Y\SYSTEM\system.sfs'))) {
        Add-Result 'L' 'Neustart' 'INFO' 'Auf diesem Stick ist noch kein 2H4Y System - erst "auf den Stick spielen"'; return
    }
    # Firmware-Eintrag des Sticks suchen: zuerst nach dem Modellnamen, sonst nach USB-Stichworten (ohne Netzwerk-Boot)
    $model = ''
    try { $model = ((Get-StickInfo).Disk.FriendlyName -split '\s+')[0] } catch {}
    $usb = Find-StickFwEntry
    if ($usb) {
        $rc = Invoke-Native 'bcdedit.exe' @('/set', '{fwbootmgr}', 'bootsequence', $usb.Id)
        if ($rc -eq 0) {
            Add-Result 'L' 'Neustart' 'OK' ("einmalig von '{0}' - Stick steckenlassen; danach startet wieder Windows" -f $usb.Desc)
            Save-Report | Out-Null
            [void](Invoke-Native 'shutdown.exe' @('/r', '/t', '10'))
            return
        }
    }
    Write-Warn 'Kein Starteintrag fuer den Stick in der Firmware gefunden. Windows startet gleich in die erweiterten Startoptionen:'
    Write-Warn '"Ein Geraet verwenden" > den USB-Stick waehlen. Alternativ beim Einschalten F12/F11/Esc/F8 druecken.'
    Save-Report | Out-Null
    [void](Invoke-Native 'shutdown.exe' @('/r', '/o', '/t', '15'))
    Add-Result 'L' 'Neustart' 'INFO' 'in die erweiterten Startoptionen'
}

Register-Action 'L5' 'L' '2H4Y System aus Windows entfernen' 'repair' {
    if (-not (Test-H4yInstalled)) { Add-Result 'L' '2H4Y System' 'INFO' 'nicht installiert'; return }
    if (-not (Confirm-Step 'Linux-Umgebung 2H4Y aus Windows entfernen? (Der Stick bleibt unveraendert)')) { return }
    [void](Invoke-Native 'wsl.exe' @('--unregister', $script:WslName))
    Remove-Item -LiteralPath $script:WslLnk -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $script:WslDir -Recurse -Force -ErrorAction SilentlyContinue
    Add-Result 'L' '2H4Y System' 'OK' 'entfernt'
}

# ================================================================== BERICHT
# ---------------------------------------------------------------- V Visual Studio / VS Code
$script:DevScript = Join-Path $script:StickRoot '2H4Y\DEV\2H4Y-Dev.ps1'
$script:DevOem = Join-Path $script:StickRoot 'sources\$OEM$\$$\Setup\Scripts'
function Invoke-Dev([string[]]$a) {
    if (-not (Test-Path -LiteralPath $script:DevScript)) { Add-Result 'V' 'Dev-Skript' 'FAIL' '2H4Y\DEV\2H4Y-Dev.ps1 fehlt - StickDoc aktualisieren (Kategorie E)'; return -1 }
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $script:DevScript @a -NoPause
    return $LASTEXITCODE
}
function Set-DevOnStick([string[]]$sel) {
    if (-not (Test-Path -LiteralPath (Join-Path $script:StickRoot 'autounattend.xml'))) { Add-Result 'V' 'Fuer neue Installationen' 'WARN' 'auf dem Stick ist noch kein Windows-10-Installationsstick - erst W3 (oder AutoInstall am PC)'; return }
    New-Item -ItemType Directory -Force -Path $script:DevOem | Out-Null
    Copy-Item -LiteralPath $script:DevScript -Destination $script:DevOem -Force
    $ua = Join-Path $script:StickRoot 'autounattend.xml'
    $x = [IO.File]::ReadAllText($ua)
    if ($x -notmatch '2H4Y-Dev\.ps1') {
        $line = '        <SynchronousCommand wcm:action="add">' + "`r`n" + '          <Order>9</Order>' + "`r`n" + '          <Description>2H4Y Dev: Visual Studio einrichten, falls eingeschaltet</Description>' + "`r`n" +
            '          <CommandLine>cmd /c if exist %WINDIR%\Setup\Scripts\2H4Y-Dev.txt start "2H4Y Dev" powershell.exe -NoProfile -ExecutionPolicy Bypass -File %WINDIR%\Setup\Scripts\2H4Y-Dev.ps1 -Auto</CommandLine>' + "`r`n" + '        </SynchronousCommand>' + "`r`n"
        if ($x -match '</FirstLogonCommands>') { $x = $x -replace '(\s*)</FirstLogonCommands>', ("`r`n" + $line + '      </FirstLogonCommands>') }
        else { $x = $x -replace '(\s*)</OOBE>', ('$1</OOBE>' + "`r`n      <FirstLogonCommands>`r`n" + $line + '      </FirstLogonCommands>') }
        try { [xml]$x | Out-Null } catch { Add-Result 'V' 'Autoskript' 'FAIL' 'autounattend.xml liess sich nicht sicher ergaenzen - Stick mit W3 neu bauen'; return }
        [IO.File]::WriteAllText($ua, $x, (New-Object Text.UTF8Encoding($false)))
    }
    $t = Join-Path $script:DevOem '2H4Y-Dev.txt'
    if ($sel) { [IO.File]::WriteAllText($t, (($sel -join "`r`n") + "`r`n"), [Text.Encoding]::ASCII); Add-Result 'V' 'Fuer neue Installationen' 'OK' ('EIN: ' + ($sel -join ' + ') + ' - wird beim ersten Anmelden im neuen Windows eingerichtet') }
    else { Remove-Item -LiteralPath $t -Force -ErrorAction SilentlyContinue; Add-Result 'V' 'Fuer neue Installationen' 'OK' 'AUS' }
}

Register-Action 'V1' 'V' 'Status: Visual Studio / VS Code auf diesem PC und auf dem Stick' 'info' {
    $vw = Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio\Installer\vswhere.exe'
    $vs = $null; if (Test-Path -LiteralPath $vw) { $vs = (& $vw -latest -products * -property displayName 2>$null | Select-Object -First 1) }
    Add-Result 'V' 'Visual Studio (dieser PC)' $(if ($vs) {'OK'} else {'INFO'}) $(if ($vs) { $vs } else { 'nicht installiert' })
    $code = @("$env:ProgramFiles\Microsoft VS Code\Code.exe", "$env:LOCALAPPDATA\Programs\Microsoft VS Code\Code.exe") | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
    Add-Result 'V' 'VS Code (dieser PC)' $(if ($code) {'OK'} else {'INFO'}) $(if ($code) { 'installiert' } else { 'nicht installiert' })
    $t = Join-Path $script:DevOem '2H4Y-Dev.txt'
    Add-Result 'V' 'Stick: fuer neue Installationen' 'INFO' $(if (Test-Path -LiteralPath $t) { 'EIN: ' + ((Get-Content -LiteralPath $t) -join ' + ') } else { 'AUS' })
}
Register-Action 'V2' 'V' 'Visual Studio Community 2026 jetzt auf diesem PC installieren (C#/.NET + C++, ca. 15 GB)' 'repair' {
    $r = Invoke-Dev @('-What', 'VS'); Add-Result 'V' 'Visual Studio installieren' $(if ($r -eq 0) {'OK'} else {'FAIL'}) "Protokoll: $env:ProgramData\2H4Y\Dev.log"
}
Register-Action 'V3' 'V' 'VS Code jetzt auf diesem PC installieren' 'repair' {
    $r = Invoke-Dev @('-What', 'CODE'); Add-Result 'V' 'VS Code installieren' $(if ($r -eq 0) {'OK'} else {'FAIL'}) "Protokoll: $env:ProgramData\2H4Y\Dev.log"
}
Register-Action 'V4' 'V' 'Neue Windows-Installationen vom Stick: Visual Studio + VS Code automatisch EIN' 'repair' { Set-DevOnStick @('VS', 'CODE') }
Register-Action 'V5' 'V' 'Neue Windows-Installationen vom Stick: nur VS Code EIN' 'repair' { Set-DevOnStick @('CODE') }
Register-Action 'V6' 'V' 'Neue Windows-Installationen vom Stick: AUS' 'repair' { Set-DevOnStick @() }

function ConvertTo-Html-Safe([string]$s) { return [System.Net.WebUtility]::HtmlEncode($s) }

function Save-Report {
    if ($script:Results.Count -eq 0) { return $null }
    $file = Join-Path $script:ReportDir ("StickDoc-{0}-{1}.html" -f $env:COMPUTERNAME, $script:StartedAt.ToString('yyyyMMdd-HHmmss'))
    $rows = foreach ($r in $script:Results) {
        "<tr class='$($r.Status)'><td>$($r.Time.ToString('HH:mm:ss'))</td><td>$(ConvertTo-Html-Safe $script:Categories[$r.Cat])</td><td>$(ConvertTo-Html-Safe $r.Title)</td><td><b>$($r.Status)</b></td><td>$(ConvertTo-Html-Safe $r.Detail)</td></tr>"
    }
    $cnt = $script:Results | Group-Object Status | ForEach-Object { "$($_.Name): $($_.Count)" }
    $html = @"
<!DOCTYPE html><html lang="de"><head><meta charset="utf-8"><title>2H4Y StickDoc - $env:COMPUTERNAME</title>
<style>body{background:#07070d;color:#d8d8f0;font:14px Consolas,monospace;margin:24px}
h1{color:#ff2bd6;letter-spacing:2px;margin:0}h2{color:#18e0ff;font-size:13px;margin:4px 0 18px}
table{border-collapse:collapse;width:100%}td{border-bottom:1px solid #1d1d33;padding:6px 8px;vertical-align:top}
tr.OK b{color:#2bff88}tr.WARN b{color:#ffd21f}tr.FAIL b{color:#ff3b5c}tr.INFO b{color:#18e0ff}
tr.FAIL{background:#2a0b14}tr.WARN{background:#221d07}</style></head><body>
<h1>2H4Y // STICKDOC</h1><h2>2HARD4YOU // MITTELTHUERINGEN 777 &middot; v$($script:Version) &middot; $env:COMPUTERNAME &middot; $($script:StartedAt.ToString('dd.MM.yyyy HH:mm')) &middot; $($cnt -join ' &middot; ')</h2>
<table>$($rows -join "`n")</table></body></html>
"@
    try { Set-Content -LiteralPath $file -Value $html -Encoding UTF8 -ErrorAction Stop; return $file } catch { return $null }
}

# ================================================================== ABLAUF
function Invoke-Action($a) {
    Write-Line ''
    Write-Line ("  >>> [{0}] {1}" -f $a.Id, $a.Title) Magenta
    if (-not $script:Unattended -and $a.Kind -eq 'reboot' -and -not (Confirm-Step 'Das startet den PC neu bzw. aendert den naechsten Start. Weiter?')) { return }
    if (-not $script:Unattended -and $a.Kind -eq 'repair' -and $a.Cat -notin 'D','E','W','L','V' -and -not (Confirm-Step 'Ausfuehren?')) { return }
    try { & $a.Do } catch { Add-Result $a.Cat $a.Title 'FAIL' $_.Exception.Message }
}

function Invoke-FullCheck {
    $script:Unattended = $true
    foreach ($a in $script:Actions | Where-Object { $_.InCheck }) { Invoke-Action $a }
    $script:Unattended = $false
    $f = Save-Report
    $bad = @($script:Results | Where-Object { $_.Status -in 'WARN','FAIL' }).Count
    Write-Line ''
    if ($bad -eq 0) { Write-Ok 'Komplett-Check: alles gruen' } else { Write-Warn "Komplett-Check: $bad Punkte zum Anschauen" }
    if ($f) { Write-Info "Bericht: $f"; if (-not $NoPause) { Start-Process $f -ErrorAction SilentlyContinue } }
}

function Show-Category([string]$cat) {
    while ($true) {
        Show-Banner
        Write-Line "  === $($script:Categories[$cat]) ===" Cyan
        $list = @($script:Actions | Where-Object { $_.Cat -eq $cat })
        for ($i = 0; $i -lt $list.Count; $i++) {
            $tag = switch ($list[$i].Kind) { 'info' { '' } 'repair' { ' *' } 'reboot' { ' (Neustart)' } }
            $col = if ($list[$i].Kind -eq 'reboot') { 'Yellow' } else { 'White' }
            Write-Line ("   [{0}] {1}{2}" -f ($i + 1), $list[$i].Title, $tag) $col
        }
        Write-Line '   [0] zurueck          * = aendert etwas am System' DarkGray
        $c = Read-Host '  Auswahl'
        if ($c -eq '0' -or $c -eq '') { return }
        $n = 0
        if ([int]::TryParse($c, [ref]$n) -and $n -ge 1 -and $n -le $list.Count) {
            Invoke-Action $list[$n - 1]
            Save-Report | Out-Null
            if ($script:Restart) { return }
            Read-Host '  Weiter mit Enter' | Out-Null
        }
    }
}

function Show-Main {
    $script:UpdateHint = $null
    if ((Read-Config).UpdateCheckOnStart) { $script:UpdateHint = Test-UpdateQuiet }
    while ($true) {
        Show-Banner
        if ($script:UpdateHint) { Write-Line "  >>> NEUE VERSION v$($script:UpdateHint) verfuegbar - Menue 7 <<<" Yellow; Write-Line '' }
        $keys = @($script:Categories.Keys)
        for ($i = 0; $i -lt $keys.Count; $i++) { Write-Line ("   [{0}] {1}" -f ($i + 1), $script:Categories[$keys[$i]]) White }
        $nCheck = $keys.Count + 1; $nRep = $keys.Count + 2
        Write-Line "   [$nCheck] Komplett-Check (automatisch, mit Bericht)" Green
        Write-Line "   [$nRep] Berichte-Ordner oeffnen" DarkGray
        Write-Line '   [0] Ende' DarkGray
        $c = Read-Host '  Auswahl'
        $n = 0
        if ($c -eq '0') { return }
        if ([int]::TryParse($c, [ref]$n)) {
            if ($n -ge 1 -and $n -le $keys.Count) { Show-Category $keys[$n - 1] }
            elseif ($n -eq $nCheck) { Invoke-FullCheck; Read-Host '  Weiter mit Enter' | Out-Null }
            elseif ($n -eq $nRep) { Start-Process explorer.exe $script:ReportDir }
        }
        if ($script:Restart) { Write-Warn 'Bitte StickDoc neu starten (START.cmd).'; Read-Host '  Enter' | Out-Null; return }
    }
}

# ---------------------------------------------------------------- Einstieg
$script:Unattended = $false
$script:Restart = $false
$script:AutoYes = [bool]$Yes
$script:IsoArg = $Iso
$script:EditionArg = $Edition
$script:FullAutoArg = [bool]$FullAuto
$script:TargetDiskArg = $TargetDisk

if ($SelfTest) {
    $ids = $script:Actions | ForEach-Object Id
    $dup = $ids | Group-Object | Where-Object Count -gt 1
    if ($dup) { Write-Error "doppelte IDs: $($dup.Name -join ',')"; exit 1 }
    foreach ($a in $script:Actions) { if (-not $script:Categories.Contains($a.Cat)) { Write-Error "unbekannte Kategorie $($a.Cat)"; exit 1 } }
    "SELFTEST OK: $($script:Actions.Count) Aktionen in $($script:Categories.Count) Kategorien, v$($script:Version)"
    exit 0
}

if (-not (Test-Admin)) {
    $argList = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$($MyInvocation.MyCommand.Path)`"")
    if ($Run) { $argList += @('-Run', $Run) }
    if ($NoPause) { $argList += '-NoPause' }
    if ($Yes) { $argList += '-Yes' }
    if ($Iso) { $argList += @('-Iso', "`"$Iso`"") }
    if ($Edition) { $argList += @('-Edition', $Edition) }
    if ($FullAuto) { $argList += '-FullAuto' }
    if ($TargetDisk -ge 0) { $argList += @('-TargetDisk', $TargetDisk) }
    if ($InstallAutostart) { $argList += '-InstallAutostart' }
    if ($RemoveAutostart) { $argList += '-RemoveAutostart' }
    try { Start-Process -FilePath 'powershell.exe' -Verb RunAs -ArgumentList $argList -ErrorAction Stop }
    catch { Write-Bad 'Ohne Administratorrechte geht es nicht.'; Start-Sleep 4 }
    exit
}

$Host.UI.RawUI.WindowTitle = "2H4Y // STICKDOC v$($script:Version)"
if ($InstallAutostart -or $RemoveAutostart) {
    $script:Unattended = $true
    $id = 'D1'; if ($RemoveAutostart) { $id = 'D3' }
    & ($script:Actions | Where-Object Id -eq $id).Do
    if (@($script:Results | Where-Object Status -eq 'FAIL').Count) { exit 2 }
    exit 0
}
if ($Run -ieq 'Check') { Show-Banner; Invoke-FullCheck }
elseif ($Run) {
    $a = $script:Actions | Where-Object { $_.Id -ieq $Run } | Select-Object -First 1
    if ($a) { Show-Banner; Invoke-Action $a; $f = Save-Report; if ($f) { Write-Info "Bericht: $f" } }
    else { Write-Bad "Unbekannte Aktion: $Run" }
}
else { Show-Main; Save-Report | Out-Null }
if ($NoPause -eq $false -and $Run) { Read-Host '  Fertig - Enter zum Schliessen' | Out-Null }
