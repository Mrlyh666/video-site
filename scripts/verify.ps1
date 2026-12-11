# verify.ps1 - one-shot gate: backend full tests + frontend test & build
#
# Usage (repo root):
#   pwsh scripts/verify.ps1
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\verify.ps1
#
# ASCII-only on purpose: Windows PowerShell 5.1 decodes BOM-less files as ANSI(GBK),
# and any CJK literal here becomes a syntax error (easy when a tool rewrites the file
# and drops the BOM). Keep this file ASCII.
#
# History / why it looks like this:
#   1) `mvn ...; if ($LASTEXITCODE -ne 0)` is unreliable when the script is spawned by
#      a Node.js child process: $LASTEXITCODE can be empty, so $null -ne 0 is always
#      true -> phantom failure. Read the child ExitCode instead.
#   2) Start-Process on the resolved command failed with "not a valid Win32
#      application": in the spawned environment PATHEXT is incomplete, so
#      `Get-Command mvn` resolved the extensionless Unix shell script `mvn` shipped in
#      Maven's bin/ instead of `mvn.cmd`. Always ask for the explicit `.cmd`.
#   3) $env:ComSpec can be empty there too, so it falls back to the system32 path.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

if (-not $env:MYSQL_PASSWORD) { $env:MYSQL_PASSWORD = '1234' }

# Some tool-runner process trees expose an incomplete PATHEXT (missing .CMD), which breaks
# `npm`/`mvn` resolution inside nested cmd.exe calls (e.g. package.json "verify" script).
if ($env:PATHEXT -notmatch '\.CMD') {
    $env:PATHEXT = '.COM;.EXE;.BAT;.CMD;.VBS;.VBE;.JS;.JSE;.WSF;.WSH;.MSC'
}

function Invoke-Checked([string]$exe, [string[]]$argList, [string]$label) {
    $cmd = Get-Command $exe -ErrorAction Stop
    $cmdExe = $env:ComSpec
    if (-not $cmdExe -or -not (Test-Path $cmdExe)) { $cmdExe = 'C:\Windows\System32\cmd.exe' }
    if (-not (Test-Path $cmdExe)) { throw 'cmd.exe not found' }

    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $cmdExe
    $psi.UseShellExecute = $false
    $psi.WorkingDirectory = (Get-Location).Path
    $quoted = $argList | ForEach-Object { if ($_ -match '\s') { '"' + $_ + '"' } else { $_ } }
    $tail = ''
    if ($quoted) { $tail = ' ' + ($quoted -join ' ') }
    $psi.Arguments = '/c ""' + $cmd.Source + '"' + $tail + '"'

    $p = [System.Diagnostics.Process]::Start($psi)
    $p.WaitForExit()
    if ($p.ExitCode -ne 0) { throw "$label failed (exit code $($p.ExitCode))" }
}

Write-Host "[1/2] Backend tests ..." -ForegroundColor Cyan
# VERIFY_MVN_EXTRA: optional extra maven args, e.g. '-Dsurefire.forkCount=0' when the
# surefire forked JVM cannot start in a non-interactive process tree (MCP/tool callers).
$mvnExtra = @()
if ($env:VERIFY_MVN_EXTRA) { $mvnExtra = @($env:VERIFY_MVN_EXTRA -split '\s+' | Where-Object { $_ }) }
Push-Location "$root\backend"
try {
    Invoke-Checked 'mvn.cmd' (@('-q', '-gs', 'settings.xml') + $mvnExtra + @('test')) 'backend tests'
} finally {
    Pop-Location
}

Write-Host "[2/2] Frontend tests + build ..." -ForegroundColor Cyan
Push-Location "$root\frontend"
try {
    Invoke-Checked 'npm.cmd' @('run', 'verify') 'frontend test/build'
} finally {
    Pop-Location
}

Write-Host "ALL CHECKS PASSED" -ForegroundColor Green