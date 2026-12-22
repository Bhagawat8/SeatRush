param([string]$Project = 'seatrush8', [string]$BaseUrl = 'http://127.0.0.1:18080', [long]$ShowId = 0)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$source = (Resolve-Path (Join-Path $PSScriptRoot 'load-test.js')).Path
$expected = (Resolve-Path (Join-Path $root 'scripts')).Path
if (-not $source.StartsWith($expected, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Load test script must stay inside the SeatRush workspace.'
}

$arguments = @(
    'run','--rm','--network',"${Project}_default",
    '--mount',"type=bind,source=$source,target=/load-test.js,readonly",
    'grafana/k6:latest','run','-e','API_BASE=http://app:8080'
)
if ($ShowId) { $arguments += @('-e', "SHOW_ID=$ShowId") }
$arguments += '/load-test.js'
& docker @arguments
if ($LASTEXITCODE) { throw 'The local concurrent-seat test failed.' }
