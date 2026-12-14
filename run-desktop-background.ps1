$ErrorActionPreference = 'Stop'
$logDir = Join-Path $env:TEMP 'ehviewer-desktop'
New-Item -ItemType Directory -Force -Path $logDir | Out-Null
$out = Join-Path $logDir 'out.log'
$err = Join-Path $logDir 'err.log'
$script = Join-Path $PSScriptRoot 'run-desktop.ps1'

Start-Process -FilePath 'powershell.exe' `
    -ArgumentList @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$script`"") `
    -WindowStyle Hidden `
    -RedirectStandardOutput $out `
    -RedirectStandardError $err

Write-Host 'EhViewer Desktop is starting in the background.'
Write-Host "Logs: $logDir"
Start-Sleep -Milliseconds 500
