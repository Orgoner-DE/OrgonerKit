# Laedt die WebView2-Runtime direkt von Microsoft und startet sie nur mit gueltiger Microsoft-Signatur
$ErrorActionPreference = 'Stop'; $ProgressPreference = 'SilentlyContinue'
try {
  [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
  $f = Join-Path $PSScriptRoot 'MicrosoftEdgeWebview2Setup.exe'
  Invoke-WebRequest 'https://go.microsoft.com/fwlink/p/?LinkId=2124703' -OutFile $f -UseBasicParsing
  $s = Get-AuthenticodeSignature $f
  if ($s.Status -ne 'Valid' -or $s.SignerCertificate.Subject -notmatch 'O=Microsoft Corporation') { exit 2 }
  exit (Start-Process $f '/silent /install' -Wait -PassThru).ExitCode
} catch { exit 1 }
