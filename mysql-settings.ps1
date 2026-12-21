# Load this script from a child PowerShell process. Credentials are never stored in a file.
$port = Read-Host "MySQL port (Enter for 3306)"
if ([string]::IsNullOrWhiteSpace($port)) { $port = "3306" }
if ($port -notmatch '^[0-9]{1,5}$' -or [int]$port -lt 1 -or [int]$port -gt 65535) { throw "Invalid MySQL port." }
$dbUser = Read-Host "MySQL username (Enter for stockpilot)"
if ([string]::IsNullOrWhiteSpace($dbUser)) { $dbUser = "stockpilot" }
$secure = Read-Host "MySQL database password" -AsSecureString
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
  $env:STOCKPILOT_DB_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
} finally {
  [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
}
$env:STOCKPILOT_DB_USER = $dbUser
$env:STOCKPILOT_MYSQL_PORT = $port
$env:STOCKPILOT_DB_URL = "jdbc:mysql://127.0.0.1:${port}/stockpilot_v4?serverTimezone=UTC"
