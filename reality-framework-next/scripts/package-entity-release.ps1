param(
    [string]$SourceRoot = (Split-Path -Parent $PSScriptRoot),
    [Parameter(Mandatory=$true)][string]$BaselineRoot,
    [Parameter(Mandatory=$true)][string]$OutputDirectory,
    [ValidatePattern('^[a-z0-9-]+$')][string]$ReleaseLabel = 'entity-tristate-r3-20260920',
    [Parameter(Mandatory=$true)][ValidatePattern('^[A-Fa-f0-9]{64}$')][string]$ExpectedJarHash,
    [Parameter(Mandatory=$true)][string]$JeiJar
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$sourcePath = (Resolve-Path -LiteralPath $SourceRoot).Path
$baselinePath = (Resolve-Path -LiteralPath $BaselineRoot).Path
$outputPath = [IO.Path]::GetFullPath($OutputDirectory)
$zipPath = Join-Path $outputPath "reality-framework-$ReleaseLabel.zip"
$jarName = "reality-framework-neoforge-1.21.1-$ReleaseLabel.jar"
$jeiName = 'jei-1.21.1-neoforge-19.21.0.247.jar'
$jeiHash = '413680B163B2F4477409512E393B7F33133C4C395D55BBDF877791008B3EF702'
$jeiPath = (Resolve-Path -LiteralPath $JeiJar).Path
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $jeiPath).Hash -ne $jeiHash) { throw 'Unexpected JEI build.' }
$outsideJei = Join-Path $outputPath $jeiName
$modsZipPath = Join-Path $outputPath "reality-framework-$ReleaseLabel-mods.zip"
$outsideJar = Join-Path $outputPath $jarName
$checksumsPath = Join-Path $outputPath 'SHA256SUMS.txt'
foreach ($outputFile in @($zipPath, $outsideJar, $outsideJei, $modsZipPath, $checksumsPath)) {
    if (Test-Path -LiteralPath $outputFile) { throw "Refusing to replace existing release: $outputFile" }
}
if ($outputPath.StartsWith($sourcePath + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Output directory must be outside the source directory.'
}
function Get-CleanFiles([string]$Root, [bool]$IncludeEvidence) {
    $queue = [Collections.Generic.Queue[string]]::new()
    $queue.Enqueue($Root)
    while ($queue.Count -gt 0) {
        foreach ($entry in Get-ChildItem -LiteralPath $queue.Dequeue() -Force) {
            if (($entry.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0) {
                throw "Refusing reparse point: $($entry.FullName)"
            }
            $relative = [IO.Path]::GetRelativePath($Root, $entry.FullName).Replace('\','/')
            if ($entry.PSIsContainer) {
                if ($entry.Name -match '^(\.git|\.gradle|\.idea|\.vscode|build|out|bin|node_modules|crash-reports|run($|[-_].*))$') { continue }
                if ($entry.Name -eq 'logs' -and -not $relative.StartsWith('evidence/')) { continue }
                if (-not $IncludeEvidence -and $relative -match '^(evidence|artifacts)(/|$)') { continue }
                $queue.Enqueue($entry.FullName)
            } else {
                # Old local artifacts remain recoverable but must never be mixed into a new release.
                if ($relative.StartsWith('artifacts/') -and $relative -notin @("artifacts/$jarName", "artifacts/$jeiName")) { continue }
                if ($entry.Name -eq 'PACKAGE_CONTENTS_SHA256.txt') { continue }
                if ($entry.Extension -in @('.tmp', '.lock', '.bak', '.lck', '.iml', '.DS_Store')) { continue }
                [pscustomobject]@{ Relative=$relative; FullPath=$entry.FullName; Length=$entry.Length }
            }
        }
    }
}
$builtJar = Join-Path $sourcePath 'versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar'
$jarHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $builtJar).Hash
if ($jarHash -ne $expectedJarHash) { throw 'JAR differs from this verified build. Update verification before packaging.' }
$jarArchive = [IO.Compression.ZipFile]::OpenRead($builtJar)
try {
    foreach ($entryName in @('META-INF/jarjar/com.reality.common-0.1.0.jar', 'META-INF/jarjar/com.reality.core-0.1.0.jar', 'META-INF/jarjar/metadata.json', 'reality.client.mixins.json', 'reality.common.mixins.json', 'assets/reality/models/item/creator_tool.json')) {
        if ($null -eq $jarArchive.GetEntry($entryName)) { throw "Missing JAR entry: $entryName" }
    }
    if (@($jarArchive.Entries | Where-Object FullName -Match 'EntitySystemGameTests').Count -gt 0) { throw 'Developer test class leaked into JAR.' }
} finally { $jarArchive.Dispose() }
New-Item -ItemType Directory -Path $outputPath -Force | Out-Null
$artifactDirectory = Join-Path $sourcePath 'artifacts'
New-Item -ItemType Directory -Path $artifactDirectory -Force | Out-Null
$insideJar = Join-Path $artifactDirectory $jarName
if (Test-Path -LiteralPath $insideJar) {
    if ((Get-FileHash -Algorithm SHA256 -LiteralPath $insideJar).Hash -ne $jarHash) { throw 'Different JAR already exists in artifacts.' }
} else { Copy-Item -LiteralPath $builtJar -Destination $insideJar }
Copy-Item -LiteralPath $builtJar -Destination $outsideJar
$insideJei = Join-Path $artifactDirectory $jeiName
if (Test-Path -LiteralPath $insideJei) {
    if ((Get-FileHash -Algorithm SHA256 -LiteralPath $insideJei).Hash -ne $jeiHash) { throw 'Different JEI exists in artifacts.' }
} else { Copy-Item -LiteralPath $jeiPath -Destination $insideJei }
Copy-Item -LiteralPath $jeiPath -Destination $outsideJei

# These are generated manifests, not source-code rewrites.
$oldFiles = @{}
foreach ($f in Get-CleanFiles $baselinePath $false) { $oldFiles[$f.Relative] = $f.FullPath }
$newFiles = @(Get-CleanFiles $sourcePath $false | Sort-Object Relative)
$changeLines = [Collections.Generic.List[string]]::new()
$changeLines.Add('# 相对输入审查快照的文件变化')
$changeLines.Add('')
$changeLines.Add('自动SHA-256比较；排除构建、运行、缓存、evidence和artifacts。MODIFIED/ADDED/REMOVED只表示文件差异；具体原因见CODEX_ENTITY_REPAIR_AND_HANDOFF.md。历史文档副本也列入。')
$changeLines.Add('')
foreach ($f in $newFiles) {
    if (-not $oldFiles.ContainsKey($f.Relative)) { $changeLines.Add("- ADDED: $($f.Relative)") }
    else {
        if ((Get-FileHash -Algorithm SHA256 -LiteralPath $f.FullPath).Hash -ne (Get-FileHash -Algorithm SHA256 -LiteralPath $oldFiles[$f.Relative]).Hash) {
            $changeLines.Add("- MODIFIED: $($f.Relative)")
        }
        $oldFiles.Remove($f.Relative)
    }
}
foreach ($relative in ($oldFiles.Keys | Sort-Object)) { $changeLines.Add("- REMOVED: $relative") }
$utf8 = [Text.UTF8Encoding]::new($false)
[IO.File]::WriteAllLines((Join-Path $sourcePath 'evidence/CHANGED_FILES_FROM_INPUT.md'), $changeLines, $utf8)

$files = @(Get-CleanFiles $sourcePath $true | Sort-Object Relative)
$manifestLines = foreach ($f in $files) { "$((Get-FileHash -Algorithm SHA256 -LiteralPath $f.FullPath).Hash)  $($f.Relative)" }
$manifestPath = Join-Path $sourcePath 'PACKAGE_CONTENTS_SHA256.txt'
[IO.File]::WriteAllLines($manifestPath, $manifestLines, $utf8)
$files += [pscustomobject]@{ Relative='PACKAGE_CONTENTS_SHA256.txt'; FullPath=$manifestPath; Length=(Get-Item -LiteralPath $manifestPath).Length }
$stream = [IO.File]::Open($zipPath, [IO.FileMode]::CreateNew, [IO.FileAccess]::ReadWrite)
$archive = [IO.Compression.ZipArchive]::new($stream, [IO.Compression.ZipArchiveMode]::Create, $false)
try {
    foreach ($f in $files) {
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, $f.FullPath, $f.Relative, [IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
} finally { $archive.Dispose(); $stream.Dispose() }

$verifyZip = [IO.Compression.ZipFile]::OpenRead($zipPath)
try {
    if ($verifyZip.Entries.Count -ne $files.Count) { throw 'ZIP file count mismatch.' }
    foreach ($required in @('README.md','INSTALL_JEI.md','THIRD_PARTY_NOTICES.md','licenses/JEI-MIT.txt','CODEX_ENTITY_REPAIR_AND_HANDOFF.md','AI_HANDOFF.md','MODULE_REGRESSION.md','ACCEPTANCE_EVIDENCE.md','SOURCE_MANIFEST.md','gradle/wrapper/gradle-wrapper.jar','versions/neoforge-1.21.1/src/gametest/structures/empty.snbt',"artifacts/$jarName","artifacts/$jeiName")) {
        if ($null -eq $verifyZip.GetEntry($required)) { throw "ZIP missing $required" }
    }
    $algorithm = [Security.Cryptography.SHA256]::Create()
    try {
        foreach ($f in $files) {
            $entry = $verifyZip.GetEntry($f.Relative)
            if ($null -eq $entry) { throw "ZIP missing $($f.Relative)" }
            $entryStream = $entry.Open()
            try { $hash = [Convert]::ToHexString($algorithm.ComputeHash($entryStream)) } finally { $entryStream.Dispose() }
            if ($hash -ne (Get-FileHash -Algorithm SHA256 -LiteralPath $f.FullPath).Hash) { throw "ZIP hash mismatch: $($f.Relative)" }
        }
    } finally { $algorithm.Dispose() }
} finally { $verifyZip.Dispose() }
$zipHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $zipPath).Hash
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $outsideJar).Hash -ne $jarHash) { throw 'External JAR hash mismatch.' }
$installFiles = [ordered]@{
    "mods/$jarName" = $outsideJar
    "mods/$jeiName" = $outsideJei
    'INSTALL_JEI.md' = (Join-Path $sourcePath 'INSTALL_JEI.md')
    'ENTITY_CREATOR_PLAYER_GUIDE.md' = (Join-Path $sourcePath 'ENTITY_CREATOR_PLAYER_GUIDE.md')
    'HUMAN_ACCEPTANCE_R4.md' = (Join-Path $sourcePath 'HUMAN_ACCEPTANCE_R4.md')
    'CODEX_ALL_MODULE_REPAIR_R4.md' = (Join-Path $sourcePath 'CODEX_ALL_MODULE_REPAIR_R4.md')
    'THIRD_PARTY_NOTICES.md' = (Join-Path $sourcePath 'THIRD_PARTY_NOTICES.md')
    'licenses/JEI-MIT.txt' = (Join-Path $sourcePath 'licenses/JEI-MIT.txt')
}
$modsArchive = [IO.Compression.ZipFile]::Open($modsZipPath, [IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($pair in $installFiles.GetEnumerator()) {
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($modsArchive, $pair.Value, $pair.Key, [IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
} finally { $modsArchive.Dispose() }
$modsHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $modsZipPath).Hash
[IO.File]::WriteAllLines($checksumsPath, @("$zipHash  $([IO.Path]::GetFileName($zipPath))", "$jarHash  $jarName", "$jeiHash  $jeiName", "$modsHash  $([IO.Path]::GetFileName($modsZipPath))"), $utf8)
[pscustomobject]@{
    Zip=$zipPath; ZipBytes=(Get-Item -LiteralPath $zipPath).Length; ZipSHA256=$zipHash
    Jar=$outsideJar; JarBytes=(Get-Item -LiteralPath $outsideJar).Length; JarSHA256=$jarHash
    Files=$files.Count; Checksums=$checksumsPath; ModsZip=$modsZipPath; ModsZipSHA256=$modsHash
} | ConvertTo-Json
