param([switch]$Offline)
$ErrorActionPreference='Stop'
$lock=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'dependencies.lock.json') -Raw | ConvertFrom-Json
foreach($entry in $lock.entries){
    if($entry.file -notmatch '^dependencies/(guest|host|mods)/[A-Za-z0-9_.-]+\.(jar|pom)$' -or $entry.source -notmatch '^https://(repo\.maven\.apache\.org/maven2/|cdn\.modrinth\.com/data/(umyGl7zF|sk9knFPE)/versions/)' -or $entry.sha256 -notmatch '^[a-f0-9]{64}$'){throw 'Invalid pinned dependency entry'}
    $destination=Join-Path $PSScriptRoot $entry.file
    if(-not (Test-Path -LiteralPath $destination)){
        New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
        $fileName=Split-Path -Leaf $entry.file
        $previousDirectory=if($entry.scope -eq 'host'){'host-deps'}else{'deps'}
        $previous=Join-Path $PSScriptRoot "../tools/js-runtime-probe/$previousDirectory/$fileName"
        if((Test-Path -LiteralPath $previous) -and (Get-FileHash -LiteralPath $previous -Algorithm SHA256).Hash.ToLowerInvariant() -eq $entry.sha256){Copy-Item -LiteralPath $previous -Destination $destination}
        else{
            if($Offline){throw "Pinned dependency not cached: $($entry.coordinate)"}
            Invoke-WebRequest -Uri $entry.source -OutFile ($destination+'.download') -TimeoutSec 60
            if((Get-FileHash -LiteralPath ($destination+'.download') -Algorithm SHA256).Hash.ToLowerInvariant() -ne $entry.sha256){throw 'Downloaded dependency hash mismatch'}
            Move-Item -LiteralPath ($destination+'.download') -Destination $destination
        }
    }
    if((Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash.ToLowerInvariant() -ne $entry.sha256){throw "Pinned dependency differs: $($entry.file)"}
}
Write-Output "PINNED_JAVASCRIPT_DEPENDENCIES_PASS $($lock.entries.Count) artifacts"
