<#
  2H4Y // AUTO-INSTALL  -  2HARD4YOU // MITTELTHUERINGEN 777
  Macht von Windows aus einen USB-Stick zum bootfaehigen Windows-10-Installationsstick:
  formatieren (FAT32) -> StickDoc -> Windows-10-ISO -> Installationsdateien + Autoskript -> (2H4Y System)

  Aufruf (vom Programm AutoInstall.exe, mit Administratorrechten):
    AutoInstall.ps1 -List
    AutoInstall.ps1 -Disk 3 [-Edition Pro] [-System] [-FullAuto] [-Iso C:\x.iso] [-NoWin10]
  Ausgabe fuer das Programm: Zeilen "##STEP n/m Text", "##OK Text", "##WARN Text", "##FAIL Text", "##DONE"
#>
[CmdletBinding()]
param(
    [switch]$List,
    [int]$Disk = -1,
    [ValidateSet('Pro', 'Home')][string]$Edition = 'Pro',
    [switch]$System,
    [switch]$FullAuto,
    [string]$Iso = '',
    [switch]$NoWin10,
    # nur fuer Tests: virtuelle Platten erlauben, eigenes StickDoc-ZIP, Zielplatte fest
    [switch]$Test,
    [string]$StickDocZip = '',
    [int]$TargetDisk = -1
)

$ErrorActionPreference = 'Continue'
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch {}
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
$Repo = 'Orgoner-DE/OrgonerKit'

# direkt auf die Konsole (nicht in die Pipeline), damit das Programm jede Zeile sofort sieht
function Out-Line([string]$t) { [Console]::Out.WriteLine($t); [Console]::Out.Flush() }
function Out-Step([int]$n, [int]$m, [string]$t) { Out-Line "##STEP $n/$m $t" }
function Out-Ok([string]$t)   { Out-Line "##OK $t" }
function Out-Warn([string]$t) { Out-Line "##WARN $t" }
function Out-Fail([string]$t) { Out-Line "##FAIL $t"; exit 1 }
function Out-Info([string]$t) { Out-Line "   $t" }

function Get-BootDisk { Get-Disk | Where-Object { $_.IsBoot -and $_.BusType -ne 'USB' } | Select-Object -First 1 }

# ------------------------------------------------------------------ Liste fuer das Programm
if ($List) {
    $ed = 'Pro'
    try { if ((Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion').EditionID -match '^Core') { $ed = 'Home' } } catch {}
    $boot = Get-BootDisk
    $sticks = @(Get-Disk | Where-Object { ($_.BusType -eq 'USB' -or ($Test -and $_.BusType -match 'Virtual')) -and -not $_.IsBoot -and -not $_.IsSystem -and $_.Size -gt 0 } | ForEach-Object {
        $letters = (@(Get-Partition -DiskNumber $_.Number -ErrorAction SilentlyContinue | Where-Object DriveLetter | ForEach-Object { "$($_.DriveLetter):" }) -join ' ')
        [ordered]@{ Number = $_.Number; Name = $_.FriendlyName; SizeGB = [math]::Round($_.Size / 1GB, 1); Letters = $letters }
    })
    $o = [ordered]@{
        Sticks = $sticks
        Edition = $ed
        Firmware = $env:firmware_type
        BootDisk = $(if ($boot) { [ordered]@{ Number = $boot.Number; Name = $boot.FriendlyName; SizeGB = [math]::Round($boot.Size / 1GB, 0) } } else { $null })
    }
    [Console]::Out.WriteLine(($o | ConvertTo-Json -Depth 4 -Compress))
    exit 0
}

$isAdmin = (New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) { Out-Fail 'Administratorrechte noetig' }
if ($Test) { $env:STICKDOC_TEST = '1' }

$steps = 4 + $(if ($NoWin10) { 0 } else { 2 }) + $(if ($System) { 1 } else { 0 })
$n = 0

# ------------------------------------------------------------------ 1 Pruefen
$n++; Out-Step $n $steps 'Stick pruefen'
$d = Get-Disk -Number $Disk -ErrorAction SilentlyContinue
if (-not $d) { Out-Fail "Datentraeger $Disk nicht gefunden" }
if ($d.IsBoot -or $d.IsSystem) { Out-Fail "Datentraeger $Disk ist die Windows-Platte - abgebrochen" }
if (-not $Test -and $d.BusType -ne 'USB') { Out-Fail "Datentraeger $Disk ist kein USB-Stick ($($d.BusType)) - abgebrochen" }
$minGB = 3.5; if (-not $NoWin10) { $minGB = 7.4 }; if (-not $NoWin10 -and $System) { $minGB = 14 }
if ($d.Size / 1GB -lt $minGB) { Out-Fail ("Stick zu klein: {0:N1} GB, noetig mind. {1} GB" -f ($d.Size / 1GB), [math]::Ceiling($minGB)) }
if ($FullAuto) {
    $t = if ($TargetDisk -ge 0) { Get-Disk -Number $TargetDisk } else { Get-BootDisk }
    if (-not $t) { Out-Fail 'Vollautomatik: Windows-Platte dieses PCs nicht gefunden' }
    if ($t.Number -eq $d.Number) { Out-Fail 'Vollautomatik: Zielplatte ist der Stick selbst' }
    Out-Warn ("Vollautomatik an: Zielplatte '{0}' ({1:N0} GB) wird beim Start vom Stick komplett geloescht" -f $t.FriendlyName, ($t.Size / 1GB))
}
Out-Ok ("{0}, {1:N1} GB" -f $d.FriendlyName, ($d.Size / 1GB))

# ------------------------------------------------------------------ 2 Formatieren
$n++; Out-Step $n $steps 'Stick formatieren (FAT32)'
# Laufwerke des Sticks freigeben (Explorer-Fenster usw.)
$size = [math]::Min([int64]$d.Size - 4MB, 32GB - 4MB)    # Windows formatiert FAT32 bis 32 GB
$letter = $null
try {
    Clear-Disk -Number $Disk -RemoveData -RemoveOEM -Confirm:$false -ErrorAction Stop
    $d = Get-Disk -Number $Disk
    if ($d.PartitionStyle -eq 'RAW') { Initialize-Disk -Number $Disk -PartitionStyle MBR -ErrorAction Stop }
    elseif ($d.PartitionStyle -ne 'MBR') { Set-Disk -Number $Disk -PartitionStyle MBR -ErrorAction Stop }
    $p = New-Partition -DiskNumber $Disk -Size $size -AssignDriveLetter -ErrorAction Stop
    try { Set-Partition -DiskNumber $Disk -PartitionNumber $p.PartitionNumber -IsActive $true -ErrorAction Stop } catch {}
    Format-Volume -Partition $p -FileSystem FAT32 -NewFileSystemLabel '2H4Y' -Force -Confirm:$false -ErrorAction Stop | Out-Null
    $letter = (Get-Partition -DiskNumber $Disk -PartitionNumber $p.PartitionNumber).DriveLetter
} catch {
    Out-Warn "Formatieren ueber Speicherverwaltung ging nicht ($($_.Exception.Message)) - versuche diskpart"
    $mb = [math]::Floor($size / 1MB)
    $free = 'RSTUVWXYZQPONMLKJIHGFE'.ToCharArray() | Where-Object { -not (Test-Path "$($_):\") } | Select-Object -First 1
    $dp = Join-Path $env:TEMP 'h4y-format.txt'
    @("select disk $Disk", 'clean', "create partition primary size=$mb", 'active', 'format fs=fat32 quick label=2H4Y', "assign letter=$free", 'exit') | Set-Content -LiteralPath $dp -Encoding ASCII
    & diskpart.exe /s $dp | ForEach-Object { Out-Info $_ }
    if (Test-Path "$($free):\") { $letter = $free }
}
if (-not $letter) { Out-Fail 'Formatieren fehlgeschlagen - Stick ab- und wieder anstecken, nochmal versuchen' }
$root = "$($letter):\"
$vol = Get-Volume -DriveLetter $letter
if ($vol.FileSystem -ne 'FAT32') { Out-Fail "Dateisystem ist $($vol.FileSystem) statt FAT32" }
if ($d.Size -gt 33GB) { Out-Info ("Hinweis: genutzt werden 32 GB (FAT32-Grenze unter Windows), Rest des Sticks bleibt frei") }
Out-Ok ("Laufwerk {0}: FAT32, {1:N1} GB" -f $letter, ($vol.Size / 1GB))

# ------------------------------------------------------------------ 3 StickDoc
$n++; Out-Step $n $steps 'StickDoc (Werkzeugkasten) aufspielen'
$tmp = Join-Path $env:TEMP ('h4y-ai-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $tmp | Out-Null
try {
    $zip = $StickDocZip
    if (-not $zip) {
        $h = @{ 'User-Agent' = '2H4Y-AutoInstall' }
        $rels = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases?per_page=60" -Headers $h -TimeoutSec 20 -ErrorAction Stop
        $best = $null
        foreach ($r in $rels) {
            if ($r.draft -or -not $r.tag_name.StartsWith('stickdoc-')) { continue }
            try { $v = [version]$r.tag_name.Substring(9) } catch { continue }
            if (-not $best -or $v -gt $best.V) { $best = [pscustomobject]@{ V = $v; R = $r } }
        }
        if (-not $best) { Out-Fail 'StickDoc nicht auf GitHub gefunden' }
        $za = $best.R.assets | Where-Object { $_.name -like '*.zip' } | Select-Object -First 1
        $sa = $best.R.assets | Where-Object { $_.name -eq "$($za.name).sha256" } | Select-Object -First 1
        $zip = Join-Path $tmp $za.name
        $pp = $ProgressPreference; $ProgressPreference = 'SilentlyContinue'
        Invoke-WebRequest -Uri $za.browser_download_url -OutFile $zip -UseBasicParsing -ErrorAction Stop
        if ($sa) {
            $c = Invoke-WebRequest -Uri $sa.browser_download_url -UseBasicParsing -ErrorAction Stop
            $txt = if ($c.Content -is [byte[]]) { [Text.Encoding]::ASCII.GetString($c.Content) } else { [string]$c.Content }
            if ((Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash.ToLower() -ne $txt.Trim().Split(' ')[0].ToLower()) { Out-Fail 'StickDoc: Pruefsumme falsch' }
        }
        $ProgressPreference = $pp
        Out-Info "StickDoc v$($best.V) von GitHub (SHA-256 geprueft)"
    }
    Expand-Archive -LiteralPath $zip -DestinationPath $root -Force
    Get-ChildItem -LiteralPath $root -Recurse -File | Unblock-File -ErrorAction SilentlyContinue
} catch { Out-Fail "StickDoc: $($_.Exception.Message)" }
finally { Remove-Item -LiteralPath $tmp -Recurse -Force -ErrorAction SilentlyContinue }
$sd = Join-Path $root '2H4Y\WIN\StickDoc.ps1'
if (-not (Test-Path -LiteralPath $sd)) { Out-Fail 'StickDoc.ps1 fehlt nach dem Entpacken' }
Out-Ok 'StickDoc auf dem Stick'

# StickDoc vom Stick ausfuehren und Ausgabe durchreichen; Fehlerzeilen [XX] zaehlen
function Invoke-StickDoc([string[]]$a) {
    $script:sdFail = 0
    & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $sd @a 2>&1 | ForEach-Object {
        $l = [string]$_
        if ($l -match '\[XX\]') { $script:sdFail++ }
        if ($l.Trim()) { Out-Info $l.TrimEnd() }
    }
    return [int]$script:sdFail
}

# ------------------------------------------------------------------ 4 ISO
if (-not $NoWin10) {
    $n++; Out-Step $n $steps 'Windows 10 besorgen'
    if (-not $Iso) {
        $cand = Get-ChildItem "$env:USERPROFILE\Downloads", "$env:USERPROFILE\Desktop" -Filter 'Win10*.iso' -File -ErrorAction SilentlyContinue | Where-Object { $_.Length -gt 3GB } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($cand) { $Iso = $cand.FullName; Out-Info "vorhandene ISO: $Iso" }
        else {
            Out-Info 'lade Windows 10 direkt von Microsoft (ca. 6 GB) ...'
            [void](Invoke-StickDoc @('-Run', 'W7', '-Yes', '-NoPause'))
            $cand = Get-Item -LiteralPath "$env:USERPROFILE\Downloads\Win10_22H2_German_x64.iso" -ErrorAction SilentlyContinue
            if ($cand) { $Iso = $cand.FullName }
            else { Out-Fail 'Microsoft hat den Download verweigert. Im Programm "Eigene ISO" waehlen (Media Creation Tool von Microsoft: "ISO-Datei" erstellen) und nochmal starten.' }
        }
    }
    if (-not (Test-Path -LiteralPath $Iso)) { Out-Fail "ISO nicht gefunden: $Iso" }
    Out-Ok "ISO: $Iso"

    # ------------------------------------------------------------------ 5 Installationsstick
    $n++; Out-Step $n $steps "Windows 10 $Edition auf den Stick (bootfaehig + Autoskript)"
    $a = @('-Run', 'W3', '-Iso', $Iso, '-Edition', $Edition, '-Yes', '-NoPause')
    if ($FullAuto) { $a += '-FullAuto'; if ($TargetDisk -ge 0) { $a += @('-TargetDisk', $TargetDisk) } }
    $f = Invoke-StickDoc $a
    foreach ($req in 'autounattend.xml', 'sources\boot.wim', 'efi\boot\bootx64.efi', '2H4Y\WIN10\NachInstallation.cmd') {
        if (-not (Test-Path -LiteralPath (Join-Path $root $req))) { Out-Fail "Windows-Teil unvollstaendig ($req fehlt)" }
    }
    if (-not ((Test-Path (Join-Path $root 'sources\install.wim')) -or (Test-Path (Join-Path $root 'sources\install.swm')))) { Out-Fail 'Windows-Abbild fehlt auf dem Stick' }
    if ($FullAuto -and -not (Test-Path (Join-Path $root '2H4Y\WIN10\target.txt'))) { Out-Fail 'Vollautomatik konnte nicht eingerichtet werden' }
    if ($f -gt 0) { Out-Warn "$f Hinweis(e) von StickDoc - siehe oben" }
    Out-Ok "Windows 10 $Edition bereit"
}

# ------------------------------------------------------------------ 6 2H4Y System
if ($System) {
    $n++; Out-Step $n $steps '2H4Y System (Linux + Menue) dazu'
    $f = Invoke-StickDoc @('-Run', 'L6', '-Yes', '-NoPause')
    if (-not (Test-Path -LiteralPath (Join-Path $root '2H4Y\SYSTEM\system.sfs'))) { Out-Fail '2H4Y System konnte nicht aufgespielt werden' }
    if (-not $NoWin10 -and -not (Test-Path -LiteralPath (Join-Path $root 'EFI\2H4Y\winsetup.efi'))) { Out-Fail 'Windows-Setup nicht ins Startmenue eingehaengt' }
    Out-Ok '2H4Y System auf dem Stick - Startmenue startet das Windows-Setup automatisch'
}

$n++; Out-Step $n $steps 'Abschluss'
$info = @()
if (-not $NoWin10) { $info += "Windows 10 $Edition" + $(if ($FullAuto) { ' (VOLLAUTOMATIK fuer diesen PC)' } else { '' }) }
if ($System) { $info += '2H4Y System' }
$info += 'StickDoc'
Out-Ok ("Stick {0}: fertig - {1}" -f $root, ($info -join ' + '))
Out-Line '##DONE'
exit 0
