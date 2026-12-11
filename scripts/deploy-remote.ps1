param([switch]$DryRun)

# deploy-remote.ps1 - deploy to 192.168.1.101 (fixed flow, called by MCP deploy.run)
#
# Usage (repo root):
#   pwsh scripts/deploy-remote.ps1            # real deploy (build jar + dist first)
#   pwsh scripts/deploy-remote.ps1 -DryRun    # validate artifacts and print steps only
#
# Credentials are read from tools/mcp-videoserver/.env (SSH_HOST/SSH_PORT/SSH_USER/SSH_PASS),
# which is gitignored. ASCII-only on purpose (see verify.ps1 note); param() must come
# before any executable statement (comments are fine).
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $root 'tools\mcp-videoserver\.env'

if (Test-Path $envFile) {
    Get-Content $envFile | ForEach-Object {
        $line = $_.Trim()
        if ($line -and -not $line.StartsWith('#') -and $line.Contains('=')) {
            $i = $line.IndexOf('=')
            $k = $line.Substring(0, $i).Trim()
            $v = $line.Substring($i + 1).Trim()
            if (-not [Environment]::GetEnvironmentVariable($k)) {
                [Environment]::SetEnvironmentVariable($k, $v, 'Process')
            }
        }
    }
} else {
    throw "missing credentials file: $envFile"
}

$scriptPath = Join-Path $root 'scripts\deploy-remote.py'
# Repo path contains spaces ("...\claude code\..."); quote the single argument.
$argLine = '"' + $scriptPath + '"'
if ($DryRun) { $argLine += ' --dry-run' }

$python = (Get-Command python -ErrorAction Stop).Source
$p = Start-Process -FilePath $python -ArgumentList $argLine -NoNewWindow -Wait -PassThru -WorkingDirectory $root
if ($p.ExitCode -ne 0) { throw "deploy failed (exit code $($p.ExitCode))" }
Write-Host "DEPLOY OK" -ForegroundColor Green