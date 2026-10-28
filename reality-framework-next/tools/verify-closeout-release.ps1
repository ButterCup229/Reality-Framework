param([string]$JarPath = '')
$ErrorActionPreference = 'Stop'
$project = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
if (!$JarPath) { $JarPath = Join-Path $project 'versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
function Read-Entry($archive, [string]$name) {
    $entry = $archive.GetEntry($name)
    if (!$entry) { throw "Missing archive entry: $name" }
    $stream = $entry.Open(); $memory = [IO.MemoryStream]::new()
    try { $stream.CopyTo($memory); return ,$memory.ToArray() }
    finally { $stream.Dispose(); $memory.Dispose() }
}
function Hash-Bytes([byte[]]$bytes) {
    $digest = [Security.Cryptography.SHA256]::Create()
    try { return [BitConverter]::ToString($digest.ComputeHash($bytes)).Replace('-','').ToLowerInvariant() }
    finally { $digest.Dispose() }
}
$archive = [IO.Compression.ZipFile]::OpenRead([IO.Path]::GetFullPath($JarPath))
try {
    foreach ($name in @('META-INF/neoforge.mods.toml','META-INF/jarjar/metadata.json','META-INF/jarjar/com.reality.common-0.1.0.jar','META-INF/jarjar/com.reality.core-0.1.0.jar','com/reality/neoforge/client/peek/PeekIrisPipeline.class','com/reality/neoforge/client/peek/PeekSectionPresence.class','com/reality/neoforge/client/media/ClientMediaPlayback.class','com/reality/neoforge/client/media/ClientScreenEffects.class')) {
        if (!$archive.GetEntry($name)) { throw "Required release entry missing: $name" }
    }
    foreach ($entry in $archive.Entries) {
        if ($entry.FullName -match '(GameTests|Smoke(?:\$.*)?)\.class$|^(org/graalvm/|com/oracle/truffle/|com/reality/scriptworker/).*\.class$') {
            throw "Development or private engine class on game classpath: $($entry.FullName)"
        }
    }
    $metadata = [Text.Encoding]::UTF8.GetString((Read-Entry $archive 'META-INF/neoforge.mods.toml'))
    $sodiumDependencies = @([regex]::Split($metadata, '(?m)^\[\[dependencies\.[^\]]+\]\]') | Where-Object { $_ -match '(?m)^\s*modId\s*=\s*"sodium"\s*$' })
    if ($sodiumDependencies.Count -ne 1) { throw 'Expected exactly one Sodium dependency declaration' }
    foreach ($line in @('type="required"','versionRange="[0.8.13+mc1.21.1]"','ordering="AFTER"','side="CLIENT"')) {
        if ($sodiumDependencies[0] -notmatch ('(?m)^\s*' + [regex]::Escape($line) + '\s*$')) { throw "Unexpected Sodium dependency: missing $line" }
    }
    foreach ($name in @('SodiumPeekGate','SodiumPeekBackend')) {
        if (!$archive.GetEntry("com/reality/neoforge/compat/sodium/$name.class")) { throw "Missing default renderer class: $name" }
    }
    Write-Output 'SODIUM_CLIENT_DEPENDENCY_PASS required=0.8.13+mc1.21.1 side=CLIENT not_bundled=true'
    if ($archive.Entries | Where-Object { $_.FullName -match '^net/caffeinemc/|^META-INF/jarjar/.*sodium.*\.jar$' }) { throw 'Sodium must not be embedded in Reality Framework' }
    foreach ($configName in @('reality.common.mixins.json','reality.client.mixins.json','reality.compat.mixins.json')) {
        $config = [Text.Encoding]::UTF8.GetString((Read-Entry $archive $configName)) | ConvertFrom-Json
        foreach ($mixin in (@($config.mixins) + @($config.client) + @($config.server))) {
            if (!$mixin) { continue }
            $className = (($config.package + '.' + $mixin) -replace '\.','/') + '.class'
            if (!$archive.GetEntry($className)) { throw "Registered mixin is missing: $configName -> $className" }
        }
    }
    $page = Read-Entry $archive 'assets/reality/editor/index.html'
    $expected = (Get-FileHash -LiteralPath (Join-Path $project 'versions/neoforge-1.21.1/src/main/resources/assets/reality/editor/index.html')).Hash.ToLowerInvariant()
    if ((Hash-Bytes $page) -ne $expected) { throw 'Embedded editor differs from the verified generated page' }
    $runtimeBytes = Read-Entry $archive 'META-INF/reality/javascript/runtime.zip'
    $runtimeStream = [IO.MemoryStream]::new($runtimeBytes, $false)
    $runtime = [IO.Compression.ZipArchive]::new($runtimeStream, [IO.Compression.ZipArchiveMode]::Read)
    try {
        $manifestBytes = Read-Entry $runtime 'runtime-manifest.json'
        $trusted = [Text.Encoding]::UTF8.GetString((Read-Entry $archive 'META-INF/reality/javascript/runtime-manifest.sha256')).Trim()
        if ((Hash-Bytes $manifestBytes) -ne $trusted) { throw 'Private JavaScript manifest trust hash differs' }
        $manifest = [Text.Encoding]::UTF8.GetString($manifestBytes) | ConvertFrom-Json
        foreach ($entry in $manifest.jars) {
            if ((Hash-Bytes (Read-Entry $runtime $entry.path)) -ne $entry.sha256) { throw "Private runtime dependency differs: $($entry.path)" }
        }
        Write-Output "RELEASE_CONTENT_PASS JarJar core/common; embedded editor SHA256=$expected; private JavaScript JARs=$($manifest.jars.Count); no QA classes"
    } finally { $runtime.Dispose(); $runtimeStream.Dispose() }
} finally { $archive.Dispose() }
Get-FileHash -LiteralPath $JarPath -Algorithm SHA256 | Select-Object Hash,Path
