$ErrorActionPreference = 'Stop'
$project = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$workspace = [IO.Path]::GetFullPath((Join-Path $project '..'))
$destination = Join-Path $workspace 'deliverables/Reality-Framework-Map-Build-20261012-ui-refactor-p68'
$baseline = Join-Path $workspace 'deliverables/Reality-Framework-Map-Build-20261011-p68/mods/reality-framework-neoforge-1.21.1-0.1.0-map-20261011-p68.jar'
$currentJar = Join-Path $project 'versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar'
if (Test-Path -LiteralPath $destination) { throw 'This delivery already exists; do not overwrite it.' }
if ((Get-FileHash -LiteralPath $baseline).Hash -ne '4EF0D1270668079E61F4C932DE5C2AC55A6CCEB0B554A7A11464C6AD532411F5') { throw 'The preserved baseline differs from p68.' }

& (Join-Path $PSScriptRoot 'verify-closeout-release.ps1') -JarPath $currentJar
if (!$?) { throw 'Release inspection failed.' }

# This release only changes the embedded web editor, not game implementation.
Add-Type -AssemblyName System.IO.Compression.FileSystem
function Hash-Entry($entry) {
    $stream = $entry.Open(); $hasher = [Security.Cryptography.SHA256]::Create()
    try { return [BitConverter]::ToString($hasher.ComputeHash($stream)).Replace('-','') }
    finally { $stream.Dispose(); $hasher.Dispose() }
}
$before = [IO.Compression.ZipFile]::OpenRead($baseline)
$after = [IO.Compression.ZipFile]::OpenRead($currentJar)
try {
    if ($before.Entries.Count -ne $after.Entries.Count) { throw 'Release entry count changed outside the UI scope.' }
    $changed = @()
    foreach ($entry in $after.Entries) {
        $old = $before.GetEntry($entry.FullName)
        if (!$old) { throw "Unexpected new release entry: $($entry.FullName)" }
        if ((Hash-Entry $entry) -ne (Hash-Entry $old)) { $changed += $entry.FullName }
    }
    if ($changed.Count -ne 1 -or $changed[0] -ne 'assets/reality/editor/index.html') { throw "Unexpected release changes: $($changed -join ', ')" }
    Write-Output 'UI_ONLY_JAR_DIFF_PASS: only assets/reality/editor/index.html changed; game classes and nested dependencies unchanged.'
} finally { $before.Dispose(); $after.Dispose() }

$requiredLogs = @{
    'ui-refactor-build-20261012.log' = 'BUILD SUCCESSFUL'
    'ui-refactor-browser-standalone-20261012.log' = 'PASS library/context generated standalone:'
    'ui-refactor-browser-embedded-20261012.log' = 'PASS library/context generated embedded'
    'ui-refactor-wire-menu-20261012.log' = 'wire-delete-undo'
    'ui-refactor-source-20261012.log' = 'UI_REFACTOR_SOURCE_PASS'
}
foreach ($pair in $requiredLogs.GetEnumerator()) {
    if (!(Get-Content -LiteralPath (Join-Path $project "evidence/$($pair.Key)") -Raw).Contains($pair.Value)) { throw "Missing evidence: $($pair.Key)" }
}
$sources = [ordered]@{
    'mods/reality-framework-neoforge-1.21.1-0.1.0-map-20261012-ui-refactor-p68.jar' = $currentJar
    'mods/geckolib-neoforge-1.21.1-4.9.3.jar' = Join-Path $workspace 'deliverables/Reality-Framework-Map-Build-20261011-p68/mods/geckolib-neoforge-1.21.1-4.9.3.jar'
    '本次更新与修复说明.md' = Join-Path $project 'docs/UI_LIBRARY_REFACTOR_20261012.md'
    '安装与使用.md' = Join-Path $project 'docs/UI_REFACTOR_DELIVERY_20261012.md'
    'THIRD_PARTY_NOTICES.md' = Join-Path $project 'docs/P7_THIRD_PARTY_NOTICES_20261011.md'
    '独立编辑器/使用说明.md' = Join-Path $workspace 'creator-ui-prototype/README.md'
}
foreach ($file in @('index.html','启动界面.cmd','start-ui.cjs','console-ui.cjs','server-runtime.cjs','THREE-LICENSE.txt','VANILLA-RESOURCES.txt')) {
    $sources["独立编辑器/$file"] = Join-Path $workspace "creator-ui-prototype/$file"
}
if ((Get-FileHash -LiteralPath $sources['mods/geckolib-neoforge-1.21.1-4.9.3.jar']).Hash -ne '20A1995E4074F387FF549E2C57EA79DD7D41EE83C6AFB9DD6A6E840E592D1C47') { throw 'GeckoLib dependency differs.' }
foreach ($source in $sources.Values) { if (!(Test-Path -LiteralPath $source -PathType Leaf)) { throw "Missing source: $source" } }
foreach ($entry in $sources.GetEnumerator()) {
    $target = [IO.Path]::GetFullPath((Join-Path $destination $entry.Key))
    if (!$target.StartsWith($destination+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)) { throw 'Output escaped delivery directory.' }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
    Copy-Item -LiteralPath $entry.Value -Destination $target
    if ((Get-FileHash -LiteralPath $target).Hash -ne (Get-FileHash -LiteralPath $entry.Value).Hash) { throw "Copy verification failed: $target" }
}
$checksums = foreach ($entry in $sources.GetEnumerator()) { ((Get-FileHash -LiteralPath (Join-Path $destination $entry.Key)).Hash.ToLowerInvariant()) + '  ' + $entry.Key }
[IO.File]::WriteAllLines((Join-Path $destination 'SHA256SUMS.txt'),$checksums,[Text.UTF8Encoding]::new($false))
Write-Output "UI_REFACTOR_DELIVERY_PASS files=$($sources.Count) destination=$destination; old p65/p68 preserved; no user drafts, credentials, game saves or ZIP."
