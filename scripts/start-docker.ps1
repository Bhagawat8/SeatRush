# PowerShell 7. Run in a checkout you trust. Secrets stay in the ignored .local directory.
[CmdletBinding()]
param([switch]$Stop, [switch]$TestBrowser)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$secrets = Join-Path $root '.local'
function Read-SeatRushSecret([string]$Name) {
    $file = Join-Path $secrets $Name
    if (!(Test-Path -LiteralPath $file)) {
        $bytes = New-Object byte[] 32
        $random = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $random.GetBytes($bytes) } finally { $random.Dispose() }
        [Convert]::ToBase64String($bytes) | Set-Content -LiteralPath $file -Encoding ascii
    }
    return (Get-Content -LiteralPath $file -Raw).Trim()
}

$names = 'DB_PASSWORD','SEATRUSH_ADMIN_KEY','SEATRUSH_GATE_KEY','DB_PORT','WEB_PORT','TEST_BASE_URL','SEATRUSH_TEST_STAFF','SEATRUSH_SUPPORT','SEATRUSH_OWNER'
$previous = @{}
foreach ($name in $names) { $previous[$name] = [Environment]::GetEnvironmentVariable($name) }
Push-Location $root
try {
    New-Item -ItemType Directory -Force $secrets | Out-Null
    $env:DB_PASSWORD = Read-SeatRushSecret 'p8-password'
    $env:SEATRUSH_ADMIN_KEY = Read-SeatRushSecret 'p8-admin'
    $env:SEATRUSH_GATE_KEY = Read-SeatRushSecret 'p8-gate'
    $env:SEATRUSH_TEST_STAFF = 'true'
    if (Test-Path .local/customer.properties) {
        Get-Content .local/customer.properties | ForEach-Object {
            if ($_ -match '^(SEATRUSH_SUPPORT|SEATRUSH_OWNER)=(.+)$') {
                [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2].Trim())
            }
        }
    }
    $env:DB_PORT = '55433'
    $env:WEB_PORT = '18080'
    $env:TEST_BASE_URL = 'http://127.0.0.1:18080'
    if ($Stop) {
        docker compose -p seatrush8 --profile full stop
        if ($LASTEXITCODE) { throw 'Could not stop SeatRush.' }
        return
    }
    docker compose -p seatrush8 --profile full up --build --wait --wait-timeout 200
    if ($LASTEXITCODE) { throw 'Check Docker Desktop and the SeatRush container logs.' }
    Write-Host "SeatRush is ready at $env:TEST_BASE_URL"
    if ($TestBrowser) {
        node scripts/smoke.mjs
        if ($LASTEXITCODE) { throw 'Release check failed.' }
        npm.cmd --prefix frontend test -- --workers=1
        if ($LASTEXITCODE) { throw 'Browser tests failed.' }
    }
} finally {
    Pop-Location
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name, $previous[$name]) }
}
