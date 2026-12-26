<#
  2H4Y // STICKDOC AutoGuard - laeuft von allein (Aufgabenplanung, Konto SYSTEM)
  Ausloeser: bei jedem Windows-Start und/oder beim Einstecken eines Datentraegers.
  Liegt als geschuetzte Kopie in C:\ProgramData\2H4Y\StickDoc - startet keinen Code vom Stick.
  Startet den PC nie neu und loescht nichts.
#>
$ErrorActionPreference = 'Continue'
$Dir   = Split-Path -Parent $MyInvocation.MyCommand.Path
$Log   = Join-Path $Dir 'AutoGuard.log'
$State = Join-Path $Dir 'state.json'

function Log([string]$t) {
    $line = '{0:yyyy-MM-dd HH:mm:ss}  {1}' -f (Get-Date), $t
    try {
        if ((Test-Path -LiteralPath $Log) -and (Get-Item -LiteralPath $Log).Length -gt 1MB) { Move-Item -LiteralPath $Log -Destination "$Log.old" -Force }
        Add-Content -LiteralPath $Log -Value $line -Encoding UTF8
    } catch {}
    $script:Lines += $line
}
$script:Lines = @()

# ---- nur eine Instanz
$mtx = New-Object System.Threading.Mutex($false, 'Global\2H4Y-StickDoc-AutoGuard')
if (-not $mtx.WaitOne(0)) { exit 0 }

try {
    # ---- Konfiguration
    $cfg = @{ AutoUpdateSignatures = $true; AutoQuickScan = $true; AutoScanSticks = $true; AutoHealthReport = $true; AutoBootOrderCheck = $true }
    try {
        $j = Get-Content -LiteralPath (Join-Path $Dir 'config.json') -Raw -Encoding UTF8 | ConvertFrom-Json
        foreach ($k in @($cfg.Keys)) { if ($j.PSObject.Properties.Name -contains $k) { $cfg[$k] = [bool]$j.$k } }
    } catch {}
    $stickId = (Get-Content -LiteralPath (Join-Path $Dir 'STICK.ID') -ErrorAction SilentlyContinue | Select-Object -First 1)

    # ---- Zustand (wann was zuletzt lief)
    $st = @{}
    try { $o = Get-Content -LiteralPath $State -Raw | ConvertFrom-Json; foreach ($p in $o.PSObject.Properties) { $st[$p.Name] = [datetime]$p.Value } } catch {}
    function Due([string]$key, [timespan]$every) { return (-not $st.ContainsKey($key)) -or (((Get-Date) - $st[$key]) -gt $every) }
    function Mark([string]$key) { $st[$key] = Get-Date }

    $ver = (Get-Content -LiteralPath (Join-Path $Dir 'VERSION') -ErrorAction SilentlyContinue | Select-Object -First 1)
    Log "=== AutoGuard v$ver auf $env:COMPUTERNAME"

    # ---- Defender-Signaturen (hoechstens alle 4 h)
    if ($cfg.AutoUpdateSignatures -and (Due 'sig' (New-TimeSpan -Hours 4))) {
        try { Update-MpSignature -ErrorAction Stop; Log 'Signaturen: aktualisiert'; Mark 'sig' } catch { Log "Signaturen: FEHLER $($_.Exception.Message)" }
    }

    # ---- Gesundheit (hoechstens alle 6 h)
    if ($cfg.AutoHealthReport -and (Due 'health' (New-TimeSpan -Hours 6))) {
        try {
            $s = Get-MpComputerStatus -ErrorAction Stop
            Log ("Defender: aktiv={0} echtzeit={1} signatur={2}d" -f $s.AntivirusEnabled, $s.RealTimeProtectionEnabled, $s.AntivirusSignatureAge)
            if (-not $s.RealTimeProtectionEnabled) { Log 'WARNUNG: Echtzeitschutz ist AUS' }
        } catch { Log 'Defender: nicht erreichbar' }
        foreach ($v in Get-Volume | Where-Object { $_.DriveLetter -and $_.DriveType -eq 'Fixed' -and $_.Size -gt 0 }) {
            $free = [math]::Round($v.SizeRemaining / $v.Size * 100)
            if ($free -lt 10) { Log "WARNUNG: Laufwerk $($v.DriveLetter): nur $free % frei" }
            if ($v.HealthStatus -ne 'Healthy') { Log "WARNUNG: Laufwerk $($v.DriveLetter): $($v.HealthStatus)" }
        }
        foreach ($d in Get-PhysicalDisk -ErrorAction SilentlyContinue | Where-Object { $_.HealthStatus -ne 'Healthy' }) { Log "WARNUNG: Datentraeger $($d.FriendlyName): $($d.HealthStatus)" }
        Mark 'health'
    }

    # ---- Bootreihenfolge (Fehler 1962) - nur melden
    if ($cfg.AutoBootOrderCheck -and $env:firmware_type -eq 'UEFI' -and (Due 'boot' (New-TimeSpan -Hours 12))) {
        $txt = (& bcdedit.exe /enum '{fwbootmgr}' /v 2>&1 | Out-String)
        if ($txt -match 'displayorder\s+(\{[0-9a-fA-F-]+\})') {
            $first = $Matches[1].ToLower()
            if ($first -eq '{9dea862c-5cdd-4e70-acc1-f32b344d4795}') { Log 'Boot: Windows Boot Manager an erster Stelle' }
            elseif ((& bcdedit.exe /enum $first 2>&1 | Out-String) -match 'description\s+.*2H4Y') { Log 'Boot: Stick-Start erzwungen (2H4Y) - ohne Stick startet Windows' }
            else { Log 'WARNUNG: Windows Boot Manager NICHT an erster Stelle (Fehler 1962 moeglich) - StickDoc > Start & Boot > Bootreihenfolge' }
        }
        Mark 'boot'
    }

    # ---- Wechseldatentraeger scannen (jeder Stick hoechstens alle 15 min)
    $ourStick = $null
    $removable = @(Get-Volume | Where-Object { $_.DriveLetter -and $_.DriveType -eq 'Removable' })
    foreach ($v in $removable) {
        $root = "$($v.DriveLetter):\"
        $idf = Join-Path $root '2H4Y\STICK.ID'
        if ($stickId -and (Test-Path -LiteralPath $idf) -and ((Get-Content -LiteralPath $idf -ErrorAction SilentlyContinue | Select-Object -First 1) -eq $stickId)) { $ourStick = $root }
        if (-not $cfg.AutoScanSticks) { continue }
        $key = 'stick-' + ($v.UniqueId -replace '[^0-9A-Za-z]', '')
        if (-not (Due $key (New-TimeSpan -Minutes 15))) { continue }
        try { Start-MpScan -ScanType CustomScan -ScanPath $root -ErrorAction Stop; Log "Stick $root ($($v.FileSystemLabel)): gescannt"; Mark $key }
        catch { Log "Stick $($root): Scan-FEHLER $($_.Exception.Message)" }
    }

    # ---- Schnellscan (hoechstens 1x pro Tag)
    if ($cfg.AutoQuickScan -and (Due 'quick' (New-TimeSpan -Hours 20))) {
        try { Start-MpScan -ScanType QuickScan -ErrorAction Stop; Log 'Schnellscan: fertig'; Mark 'quick' } catch { Log "Schnellscan: FEHLER $($_.Exception.Message)" }
    }

    # ---- neue Funde der letzten 24 h
    $hits = @(Get-MpThreatDetection -ErrorAction SilentlyContinue | Where-Object { $_.InitialDetectionTime -gt (Get-Date).AddDays(-1) })
    if ($hits.Count -gt 0) { Log "ALARM: $($hits.Count) Bedrohung(en) in 24 h - Windows-Sicherheit > Schutzverlauf ansehen" }

    # ---- Zustand sichern, Protokoll auf den eigenen Stick
    $o = @{}; foreach ($k in $st.Keys) { $o[$k] = $st[$k].ToString('o') }
    ($o | ConvertTo-Json) | Set-Content -LiteralPath $State -Encoding UTF8
    if ($ourStick) {
        $rd = Join-Path $ourStick '2H4Y\REPORTS'
        New-Item -ItemType Directory -Force -Path $rd -ErrorAction SilentlyContinue | Out-Null
        Add-Content -LiteralPath (Join-Path $rd "AutoGuard-$env:COMPUTERNAME.log") -Value $script:Lines -Encoding UTF8 -ErrorAction SilentlyContinue
    }
    Log '=== fertig'
}
finally { $mtx.ReleaseMutex() }
