$ErrorActionPreference = 'Stop'
$project = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$workspace = [IO.Path]::GetFullPath((Join-Path $project '..'))
$destination = Join-Path $workspace 'deliverables/Reality-Framework-Map-Build-20261011-p68'
if (Test-Path -LiteralPath $destination) { throw 'The final delivery directory already exists; it is preserved. Choose a new explicitly reviewed version.' }
& (Join-Path $PSScriptRoot 'verify-closeout-release.ps1')
if (!$?) { throw 'Release inspection failed' }
$requiredLogs = @{
    'p7-final-build-20261011-b.log' = 'BUILD SUCCESSFUL'
    'p7-editor-browser-20261011-g.log' = 'PASS built standalone editor'
    'p7-authorized-browser-20261011-f.log' = 'PASS delivery browser'
    'p7-ui-source-20261011.log' = 'UI_SOURCE_BATCH_PASS'
    'p6-outline-coldstart-final-20261011-b.log' = 'PEEK_NATIVE_OUTLINE_PASS'
    'p6-dual-route-indexed-20261011.log' = 'EXTERNAL_SCALE_PASS'
    'p6-dual-route-final-20261011.log' = 'COLD_START_WORLD_EVENT_PASS'
}
foreach ($pair in $requiredLogs.GetEnumerator()) {
    $log = Get-Content -LiteralPath (Join-Path $project "evidence/$($pair.Key)") -Raw
    if (!$log.Contains($pair.Value)) { throw "Required evidence missing: $($pair.Key)" }
}
$sources = [ordered]@{
    'mods/reality-framework-neoforge-1.21.1-0.1.0-map-20261011-p68.jar' = Join-Path $project 'versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar'
    'mods/geckolib-neoforge-1.21.1-4.9.3.jar' = Join-Path $workspace 'deliverables/Reality-Framework-Map-Build-20261009-p65/mods/geckolib-neoforge-1.21.1-4.9.3.jar'
    '安装与使用.md' = Join-Path $project 'docs/P7_DELIVERY_20261011.md'
    '人工体验清单.md' = Join-Path $project 'docs/P7_PLAYER_CREATOR_ACCEPTANCE_20261011.md'
    '渲染与性能记录.md' = Join-Path $project 'docs/P6_RENDER_PERFORMANCE_20261011.md'
    '验证与修复记录.md' = Join-Path $project 'docs/P7_TECHNICAL_VALIDATION_20261011.md'
    'THIRD_PARTY_NOTICES.md' = Join-Path $project 'docs/P7_THIRD_PARTY_NOTICES_20261011.md'
    '独立编辑器/使用说明.md' = Join-Path $project 'docs/P7_OFFLINE_EDITOR_20261011.md'
}
foreach ($file in @('index.html','启动界面.cmd','start-ui.cjs','console-ui.cjs','server-runtime.cjs','THREE-LICENSE.txt','VANILLA-RESOURCES.txt')) {
    $sources["独立编辑器/$file"] = Join-Path $workspace "creator-ui-prototype/$file"
}
foreach ($source in $sources.Values) { if (!(Test-Path -LiteralPath $source -PathType Leaf)) { throw "Missing delivery source: $source" } }
$dependency = $sources['mods/geckolib-neoforge-1.21.1-4.9.3.jar']
if ((Get-FileHash -LiteralPath $dependency).Hash -ne '20A1995E4074F387FF549E2C57EA79DD7D41EE83C6AFB9DD6A6E840E592D1C47') { throw 'GeckoLib differs from the verified 4.9.3 dependency' }
foreach ($entry in $sources.GetEnumerator()) {
    $target = [IO.Path]::GetFullPath((Join-Path $destination $entry.Key))
    if (!$target.StartsWith($destination+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)) { throw 'Delivery path escaped its new directory' }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
    Copy-Item -LiteralPath $entry.Value -Destination $target
    if ((Get-FileHash -LiteralPath $target).Hash -ne (Get-FileHash -LiteralPath $entry.Value).Hash) { throw "Copy verification failed: $($entry.Key)" }
}
$checksums = foreach ($entry in $sources.GetEnumerator()) {
    ((Get-FileHash -LiteralPath (Join-Path $destination $entry.Key)).Hash.ToLowerInvariant()) + '  ' + $entry.Key
}
[IO.File]::WriteAllLines((Join-Path $destination 'SHA256SUMS.txt'),$checksums,[Text.UTF8Encoding]::new($false))
Write-Output "DELIVERY_CHECKSUMS_PASS files=$($sources.Count) directory=$destination; old p65 unchanged; no ZIP or user-world data copied"
