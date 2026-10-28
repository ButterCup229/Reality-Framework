$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$entries = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'client-render-mods.lock.json') -Raw | ConvertFrom-Json
$headers = @{ 'User-Agent' = 'RealityFramework-local-compatibility-test/1.0' }
foreach ($entry in $entries) {
    if ([IO.Path]::GetFileName($entry.filename) -ne $entry.filename) { throw 'Expected a plain JAR filename' }
    foreach ($client in @('run', 'run-client2')) {
        $mods = Join-Path $projectRoot "versions/neoforge-1.21.1/$client/mods"
        New-Item -ItemType Directory -Force -Path $mods | Out-Null
        $destination = Join-Path $mods $entry.filename
        if ((Test-Path -LiteralPath $destination) -and
                (Get-FileHash -LiteralPath $destination -Algorithm SHA512).Hash -eq $entry.sha512) {
            Write-Output "Already verified: $client/$($entry.filename)"
            continue
        }
        $download = "$destination.download"
        Invoke-WebRequest -Uri $entry.url -Headers $headers -OutFile $download
        if ((Get-FileHash -LiteralPath $download -Algorithm SHA512).Hash -ne $entry.sha512) {
            throw "SHA512 mismatch; unverified download was not installed: $download"
        }
        Move-Item -LiteralPath $download -Destination $destination -Force
        Write-Output "Installed and verified: $client/$($entry.filename)"
    }
}
