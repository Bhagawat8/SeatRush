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
Push-Location "$PSScriptRoot\..\backend"
try {
    & .\mvnw.cmd -B -ntp verify
    if ($LASTEXITCODE) { throw 'Backend verification failed' }
    $jar = Get-Item 'target\seatrush-*.jar'
    Copy-Item $jar.FullName '..\.local\api.jar' -Force
    $java = if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin\java.exe" } else { 'java.exe' }
    & $java -jar '..\.local\api.jar'
} finally {
    Pop-Location
}
