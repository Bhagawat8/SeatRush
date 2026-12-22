$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\local-db.ps1"
if (!$env:SEATRUSH_GATE_KEY) {
    $gateKey = Join-Path $root '.local\gate-key'
    if (!(Test-Path $gateKey)) {
        $random = New-Object byte[] 32
        [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($random)
        [Convert]::ToBase64String($random) | Set-Content -Encoding ascii $gateKey
    }
    $env:SEATRUSH_GATE_KEY = (Get-Content -Raw $gateKey).Trim()
}
if (!$env:SEATRUSH_ADMIN_KEY) {
    $adminKey = Join-Path $root '.local\admin-key'
    if (!(Test-Path $adminKey)) {
        $random = New-Object byte[] 32
        [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($random)
        [Convert]::ToBase64String($random) | Set-Content -Encoding ascii $adminKey
    }
    $env:SEATRUSH_ADMIN_KEY = (Get-Content -Raw $adminKey).Trim()
}
Push-Location "$PSScriptRoot\..\backend"
try {
    & .\mvnw.cmd -B -ntp verify
    if ($LASTEXITCODE) { throw 'Backend verification failed' }
    $jar = Get-Item 'target\seatrush-*.jar'
    Copy-Item $jar.FullName '..\.local\api.jar' -Force
    $java = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin\java.exe" } else { 'java.exe' }
    $env:SEATRUSH_TEST_STAFF = 'true'
    & $java -jar '..\.local\api.jar'
} finally {
    Pop-Location
}
