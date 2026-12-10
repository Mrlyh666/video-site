# 一键验收：后端全量测试 + 前端测试 + 前端构建
# 用法（仓库根目录）：pwsh scripts/verify.ps1
# 任何一步失败都会立刻退出，退出码非 0。
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

if (-not $env:MYSQL_PASSWORD) { $env:MYSQL_PASSWORD = '1234' }

Write-Host "[1/2] 后端测试 ..." -ForegroundColor Cyan
Push-Location "$root\backend"
try {
    mvn -q -gs settings.xml test
    if ($LASTEXITCODE -ne 0) { throw "后端测试失败（mvn test 退出码 $LASTEXITCODE）" }
} finally {
    Pop-Location
}

Write-Host "[2/2] 前端测试 + 构建 ..." -ForegroundColor Cyan
Push-Location "$root\frontend"
try {
    npm run verify
    if ($LASTEXITCODE -ne 0) { throw "前端测试或构建失败（npm run verify 退出码 $LASTEXITCODE）" }
} finally {
    Pop-Location
}

Write-Host "验收全部通过 ✔" -ForegroundColor Green