param([string]$CacheRoot=(Join-Path $env:USERPROFILE '.gradle/caches/modules-2/files-2.1/net.java.dev.jna/jna/5.15.0'))
$ErrorActionPreference='Stop'
$entries=@(
    @{kind='jar';file='host-deps/jna-5.15.0.jar';cache='1ee1d80ff44f08280188f7c0e740d57207841ac/jna-5.15.0.jar';sha256='a564158d28ab5127fc6a958028ed54279fe0999662c46425b6a3b09a2a52094d'},
    @{kind='pom';file='host-deps/jna-5.15.0.pom';cache='774a2dbc4251854d21be6b33d0669e8c6967e997/jna-5.15.0.pom';sha256='276602ff367a4c39155daecc1e8cb54f4789e5d80df90a3a8b6603f1deb59e05'}
)
New-Item -ItemType Directory -Path (Join-Path $PSScriptRoot 'host-deps') -Force | Out-Null
foreach($entry in $entries){
    $destination=Join-Path $PSScriptRoot $entry.file
    if(-not (Test-Path -LiteralPath $destination)){
        $source=Join-Path $CacheRoot $entry.cache
        if((Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash.ToLowerInvariant() -ne $entry.sha256){throw 'Cached JNA hash differs; refusing import'}
        Copy-Item -LiteralPath $source -Destination $destination
    }
    if((Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash.ToLowerInvariant() -ne $entry.sha256){throw 'Imported JNA hash differs; refusing use'}
}
Write-Output 'JNA_CACHE_IMPORT_PASS 5.15.0; network used=false; guest classpath inclusion=false'
