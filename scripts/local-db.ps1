# Dot-source to load credentials for this terminal. Data stays inside the checkout.
param([switch]$Stop)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$bin = Join-Path $root '.tools\node_modules\@embedded-postgres\windows-x64\native\bin'
$data = Join-Path $root '.local\data'
$key = Join-Path $root '.local\db-password'
if (!(Test-Path "$bin\pg_ctl.exe")) {
    throw 'Install the Windows development tools first (see README).'
}
if ($Stop) {
    & "$bin\pg_ctl.exe" -D $data -m fast -w stop
    return
}
if (!(Test-Path "$data\PG_VERSION")) {
    New-Item -ItemType Directory -Force (Join-Path $root '.local') | Out-Null
    if (!(Test-Path $key)) {
        $bytes = New-Object byte[] 32
        [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
        [Convert]::ToBase64String($bytes) | Set-Content -Encoding ascii $key
    }
    & "$bin\initdb.exe" -U seatrush -D $data -A scram-sha-256 "--pwfile=$key" -E UTF8 --locale=C
    if ($LASTEXITCODE) { throw 'Could not initialize PostgreSQL' }
}
& "$bin\pg_ctl.exe" -D $data status | Out-Null
if ($LASTEXITCODE) {
    & "$bin\pg_ctl.exe" -D $data -l (Join-Path $root '.local\postgres.log') -o '-p 55432 -h 127.0.0.1' -w start
    if ($LASTEXITCODE) { throw 'Could not start PostgreSQL. Check .local/postgres.log' }
}
$env:DB_URL = 'jdbc:postgresql://127.0.0.1:55432/postgres'
$env:DB_USER = 'seatrush'
$env:DB_PASSWORD = (Get-Content -Raw $key).Trim()
$env:SPRING_PROFILES_ACTIVE = 'demo'
$jdk = Get-ChildItem "$root\.tools\jdk-21*" -Directory | Select-Object -First 1
if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
