$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
if (!(Test-Path "static-react/app.js")) { throw "Run npm install and npm run build first." }
Write-Host "The SQL file create-databases.sql must be executed once in MySQL Workbench first."
. "$PSScriptRoot/mysql-settings.ps1"
# Dedicated application test credentials (not database credentials). Not written to disk.
$env:STOCKPILOT_ADMIN_PASSWORD = [Guid]::NewGuid().ToString("N")
$env:STOCKPILOT_STAFF_PASSWORD = [Guid]::NewGuid().ToString("N")
try {
    & mvn.cmd -B verify
    $code = $LASTEXITCODE
    if ($code -ne 0) { throw "Maven verification failed (exit $code). Check the first error above." }
    Write-Host "Spring Boot / real MySQL integration tests passed."
} finally {
    Remove-Item Env:STOCKPILOT_DB_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:STOCKPILOT_ADMIN_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:STOCKPILOT_STAFF_PASSWORD -ErrorAction SilentlyContinue
}
