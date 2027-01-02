<#
  2H4Y // AUTO-INSTALL 2  -  2HARD4YOU // MITTELTHUERINGEN 777
  Macht von Windows aus einen USB-Stick zum bootfaehigen Windows-10-Installationsstick mit Autoskript.
  Eigenstaendig: laedt waehrend der Arbeit keinen Programmcode nach (nur die Windows-ISO).

  Reihenfolge (sicher): ISO besorgen + pruefen  ->  ERST DANN Stick formatieren  ->  kopieren  ->  pruefen.
  Faellt etwas vor dem Formatieren aus, bleibt der Stick unberuehrt.

  Aufruf:  AutoInstall.ps1 -List
           AutoInstall.ps1 -Disk 3 [-Edition Pro|Home] [-Iso C:\win10.iso]
  Ausgabe: "##STEP n/m Text", "##OK", "##WARN", "##FAIL", "##DONE"
#>
[CmdletBinding()]
param(
    [switch]$List,
    [int]$Disk = -1,
    [ValidateSet('Pro', 'Home')][string]$Edition = 'Pro',
    [string]$Iso = '',
    [switch]$NoStickDoc,
    [string]$Dev = '',     # z. B. 'VS,CODE': Visual Studio / VS Code nach der Windows-Installation automatisch einrichten
    [switch]$Test          # nur fuer Tests: virtuelle Platten erlauben
)

$ErrorActionPreference = 'Continue'
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch {}
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
$Repo = 'Orgoner-DE/OrgonerKit'
$LogDir = Join-Path $env:ProgramData '2H4Y\AutoInstall'
New-Item -ItemType Directory -Force -Path $LogDir -ErrorAction SilentlyContinue | Out-Null
$LogFile = Join-Path $LogDir ('Lauf-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.log')

function Out-Line([string]$t) { [Console]::Out.WriteLine($t); [Console]::Out.Flush(); try { Add-Content -LiteralPath $LogFile -Value $t -Encoding UTF8 } catch {} }
function Out-Step([int]$n, [string]$t) { Out-Line "##STEP $n/$script:Steps $t" }
function Out-Ok([string]$t)   { Out-Line "##OK $t" }
function Out-Warn([string]$t) { Out-Line "##WARN $t" }
function Out-Info([string]$t) { Out-Line "   $t" }
function Out-Fail([string]$t) {
    Out-Line "##FAIL $t"
    if ($script:Mounted) { Dismount-DiskImage -ImagePath $script:Mounted -ErrorAction SilentlyContinue | Out-Null }
    if ($script:TmpWim) { Remove-Item -LiteralPath $script:TmpWim -Force -ErrorAction SilentlyContinue }
    exit 1
}

$Keys = @{ Pro = 'VK7JG-NPHTM-C97JM-9MPGT-3V66T'; Home = 'YTMG3-N6DKC-DKB77-7M9GH-8HVX7' }   # generische Installationsschluessel

# ------------------------------------------------------------------ Liste
if ($List) {
    $ed = 'Pro'
    try { if ((Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion').EditionID -match '^Core') { $ed = 'Home' } } catch {}
    $sticks = @(Get-Disk | Where-Object { ($_.BusType -eq 'USB' -or ($Test -and $_.BusType -match 'Virtual')) -and -not $_.IsBoot -and -not $_.IsSystem -and $_.Size -gt 0 } | ForEach-Object {
        $l = (@(Get-Partition -DiskNumber $_.Number -ErrorAction SilentlyContinue | Where-Object DriveLetter | ForEach-Object { "$($_.DriveLetter):" }) -join ' ')
        [ordered]@{ Number = $_.Number; Name = $_.FriendlyName; SizeGB = [math]::Round($_.Size / 1GB, 1); Letters = $l }
    })
    $iso = Get-ChildItem "$env:USERPROFILE\Downloads", "$env:USERPROFILE\Desktop" -Filter 'Win10*.iso' -File -ErrorAction SilentlyContinue | Where-Object { $_.Length -gt 3GB } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    [Console]::Out.WriteLine(([ordered]@{ Sticks = $sticks; Edition = $ed; Iso = $(if ($iso) { $iso.FullName } else { '' }) } | ConvertTo-Json -Depth 4 -Compress))
    exit 0
}

if (-not (New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { Out-Fail 'Administratorrechte noetig' }
$script:Steps = 7
Out-Info "2H4Y AutoInstall - Protokoll: $LogFile"

# ------------------------------------------------------------------ 1 Stick pruefen (noch nichts aendern)
Out-Step 1 'Stick pruefen'
$d = Get-Disk -Number $Disk -ErrorAction SilentlyContinue
if (-not $d) { Out-Fail "Datentraeger $Disk nicht gefunden - Stick neu einstecken und NEU LADEN" }
if ($d.IsBoot -or $d.IsSystem) { Out-Fail 'Das ist die Windows-Festplatte - abgebrochen' }
if (-not $Test -and $d.BusType -ne 'USB') { Out-Fail "Datentraeger $Disk ist kein USB-Stick - abgebrochen" }
if ($d.Size -lt 7GB) { Out-Fail ("Stick zu klein ({0:N1} GB) - mind. 8 GB noetig" -f ($d.Size / 1GB)) }
if ($d.IsReadOnly) { Out-Fail 'Stick ist schreibgeschuetzt (Schalter am Stick/Adapter?)' }
Out-Ok ("{0}, {1:N1} GB" -f $d.FriendlyName, ($d.Size / 1GB))

# ------------------------------------------------------------------ 2 ISO besorgen
Out-Step 2 'Windows-10-ISO besorgen'
function Get-IsoLink {
    $ua = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36'
    $sid = [guid]::NewGuid().ToString(); $prof = '606624d44113'
    try { Invoke-WebRequest -Uri "https://vlscppe.microsoft.com/tags?org_id=y6jn8c31&session_id=$sid" -UserAgent $ua -UseBasicParsing -TimeoutSec 20 | Out-Null } catch {}
    try {
        $js = (Invoke-WebRequest -Uri "https://ov-df.microsoft.com/mdt.js?instanceId=560dc9f3-1aa5-4a2f-b63c-9e18f8d0e175&PageId=si&session_id=$sid" -UserAgent $ua -UseBasicParsing -TimeoutSec 20).Content
        $w = [regex]::Match($js, '[?&]w=([A-F0-9]+)').Groups[1].Value; $rt = [regex]::Match($js, 'rticks="\+?(\d+)').Groups[1].Value
        if ($w -and $rt) { Invoke-WebRequest -Uri ("https://ov-df.microsoft.com/?session_id=$sid&CustomerId=560dc9f3-1aa5-4a2f-b63c-9e18f8d0e175&PageId=si&w=$w&mdt=" + [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds() + "&rticks=$rt") -UserAgent $ua -UseBasicParsing -TimeoutSec 20 | Out-Null }
    } catch {}
    $sku = $null
    foreach ($i in 1..3) {
        try {
            $r = Invoke-RestMethod -Uri "https://www.microsoft.com/software-download-connector/api/getskuinformationbyproductedition?profile=$prof&productEditionId=2618&SKU=undefined&friendlyFileName=undefined&Locale=de-DE&sessionID=$sid" -UserAgent $ua -TimeoutSec 30
            $sku = $r.Skus | Where-Object { $_.Language -eq 'German' } | Select-Object -First 1
            if ($sku) { break }
        } catch {}
        Start-Sleep 2
    }
    if (-not $sku) { throw 'Microsoft liefert keine Sprachliste' }
    $r = Invoke-RestMethod -Uri "https://www.microsoft.com/software-download-connector/api/GetProductDownloadLinksBySku?profile=$prof&productEditionId=undefined&SKU=$($sku.Id)&friendlyFileName=undefined&Locale=de-DE&sessionID=$sid" -UserAgent $ua -Headers @{ Referer = 'https://www.microsoft.com/de-de/software-download/windows10ISO' } -TimeoutSec 30
    if ($r.PSObject.Properties.Name -contains 'Errors' -and $r.Errors) { throw ('Microsoft: ' + (($r.Errors | ForEach-Object { $_.Value }) -join ' ')) }
    $o = $r.ProductDownloadOptions | Where-Object { $_.Uri -match 'x64' } | Select-Object -First 1
    if (-not $o) { throw 'kein 64-Bit-Link' }
    return $o.Uri
}

if (-not $Iso) {
    $have = Get-ChildItem "$env:USERPROFILE\Downloads", "$env:USERPROFILE\Desktop" -Filter 'Win10*.iso' -File -ErrorAction SilentlyContinue | Where-Object { $_.Length -gt 3GB } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($have) { $Iso = $have.FullName; Out-Info "vorhandene ISO wird benutzt: $Iso" }
    else {
        $dst = Join-Path "$env:USERPROFILE\Downloads" 'Win10_22H2_German_x64.iso'
        $drive = Get-PSDrive -Name $dst.Substring(0, 1)
        if ($drive.Free -lt 14GB) { Out-Fail ("zu wenig Platz auf {0}: ({1:N1} GB frei, 14 GB noetig fuer ISO + Arbeitsdatei)" -f $dst.Substring(0, 1), ($drive.Free / 1GB)) }
        Out-Info 'frage bei Microsoft nach dem Download (Windows 10 22H2, Deutsch, 64 Bit) ...'
        try { $url = Get-IsoLink } catch { Out-Fail ("Microsoft gibt den Download gerade nicht frei ({0}). Loesung: 'Eigene ISO' waehlen - ISO mit dem Media Creation Tool von Microsoft erstellen." -f $_.Exception.Message) }
        Out-Info 'lade ca. 6 GB - je nach Leitung 10-60 Minuten (der Stick ist noch unberuehrt) ...'
        $part = "$dst.part"
        $ok = $false
        try {
            Import-Module BitsTransfer -ErrorAction Stop
            $job = Start-BitsTransfer -Source $url -Destination $part -DisplayName '2H4Y Windows 10' -Priority Foreground -Asynchronous -ErrorAction Stop
            $last = -1
            while ($job.JobState -in 'Connecting', 'Transferring', 'Queued', 'TransientError') {
                Start-Sleep 3
                if ($job.BytesTotal -gt 0) { $pc = [int](100 * $job.BytesTransferred / $job.BytesTotal); if ($pc -ne $last -and $pc % 5 -eq 0) { Out-Info ("Download {0} % ({1:N1} / {2:N1} GB)" -f $pc, ($job.BytesTransferred / 1GB), ($job.BytesTotal / 1GB)); $last = $pc } }
            }
            if ($job.JobState -eq 'Transferred') { Complete-BitsTransfer -BitsJob $job; $ok = $true }
            else { Out-Warn "BITS: $($job.JobState) $($job.ErrorDescription)"; Remove-BitsTransfer -BitsJob $job -ErrorAction SilentlyContinue }
        } catch { Out-Warn "BITS nicht moeglich: $($_.Exception.Message)" }
        if (-not $ok) {
            Out-Info 'normaler Download ...'
            try { $pp = $ProgressPreference; $ProgressPreference = 'SilentlyContinue'; Invoke-WebRequest -Uri $url -OutFile $part -UseBasicParsing -ErrorAction Stop; $ProgressPreference = $pp; $ok = $true }
            catch { Out-Fail "Download fehlgeschlagen: $($_.Exception.Message)" }
        }
        if ((Get-Item -LiteralPath $part).Length -lt 3GB) { Remove-Item -LiteralPath $part -Force; Out-Fail 'Download unvollstaendig' }
        Move-Item -LiteralPath $part -Destination $dst -Force
        $Iso = $dst
    }
}
if (-not (Test-Path -LiteralPath $Iso)) { Out-Fail "ISO nicht gefunden: $Iso" }
Out-Ok $Iso

# ------------------------------------------------------------------ 3 ISO pruefen
Out-Step 3 'ISO pruefen'
$src = $Iso
$script:Mounted = $null
if (-not (Get-Item -LiteralPath $Iso).PSIsContainer) {
    try {
        $Iso = (Resolve-Path -LiteralPath $Iso).Path
        $img = Get-DiskImage -ImagePath $Iso -ErrorAction SilentlyContinue
        if (-not $img -or -not $img.Attached) { $img = Mount-DiskImage -ImagePath $Iso -PassThru -ErrorAction Stop; $script:Mounted = $Iso }
        $letter = $null
        foreach ($i in 1..10) { Start-Sleep 1; $letter = (Get-DiskImage -ImagePath $Iso | Get-Volume -ErrorAction SilentlyContinue).DriveLetter; if ($letter) { break } }
        if (-not $letter) { Out-Fail 'ISO eingebunden, aber ohne Laufwerksbuchstaben' }
        $src = "$($letter):\"
    } catch { Out-Fail "ISO laesst sich nicht oeffnen (kaputt?): $($_.Exception.Message)" }
}
$wim = @('sources\install.wim', 'sources\install.esd') | ForEach-Object { Join-Path $src $_ } | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
if (-not $wim -or -not (Test-Path -LiteralPath (Join-Path $src 'sources\boot.wim'))) { Out-Fail 'Das ist keine Windows-Installations-ISO' }
try { $images = @(Get-WindowsImage -ImagePath $wim -ErrorAction Stop) } catch { Out-Fail "Windows-Abbild nicht lesbar: $($_.Exception.Message)" }
$pick = $images | Where-Object { $_.ImageName -match "^Windows 10 $Edition$" } | Select-Object -First 1
if (-not $pick -and $images.Count -eq 1) { $pick = $images[0] }
if (-not $pick) { Out-Fail ("Windows 10 $Edition ist nicht in dieser ISO (" + (($images | ForEach-Object ImageName) -join ', ') + ')') }
$info = Get-WindowsImage -ImagePath $wim -Index $pick.ImageIndex
$build = 0; if ($info.Version) { $build = ([version]$info.Version).Build }
if ($build -ge 22000) { Out-Fail "Das ist eine Windows-11-ISO (Build $build) - bitte Windows 10 nehmen" }
$srcFiles = @(Get-ChildItem -LiteralPath $src -Recurse -File -Force | Where-Object { $_.FullName -ne $wim -and $_.Name -ne 'autorun.inf' })
$srcBytes = ($srcFiles | Measure-Object Length -Sum).Sum
$need = $srcBytes + $pick.ImageSize * 0.75 + 300MB
Out-Ok ("{0} (Build {1}), {2} Setup-Dateien" -f $pick.ImageName, $build, $srcFiles.Count)
$tmpDrive = Get-PSDrive -Name $env:TEMP.Substring(0, 1)
if ($tmpDrive.Free -lt 7GB) { Out-Fail ("zu wenig Platz auf {0}: fuer die Arbeitsdatei ({1:N1} GB frei, 7 GB noetig)" -f $env:TEMP.Substring(0, 1), ($tmpDrive.Free / 1GB)) }

# ------------------------------------------------------------------ 4 Formatieren (ab hier wird der Stick geloescht)
Out-Step 4 'Stick formatieren (FAT32)'
$mb = [math]::Floor(([math]::Min([int64]$d.Size - 8MB, 32GB - 8MB)) / 1MB)    # Windows formatiert FAT32 bis 32 GB
$letter = $null
foreach ($try in 1..3) {
    $free = 'WVUTSRQPONMLKJIHG'.ToCharArray() | Where-Object { -not (Test-Path "$($_):\") } | Select-Object -First 1
    $dp = Join-Path $env:TEMP 'h4y-format.txt'
    @("select disk $Disk", 'attributes disk clear readonly', 'online disk noerr', 'clean', 'convert mbr noerr', "create partition primary size=$mb",
      'select partition 1', 'active', 'format fs=fat32 quick label=WIN10', "assign letter=$free", 'exit') | Set-Content -LiteralPath $dp -Encoding ASCII
    $o = & diskpart.exe /s $dp 2>&1 | Out-String
    Start-Sleep 3
    $v = Get-Volume -DriveLetter $free -ErrorAction SilentlyContinue
    if ($v -and $v.FileSystem -eq 'FAT32') { $letter = $free; break }
    Out-Warn "Formatieren Versuch $try ging nicht - wiederhole"
    ($o -split "`r?`n" | Where-Object { $_ -match 'Fehler|error|nicht|not' } | Select-Object -First 3) | ForEach-Object { Out-Info $_ }
    Start-Sleep 4
}
if (-not $letter) { Out-Fail 'Formatieren fehlgeschlagen. Stick ab- und wieder anstecken (anderer USB-Anschluss), dann nochmal.' }
$root = "$($letter):\"
if ($d.Size -gt 33GB) { Out-Info 'Hinweis: genutzt werden 32 GB (FAT32-Grenze von Windows), der Rest bleibt frei' }
Out-Ok ("Laufwerk {0}: FAT32, {1:N1} GB" -f $letter, ((Get-Volume -DriveLetter $letter).Size / 1GB))
if ((Get-Volume -DriveLetter $letter).SizeRemaining -lt $need) { Out-Fail ("Stick zu klein fuer diese ISO ({0:N1} GB noetig)" -f ($need / 1GB)) }

# ------------------------------------------------------------------ 5 Setup-Dateien kopieren
Out-Step 5 'Setup-Dateien kopieren'
$rs = $src.TrimEnd('\'); if ($rs -match '^[A-Za-z]:$') { $rs += '\.' }
& robocopy.exe $rs "$($letter):\." /E /XF install.wim install.esd autorun.inf /R:2 /W:2 /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { Out-Fail "Kopieren fehlgeschlagen (robocopy $LASTEXITCODE) - Stick defekt oder abgezogen?" }
Get-ChildItem -LiteralPath $root -Recurse -Force -File | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReadOnly } | ForEach-Object { $_.Attributes = $_.Attributes -bxor [IO.FileAttributes]::ReadOnly }
Out-Ok ("{0} Dateien kopiert" -f $srcFiles.Count)

# ------------------------------------------------------------------ 6 Windows-Abbild (nur die gewaehlte Edition, FAT32-gerecht)
Out-Step 6 "Windows 10 $Edition vorbereiten (5-20 Minuten)"
$script:TmpWim = Join-Path $env:TEMP ('h4y-' + [guid]::NewGuid().ToString('N') + '.wim')
try { Export-WindowsImage -SourceImagePath $wim -SourceIndex $pick.ImageIndex -DestinationImagePath $script:TmpWim -CompressionType max -ErrorAction Stop | Out-Null }
catch { Out-Fail "Abbild-Export fehlgeschlagen: $($_.Exception.Message)" }
$sz = (Get-Item -LiteralPath $script:TmpWim).Length
$dstSrc = Join-Path $root 'sources'
if ($sz -lt 4000MB) {
    Copy-Item -LiteralPath $script:TmpWim -Destination (Join-Path $dstSrc 'install.wim') -Force -ErrorAction Stop
    Out-Info ("install.wim {0:N2} GB" -f ($sz / 1GB))
} else {
    $o = & dism.exe /English /Split-Image "/ImageFile:$($script:TmpWim)" "/SWMFile:$(Join-Path $dstSrc 'install.swm')" /FileSize:3800 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) { Out-Fail "Teilen fehlgeschlagen (DISM $LASTEXITCODE)" }
    Out-Info ("install.wim {0:N2} GB -> in Teile < 4 GB zerlegt (FAT32)" -f ($sz / 1GB))
}
Remove-Item -LiteralPath $script:TmpWim -Force -ErrorAction SilentlyContinue; $script:TmpWim = $null
Out-Ok 'Windows-Abbild auf dem Stick'

# Autoskript
$cmp = 'processorArchitecture="amd64" publicKeyToken="31bf3856ad364e35" language="neutral" versionScope="nonSxS" xmlns:wcm="http://schemas.microsoft.com/WMIConfig/2002/State" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"'
$intl = "      <InputLocale>0407:00000407</InputLocale>`n      <SystemLocale>de-DE</SystemLocale>`n      <UILanguage>de-DE</UILanguage>`n      <UserLocale>de-DE</UserLocale>`n"
$xml = @"
<?xml version="1.0" encoding="utf-8"?>
<!-- 2H4Y // AUTO-INSTALL - Windows 10 $Edition. Die Auswahl der Festplatte bleibt bewusst von Hand. -->
<unattend xmlns="urn:schemas-microsoft-com:unattend">
  <settings pass="windowsPE">
    <component name="Microsoft-Windows-International-Core-WinPE" $cmp>
      <SetupUILanguage><UILanguage>de-DE</UILanguage></SetupUILanguage>
$intl    </component>
    <component name="Microsoft-Windows-Setup" $cmp>
      <UserData>
        <AcceptEula>true</AcceptEula>
        <ProductKey><Key>$($Keys[$Edition])</Key><WillShowUI>OnError</WillShowUI></ProductKey>
      </UserData>
      <ImageInstall><OSImage>
        <InstallFrom><MetaData wcm:action="add"><Key>/IMAGE/INDEX</Key><Value>1</Value></MetaData></InstallFrom>
        <WillShowUI>OnError</WillShowUI>
      </OSImage></ImageInstall>
      <DiskConfiguration><WillShowUI>Always</WillShowUI></DiskConfiguration>
    </component>
  </settings>
  <settings pass="specialize">
    <component name="Microsoft-Windows-Shell-Setup" $cmp>
      <TimeZone>W. Europe Standard Time</TimeZone>
    </component>
  </settings>
  <settings pass="oobeSystem">
    <component name="Microsoft-Windows-International-Core" $cmp>
$intl    </component>
    <component name="Microsoft-Windows-Shell-Setup" $cmp>
      <OOBE>
        <HideEULAPage>true</HideEULAPage>
        <HideOEMRegistrationScreen>true</HideOEMRegistrationScreen>
        <HideOnlineAccountScreens>true</HideOnlineAccountScreens>
        <ProtectYourPC>3</ProtectYourPC>
      </OOBE>
      <FirstLogonCommands>
        <SynchronousCommand wcm:action="add">
          <Order>1</Order>
          <Description>Windows Update oeffnen (ESU-Anmeldung)</Description>
          <CommandLine>cmd /c start "" ms-settings:windowsupdate</CommandLine>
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
$ua = Join-Path $root 'autounattend.xml'
[IO.File]::WriteAllText($ua, ($xml -replace "`r?`n", "`r`n"), (New-Object Text.UTF8Encoding($false)))
try { [xml](Get-Content -LiteralPath $ua -Raw) | Out-Null } catch { Out-Fail 'Autoskript fehlerhaft' }
[IO.File]::WriteAllText((Join-Path $root 'LIESMICH-2H4Y.txt'), ("2H4Y AutoInstall - Windows 10 $Edition`r`nPC neu starten, Boot-Menue (F12/F11/Esc/F8), diesen Stick waehlen.`r`nIm Setup bei der Partitionsauswahl die Partitionen der INTERNEN Platte loeschen > Weiter.`r`nGebaut: " + (Get-Date -Format 'dd.MM.yyyy HH:mm') + "`r`n"), [Text.Encoding]::UTF8)

# Visual Studio / VS Code: Skript immer auf den Stick (spaeter einschaltbar), Auswahl nur wenn gewuenscht
$devSrc = Join-Path $PSScriptRoot '2H4Y-Dev.ps1'
if (Test-Path -LiteralPath $devSrc) {
    $devDir = Join-Path $root '2H4Y\DEV'; New-Item -ItemType Directory -Force -Path $devDir | Out-Null
    Copy-Item -LiteralPath $devSrc -Destination $devDir -Force
    $oem = Join-Path $root 'sources\$OEM$\$$\Setup\Scripts'; New-Item -ItemType Directory -Force -Path $oem | Out-Null
    Copy-Item -LiteralPath $devSrc -Destination $oem -Force
    $sel = @($Dev -split ',' | ForEach-Object { $_.Trim().ToUpper() } | Where-Object { $_ -in 'VS', 'CODE' })
    if ($sel) {
        [IO.File]::WriteAllText((Join-Path $oem '2H4Y-Dev.txt'), (($sel -join "`r`n") + "`r`n"), [Text.Encoding]::ASCII)
        Out-Info ("nach der Windows-Installation wird automatisch eingerichtet: " + (($sel | ForEach-Object { if ($_ -eq 'VS') { 'Visual Studio 2026' } else { 'VS Code' } }) -join ' + '))
    } else { Out-Info 'Visual Studio: aus (spaeter einschaltbar: StickDoc > V oder 2H4Y\DEV\2H4Y-Dev.ps1)' }
} else { Out-Warn '2H4Y-Dev.ps1 fehlt neben dem Programm - Visual-Studio-Option uebersprungen' }

# BIOS-Start fuer alte PCs (UEFI braucht nichts weiter)
$bs = Join-Path $src 'boot\bootsect.exe'
if (Test-Path -LiteralPath $bs) {
    $o = & $bs /nt60 "$($letter):" /force /mbr 2>&1 | Out-String
    if ($LASTEXITCODE -eq 0) { Out-Info 'Startbereich fuer alte BIOS-PCs geschrieben' } else { Out-Warn 'BIOS-Startbereich nicht geschrieben - UEFI-Start geht trotzdem' }
}

# StickDoc als Zugabe (darf fehlen - nie ein Grund zum Abbruch)
if (-not $NoStickDoc) {
    try {
        $rels = Invoke-RestMethod -Uri "https://api.github.com/repos/$Repo/releases?per_page=60" -Headers @{ 'User-Agent' = '2H4Y-AutoInstall' } -TimeoutSec 15 -ErrorAction Stop
        $best = $null
        foreach ($r in $rels) { if ($r.draft -or -not $r.tag_name.StartsWith('stickdoc-')) { continue }; try { $v = [version]$r.tag_name.Substring(9) } catch { continue }; if (-not $best -or $v -gt $best.V) { $best = [pscustomobject]@{ V = $v; R = $r } } }
        $za = $best.R.assets | Where-Object { $_.name -like '*.zip' } | Select-Object -First 1
        $z = Join-Path $env:TEMP 'h4y-stickdoc.zip'
        $pp = $ProgressPreference; $ProgressPreference = 'SilentlyContinue'
        Invoke-WebRequest -Uri $za.browser_download_url -OutFile $z -UseBasicParsing -ErrorAction Stop
        $ProgressPreference = $pp
        $x = Join-Path $env:TEMP ('h4y-sd-' + [guid]::NewGuid().ToString('N'))
        Expand-Archive -LiteralPath $z -DestinationPath $x -Force
        Remove-Item -LiteralPath (Join-Path $x 'autorun.inf') -Force -ErrorAction SilentlyContinue
        Copy-Item -Path (Join-Path $x '*') -Destination $root -Recurse -Force
        Remove-Item -LiteralPath $x, $z -Recurse -Force -ErrorAction SilentlyContinue
        Out-Info "StickDoc v$($best.V) als Zugabe (START.cmd am PC)"
    } catch { Out-Info 'StickDoc-Zugabe uebersprungen (kein GitHub) - der Windows-Stick ist trotzdem vollstaendig' }
}

# ------------------------------------------------------------------ 7 Pruefen
Out-Step 7 'Stick pruefen'
$bad = 0
foreach ($f in $srcFiles) {
    $rel = $f.FullName.Substring($src.TrimEnd('\').Length).TrimStart('\')
    $t = Join-Path $root $rel
    $g = Get-Item -LiteralPath $t -Force -ErrorAction SilentlyContinue
    if (-not $g -or $g.Length -ne $f.Length) { $bad++; if ($bad -le 5) { Out-Info "falsch/fehlt: $rel" } }
}
if ($bad) { Out-Fail "$bad Datei(en) auf dem Stick fehlen oder sind kaputt - Stick defekt? Bitte anderen Stick nehmen." }
$parts = @(Get-ChildItem -LiteralPath $dstSrc -Filter 'install*.swm' -File) + @(Get-ChildItem -LiteralPath $dstSrc -Filter 'install.wim' -File)
if (-not $parts) { Out-Fail 'Windows-Abbild fehlt auf dem Stick' }
foreach ($p in $parts) { if ($p.Length -ge 4GB) { Out-Fail "$($p.Name) ist groesser als 4 GB - geht auf FAT32 nicht" } }
$first = $parts | Sort-Object Name | Select-Object -First 1
try { $chk = Get-WindowsImage -ImagePath $first.FullName -Index 1 -ErrorAction Stop; Out-Info ("Abbild lesbar: {0}" -f $chk.ImageName) } catch { Out-Fail 'Windows-Abbild auf dem Stick nicht lesbar' }
foreach ($req in 'bootmgr', 'efi\boot\bootx64.efi', 'sources\boot.wim', 'autounattend.xml') { if (-not (Test-Path -LiteralPath (Join-Path $root $req))) { Out-Fail "$req fehlt" } }
if ($script:Mounted) { Dismount-DiskImage -ImagePath $script:Mounted -ErrorAction SilentlyContinue | Out-Null; $script:Mounted = $null }
try { Write-VolumeCache -DriveLetter $letter -ErrorAction Stop } catch {}
Out-Ok ("Alles geprueft: {0} Dateien + Windows-Abbild ({1} Teil/e)" -f $srcFiles.Count, $parts.Count)
Out-Ok "FERTIG - Stick $root ist ein bootfaehiger Windows-10-$Edition-Installationsstick"
Out-Line '##DONE'
exit 0
