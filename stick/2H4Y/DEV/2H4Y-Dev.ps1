<#
  2H4Y // DEV  -  2HARD4YOU // MITTELTHUERINGEN 777  -  Hergestellt von 2h4ycompany
  Richtet Visual Studio Community 2026 und/oder Visual Studio Code ein (direkt von Microsoft).

  2H4Y-Dev.ps1 -What VS,CODE      jetzt installieren
  2H4Y-Dev.ps1 -Auto              nach der Windows-Installation: liest 2H4Y-Dev.txt daneben;
                                  ohne Internet -> beim naechsten Anmelden nochmal (bis 10 Versuche)
  2H4Y-Dev.ps1 -Status            was ist installiert
  Gleiche Datei in AutoInstall, StickDoc (Kategorie V), StickFlash und 2H4Y System.
#>
[CmdletBinding()]
param([string[]]$What = @(), [switch]$Auto, [switch]$Status, [switch]$NoPause)

$ErrorActionPreference = 'Continue'
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
$Here = Split-Path -Parent $MyInvocation.MyCommand.Path
$LogDir = Join-Path $env:ProgramData '2H4Y'
New-Item -ItemType Directory -Force -Path $LogDir -ErrorAction SilentlyContinue | Out-Null
$Log = Join-Path $LogDir 'Dev.log'
function Say([string]$t, [string]$c = 'Gray') { Write-Host $t -ForegroundColor $c; try { Add-Content -LiteralPath $Log -Value ((Get-Date -Format 'yyyy-MM-dd HH:mm:ss') + '  ' + $t) -Encoding UTF8 } catch {} }

$VsWhere = Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio\Installer\vswhere.exe'
function Get-VS { if (Test-Path -LiteralPath $VsWhere) { $j = & $VsWhere -products * -format json 2>$null | Out-String; if ($j.Trim()) { return @($j | ConvertFrom-Json) } }; return @() }
function Get-Code { foreach ($p in "$env:ProgramFiles\Microsoft VS Code\Code.exe", "$env:LOCALAPPDATA\Programs\Microsoft VS Code\Code.exe") { if (Test-Path -LiteralPath $p) { return $p } }; return $null }

function Show-Status {
    $vs = Get-VS
    if ($vs) { foreach ($v in $vs) { Say ("[OK] {0}  v{1}" -f $v.displayName, $v.installationVersion) 'Green' } } else { Say '[--] Visual Studio: nicht installiert' 'DarkGray' }
    $c = Get-Code
    if ($c) { Say ("[OK] Visual Studio Code  v{0}" -f (Get-Item -LiteralPath $c).VersionInfo.ProductVersion) 'Green' } else { Say '[--] Visual Studio Code: nicht installiert' 'DarkGray' }
}

function Test-Net { try { $r = Invoke-WebRequest -Uri 'https://aka.ms/vs/18/stable/vs_community.exe' -Method Head -UseBasicParsing -TimeoutSec 15 -MaximumRedirection 5; return $true } catch { return $false } }

function Get-File([string]$url, [string]$dst) {
    try { Import-Module BitsTransfer -ErrorAction Stop; Start-BitsTransfer -Source $url -Destination $dst -ErrorAction Stop; return (Test-Path -LiteralPath $dst) } catch {}
    try { $pp = $ProgressPreference; $ProgressPreference = 'SilentlyContinue'; Invoke-WebRequest -Uri $url -OutFile $dst -UseBasicParsing -ErrorAction Stop; $ProgressPreference = $pp; return $true } catch { Say "[XX] Download fehlgeschlagen: $($_.Exception.Message)" 'Red'; return $false }
}

function Test-Signed([string]$f) {
    $s = Get-AuthenticodeSignature -LiteralPath $f
    if ($s.Status -ne 'Valid' -or $s.SignerCertificate.Subject -notmatch 'O=Microsoft Corporation') { Say "[XX] $([IO.Path]::GetFileName($f)): keine gueltige Microsoft-Signatur - verworfen" 'Red'; Remove-Item -LiteralPath $f -Force -ErrorAction SilentlyContinue; return $false }
    return $true
}

function Install-VS {
    if (Get-VS) { Say '[OK] Visual Studio ist schon da' 'Green'; return $true }
    $b = [Environment]::OSVersion.Version.Build
    if (-not [Environment]::Is64BitOperatingSystem) { Say '[XX] Visual Studio braucht 64-Bit-Windows' 'Red'; return $false }
    if ($b -lt 19044) { Say "[XX] Visual Studio 2026 braucht Windows 10 21H2 oder neuer (hier Build $b) - erst Windows Update" 'Red'; return $false }
    $free = (Get-PSDrive -Name $env:SystemDrive.Substring(0, 1)).Free
    if ($free -lt 20GB) { Say ("[XX] zu wenig Platz auf {0} ({1:N0} GB frei, 20 GB noetig)" -f $env:SystemDrive, ($free / 1GB)) 'Red'; return $false }
    Say '>> Visual Studio Community 2026 (C#/.NET-Desktop + C++) - ca. 8-15 GB, 20-60 Minuten ...' 'Cyan'
    $f = Join-Path $env:TEMP 'vs_community.exe'
    if (-not (Get-File 'https://aka.ms/vs/18/stable/vs_community.exe' $f)) { return $false }
    if (-not (Test-Signed $f)) { return $false }
    $a = '--passive --wait --norestart --nocache --locale de-DE --add Microsoft.VisualStudio.Workload.ManagedDesktop --add Microsoft.VisualStudio.Workload.NativeDesktop --includeRecommended'
    $p = Start-Process -FilePath $f -ArgumentList $a -Wait -PassThru
    Remove-Item -LiteralPath $f -Force -ErrorAction SilentlyContinue
    if ($p.ExitCode -eq 0 -or $p.ExitCode -eq 3010) { Say ('[OK] Visual Studio installiert' + $(if ($p.ExitCode -eq 3010) { ' - Neustart noetig' } else { '' })) 'Green'; return $true }
    Say "[XX] Visual Studio Installer Exitcode $($p.ExitCode) (Protokolle: %TEMP%\dd_*.log)" 'Red'; return $false
}

function Install-Code {
    if (Get-Code) { Say '[OK] VS Code ist schon da' 'Green'; return $true }
    Say '>> Visual Studio Code ...' 'Cyan'
    $f = Join-Path $env:TEMP 'VSCodeSetup-x64.exe'
    if (-not (Get-File 'https://update.code.visualstudio.com/latest/win32-x64/stable' $f)) { return $false }
    if (-not (Test-Signed $f)) { return $false }
    $p = Start-Process -FilePath $f -ArgumentList '/VERYSILENT /NORESTART /MERGETASKS=!runcode,desktopicon,addcontextmenufiles,addcontextmenufolders,associatewithfiles,addtopath' -Wait -PassThru
    Remove-Item -LiteralPath $f -Force -ErrorAction SilentlyContinue
    if ($p.ExitCode -eq 0 -and (Get-Code)) { Say '[OK] VS Code installiert' 'Green'; return $true }
    Say "[XX] VS Code Setup Exitcode $($p.ExitCode)" 'Red'; return $false
}

if (-not (New-Object Security.Principal.WindowsPrincipal([Security.Principal.WindowsIdentity]::GetCurrent())).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    if ($Status) { Show-Status; exit 0 }
    Say 'Starte mit Administratorrechten neu ...' 'Yellow'
    $args2 = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$($MyInvocation.MyCommand.Path)`"")
    if ($What) { $args2 += @('-What', ($What -join ',')) }; if ($Auto) { $args2 += '-Auto' }; if ($NoPause) { $args2 += '-NoPause' }
    Start-Process powershell.exe -Verb RunAs -ArgumentList $args2; exit 0
}

Say '2H4Y // DEV - Visual Studio einrichten' 'Magenta'
if ($Status) { Show-Status; exit 0 }

$cfg = Join-Path $Here '2H4Y-Dev.txt'
if ($Auto) {
    if (-not (Test-Path -LiteralPath $cfg)) { Say 'nichts eingeschaltet (2H4Y-Dev.txt fehlt)'; exit 0 }
    $What = @((Get-Content -LiteralPath $cfg) | ForEach-Object { $_.Trim().ToUpper() } | Where-Object { $_ -in 'VS', 'CODE' })
}
$What = @($What | ForEach-Object { $_ -split ',' } | ForEach-Object { $_.Trim().ToUpper() } | Where-Object { $_ })
if (-not $What) { Say 'Aufruf: 2H4Y-Dev.ps1 -What VS,CODE' 'Yellow'; exit 1 }

$tries = 0; $tf = Join-Path $LogDir 'Dev.tries'
if ($Auto) { try { $tries = [int](Get-Content -LiteralPath $tf -ErrorAction Stop) } catch {}; $tries++; Set-Content -LiteralPath $tf -Value $tries }

if (-not (Test-Net)) {
    Say '[!!] kein Internet' 'Yellow'
    if ($Auto -and $tries -lt 10) {
        $cmd = "powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Minimized -File `"$($MyInvocation.MyCommand.Path)`" -Auto -NoPause"
        New-ItemProperty -Path 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\RunOnce' -Name '2H4Y-Dev' -Value $cmd -PropertyType String -Force | Out-Null
        Say "   naechster Versuch beim naechsten Anmelden ($tries/10) - oder spaeter StickDoc > V" 'Yellow'
    }
    if (-not $NoPause) { Read-Host 'Enter' | Out-Null }
    exit 2
}

$ok = $true
if ($What -contains 'CODE') { if (-not (Install-Code)) { $ok = $false } }
if ($What -contains 'VS') { if (-not (Install-VS)) { $ok = $false } }
Show-Status
if ($Auto -and $ok) { Remove-Item -LiteralPath $cfg, $tf -Force -ErrorAction SilentlyContinue; Say 'fertig - laeuft nicht nochmal' 'Green' }
if (-not $NoPause) { Read-Host 'Enter' | Out-Null }
if ($ok) { exit 0 } else { exit 1 }
