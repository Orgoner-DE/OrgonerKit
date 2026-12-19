$ErrorActionPreference = "SilentlyContinue"
$AppDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$HtmlFile = Join-Path $AppDir "1312er-BRETT-PRO-X.html"
$IcoFile = Join-Path $AppDir "1312er_BRETT_PRO_X.ico"
$ProfileDir = Join-Path $AppDir "AppProfile"

$htmlBytes = [System.IO.File]::ReadAllBytes($HtmlFile)
$icoBytes = if (Test-Path $IcoFile) { [System.IO.File]::ReadAllBytes($IcoFile) } else { [byte[]]@() }

function Launch-AppWindow($url) {
    $browsers = @(
        "C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe",
        "C:\Program Files\Microsoft\Edge\Application\msedge.exe",
        "C:\Program Files\Google\Chrome\Application\chrome.exe",
        "C:\Program Files (x86)\Google\Chrome\Application\chrome.exe"
    )
    foreach ($b in $browsers) {
        if (Test-Path $b) {
            Start-Process $b -ArgumentList "--app=`"$url`" --user-data-dir=`"$ProfileDir`" --window-size=1500,940 --autoplay-policy=no-user-gesture-required --disable-background-timer-throttling --disable-renderer-backgrounding --disable-backgrounding-occluded-windows"
            return
        }
    }
    Start-Process $url
}

# Find free localhost port (13120..13140)
$listener = $null
$port = 13120
for ($p = 13120; $p -le 13140; $p++) {
    try {
        $l = New-Object System.Net.Sockets.TcpListener([System.Net.IPAddress]::Loopback, $p)
        $l.Start()
        $listener = $l
        $port = $p
        break
    } catch {
        continue
    }
}

if (-not $listener) {
    # Fallback: open file directly
    Launch-AppWindow ("file:///" + ($HtmlFile -replace "\\", "/" -replace " ", "%20"))
    exit
}

$url = "http://localhost:$port/"
Launch-AppWindow $url

$lastSeen = Get-Date
$shutdownAt = $null
$startGrace = (Get-Date).AddSeconds(25)

try {
    while ($true) {
        if ($listener.Pending()) {
            $client = $listener.AcceptTcpClient()
            $client.ReceiveTimeout = 1000
            $stream = $client.GetStream()
            $buf = New-Object byte[] 4096
            $read = 0
            try { $read = $stream.Read($buf, 0, $buf.Length) } catch {}
            if ($read -gt 0) {
                $req = [System.Text.Encoding]::ASCII.GetString($buf, 0, $read)
                $firstLine = ($req -split "`r`n")[0]
                $path = "/"
                if ($firstLine -match "^[A-Z]+\s+([^\s]+)") { $path = $matches[1] }

                if ($path -eq "/ping") {
                    $lastSeen = Get-Date
                    $shutdownAt = $null
                    $hdr = "HTTP/1.1 200 OK`r`nContent-Length: 2`r`nConnection: close`r`n`r`nOK"
                    $b = [System.Text.Encoding]::ASCII.GetBytes($hdr)
                    $stream.Write($b, 0, $b.Length)
                } elseif ($path -eq "/shutdown") {
                    $shutdownAt = (Get-Date).AddSeconds(4)
                    $hdr = "HTTP/1.1 200 OK`r`nContent-Length: 3`r`nConnection: close`r`n`r`nBYE"
                    $b = [System.Text.Encoding]::ASCII.GetBytes($hdr)
                    $stream.Write($b, 0, $b.Length)
                } elseif ($path -eq "/favicon.ico") {
                    $hdr = "HTTP/1.1 200 OK`r`nContent-Type: image/x-icon`r`nContent-Length: $($icoBytes.Length)`r`nConnection: close`r`n`r`n"
                    $hb = [System.Text.Encoding]::ASCII.GetBytes($hdr)
                    $stream.Write($hb, 0, $hb.Length)
                    if ($icoBytes.Length -gt 0) { $stream.Write($icoBytes, 0, $icoBytes.Length) }
                } else {
                    $lastSeen = Get-Date
                    $shutdownAt = $null
                    $hdr = "HTTP/1.1 200 OK`r`nContent-Type: text/html; charset=utf-8`r`nCache-Control: no-store`r`nContent-Length: $($htmlBytes.Length)`r`nConnection: close`r`n`r`n"
                    $hb = [System.Text.Encoding]::ASCII.GetBytes($hdr)
                    $stream.Write($hb, 0, $hb.Length)
                    $stream.Write($htmlBytes, 0, $htmlBytes.Length)
                }
            }
            $client.Close()
        } else {
            Start-Sleep -Milliseconds 25
            $now = Get-Date
            if ($shutdownAt -and $now -gt $shutdownAt) { break }
            if ($now -gt $startGrace -and ($now - $lastSeen).TotalSeconds -gt 25) { break }
        }
    }
} finally {
    $listener.Stop()
}
