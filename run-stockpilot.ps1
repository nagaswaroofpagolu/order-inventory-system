$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
if (!(Test-Path "static-react/app.js") -or !(Test-Path "target/stockpilot-4.0.0.jar")) {
    throw "Run setup-and-verify-windows.bat first to build and verify StockPilot."
}
. "$PSScriptRoot/mysql-settings.ps1"
Write-Host "Open http://127.0.0.1:8003 after startup. The terminal prints the admin and staff demo passwords."
try {
    & java -jar "target/stockpilot-4.0.0.jar"
    if ($LASTEXITCODE -ne 0) { throw "StockPilot failed to start." }
} finally {
    Remove-Item Env:STOCKPILOT_DB_PASSWORD -ErrorAction SilentlyContinue
}
