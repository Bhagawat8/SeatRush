$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\local-db.ps1"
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
