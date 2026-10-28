$ErrorActionPreference = 'Stop'
$project = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$workspace = [IO.Path]::GetFullPath((Join-Path $project '..'))
$destination = Join-Path $workspace 'deliverables/Reality-Framework-20261012-full-refactor-p69'
$jar = Join-Path $project 'versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar'
if (Test-Path -LiteralPath $destination) { throw 'Delivery already exists; never overwrite an existing release.' }
$evidence = @{
    'full-refactor-verified-20261012.log' = 'BUILD SUCCESSFUL'
    'full-refactor-browser-standalone-final-20261012.log' = 'PASS library/context generated standalone:'
    'full-refactor-browser-embedded-final-20261012.log' = 'PASS library/context generated embedded (mock authorized HTTP):'
}
foreach ($item in $evidence.GetEnumerator()) {
    if (!(Get-Content -LiteralPath (Join-Path $project ('evidence/' + $item.Key)) -Raw).Contains($item.Value)) { throw "Missing verification: $($item.Key)" }
}
$editorTests = Get-Content -LiteralPath (Join-Path $project 'build/editor-tests/summary.json') -Raw | ConvertFrom-Json
if ($editorTests.failed.Count -ne 0 -or $editorTests.scripts -lt 60) { throw 'Current editor source tests did not pass' }
$suites = foreach ($module in @('core','common','script-worker','versions/neoforge-1.21.1')) {
    $total=0; $failures=0; $errors=0; $skipped=0; $skipNames=@()
    $reports=Get-ChildItem -LiteralPath (Join-Path $project ($module+'/build/test-results/test')) -Filter 'TEST-*.xml'
    if (!$reports.Count) { throw "No JUnit reports for $module" }
    foreach ($report in $reports) {
        $suite=([xml](Get-Content -LiteralPath $report.FullName -Raw)).testsuite
        $total += [int]$suite.tests; $failures += [int]$suite.failures; $errors += [int]$suite.errors; $skipped += [int]$suite.skipped
        foreach ($test in $suite.testcase) { if ($null -ne $test.skipped) { $skipNames += $test.classname+'.'+$test.name } }
    }
    if ($failures -or $errors) { throw "JUnit failures in $module" }
    [ordered]@{module=$module;tests=$total;failures=$failures;errors=$errors;skipped=$skipped;skippedTests=$skipNames}
}
$report=[ordered]@{java=$suites;editorScripts=$editorTests.scripts;browser='standalone and mock-authorized embedded; isolated headless Edge';realGameTestedThisRefactor=$false}
[IO.File]::WriteAllText((Join-Path $project 'evidence/full-refactor-test-summary-20261012.json'),($report|ConvertTo-Json -Depth 8),[Text.UTF8Encoding]::new($false))
. (Join-Path $PSScriptRoot 'verify-closeout-release.ps1') -JarPath $jar
if (!$?) { throw 'Release content inspection failed' }
& (Join-Path $PSScriptRoot 'audit-refactor-source.ps1')
if (!$?) { throw 'Source preservation audit failed' }

# Inspect both the platform archive and its actual core metadata, not filenames alone.
$archive=[IO.Compression.ZipFile]::OpenRead($jar)
try {
    foreach ($entry in $archive.Entries) {
        if ($entry.FullName -match '^com/reality/neoforge/client/ui/(workbench|variable|studio|script|rule|item|event)/|^com/reality/neoforge/compat/jei/|/Workbench(Request|Reply)Payload') { throw "Retired implementation leaked into release: $($entry.FullName)" }
    }
    $coreBytes=Read-Entry $archive 'META-INF/jarjar/com.reality.core-0.1.0.jar'
    $stream=[IO.MemoryStream]::new($coreBytes,$false); $core=[IO.Compression.ZipArchive]::new($stream,[IO.Compression.ZipArchiveMode]::Read)
    try {
        $metadata=[Text.Encoding]::UTF8.GetString((Read-Entry $core 'reality-framework-version.properties'))
        if ($metadata -notmatch '(?m)^protocolVersion=69\s*$') { throw 'Embedded protocol metadata is not 69' }
    } finally { $core.Dispose(); $stream.Dispose() }
} finally { $archive.Dispose() }

$sources=[ordered]@{
    'mods/reality-framework-neoforge-1.21.1-0.1.0-refactor-p69.jar'=$jar
    'mods/geckolib-neoforge-1.21.1-4.9.3.jar'=Join-Path $workspace 'deliverables/Reality-Framework-Map-Build-20261011-p68/mods/geckolib-neoforge-1.21.1-4.9.3.jar'
    '安装与验证说明.md'=Join-Path $project 'docs/FULL_REFACTOR_DELIVERY_20261012.md'
    '重构清单.md'=Join-Path $project 'docs/FULL_REFACTOR_20261012.md'
    '当前架构.md'=Join-Path $project 'docs/ARCHITECTURE_AND_VERSIONS.md'
    'THIRD_PARTY_NOTICES.md'=Join-Path $project 'docs/P7_THIRD_PARTY_NOTICES_20261011.md'
    '独立编辑器/使用说明.md'=Join-Path $workspace 'creator-ui-prototype/README.md'
    '验证/test-summary.json'=Join-Path $project 'evidence/full-refactor-test-summary-20261012.json'
    '验证/source-audit.json'=Join-Path $project 'evidence/full-refactor-source-audit-20261012.json'
}
foreach ($file in @('index.html','启动界面.cmd','start-ui.cjs','console-ui.cjs','server-runtime.cjs','THREE-LICENSE.txt','VANILLA-RESOURCES.txt')) { $sources['独立编辑器/'+$file]=Join-Path $workspace ('creator-ui-prototype/'+$file) }
foreach ($file in $evidence.Keys) { $sources['验证/'+$file]=Join-Path $project ('evidence/'+$file) }
if ((Get-FileHash -LiteralPath $sources['mods/geckolib-neoforge-1.21.1-4.9.3.jar']).Hash -ne '20A1995E4074F387FF549E2C57EA79DD7D41EE83C6AFB9DD6A6E840E592D1C47') { throw 'GeckoLib dependency differs' }
foreach ($source in $sources.Values) { if (!(Test-Path -LiteralPath $source -PathType Leaf)) { throw "Missing release input: $source" } }
foreach ($entry in $sources.GetEnumerator()) {
    $target=[IO.Path]::GetFullPath((Join-Path $destination $entry.Key))
    if (!$target.StartsWith($destination+'\',[StringComparison]::OrdinalIgnoreCase)) { throw 'Output escaped release directory' }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $target) | Out-Null
    Copy-Item -LiteralPath $entry.Value -Destination $target
    if ((Get-FileHash -LiteralPath $entry.Value).Hash -ne (Get-FileHash -LiteralPath $target).Hash) { throw "Copy mismatch: $target" }
}
$sums=foreach ($entry in $sources.GetEnumerator()) { (Get-FileHash -LiteralPath (Join-Path $destination $entry.Key)).Hash.ToLowerInvariant()+'  '+$entry.Key }
[IO.File]::WriteAllLines((Join-Path $destination 'SHA256SUMS.txt'),$sums,[Text.UTF8Encoding]::new($false))
Write-Output "FULL_REFACTOR_DELIVERY_PASS files=$($sources.Count) destination=$destination; old releases, user saves and browser drafts untouched; no stage ZIP"
