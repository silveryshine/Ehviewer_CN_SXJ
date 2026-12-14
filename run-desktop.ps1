$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $repo

$jdk = $env:EHV_JDK_HOME
if (-not $jdk) {
    $base = Join-Path $env:LOCALAPPDATA 'ehviewer-build\jdk21'
    if (Test-Path $base) {
        $candidate = Get-ChildItem $base -Directory |
            Where-Object { Test-Path (Join-Path $_.FullName 'bin\java.exe') } |
            Select-Object -First 1
        if ($candidate) { $jdk = $candidate.FullName }
    }
}
if (-not $jdk -or -not (Test-Path (Join-Path $jdk 'bin\java.exe'))) {
    throw 'JDK 21 not found. Set EHV_JDK_HOME to a JDK 21 directory.'
}
$env:JAVA_HOME = $jdk
$env:Path = (Join-Path $jdk 'bin') + ';' + $env:Path

$gradle = $env:EHV_GRADLE_BIN
if (-not $gradle) {
    $candidate = Join-Path $env:LOCALAPPDATA 'ehviewer-build\gradle\gradle-9.6.0\bin\gradle.bat'
    if (Test-Path $candidate) { $gradle = $candidate }
}
if (-not $gradle) {
    $cmd = Get-Command gradle -ErrorAction SilentlyContinue
    if ($cmd) { $gradle = $cmd.Source }
}
if (-not $gradle) {
    throw 'Gradle not found. Set EHV_GRADLE_BIN to gradle.bat.'
}

Write-Host "JDK:    $jdk"
Write-Host "Gradle: $gradle"
Write-Host 'Starting EhViewer Desktop...'
& $gradle :desktop:run --configure-on-demand @args
exit $LASTEXITCODE
