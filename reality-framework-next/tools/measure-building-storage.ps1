param(
    [Parameter(Mandatory=$true)][string]$OutputDirectory,
    [string]$Fixture = 'versions/neoforge-1.21.1/run-outer-god-benchmark/saves/OuterGodQA/reality/data/building-scenes/6fe58b05-e42c-4e6e-8a82-5a847ed6f3dd.json',
    [ValidateSet('Layout','Hybrid','Prepared')][string]$Mode = 'Layout',
    [string]$SourceDirectory
)
$ErrorActionPreference = 'Stop'
$projectPath = Split-Path $PSScriptRoot -Parent
$outputPath = [IO.Path]::GetFullPath($OutputDirectory)
$fixturePath = if ([IO.Path]::IsPathRooted($Fixture)) { [IO.Path]::GetFullPath($Fixture) } else { [IO.Path]::GetFullPath((Join-Path $projectPath $Fixture)) }
if (Test-Path -LiteralPath $outputPath) { throw 'Use a new evidence directory; earlier runs are never overwritten.' }
if (-not (Test-Path -LiteralPath $fixturePath -PathType Leaf)) { throw 'Isolated fixture manifest missing.' }
if ($fixturePath -notmatch '[\\/]run-outer-god-benchmark[\\/]') { throw 'Only the disposable benchmark fixture is allowed.' }
$evidenceRoot = [IO.Path]::GetFullPath((Join-Path $projectPath '../deliverables')) + [IO.Path]::DirectorySeparatorChar
if (-not $outputPath.StartsWith($evidenceRoot, [StringComparison]::OrdinalIgnoreCase)) { throw 'Evidence must be inside this workspace deliverables directory.' }
$javaPath = Join-Path $env:JAVA_HOME 'bin/java.exe'
if (-not (Test-Path -LiteralPath $javaPath)) { throw 'Set JAVA_HOME to Java 21 first.' }
New-Item -ItemType Directory -Path $outputPath | Out-Null
$probeName=if ($Mode -eq 'Prepared') { 'BuildingPreparedStorageProbeTest' } else { 'BuildingStorageLayoutProbeTest' }
$probePath = Join-Path $projectPath "versions/neoforge-1.21.1/src/test/java/com/reality/neoforge/creator/building/$probeName.java"
Copy-Item -LiteralPath $probePath -Destination (Join-Path $outputPath "$probeName.java")
$supportPath=Join-Path $projectPath 'versions/neoforge-1.21.1/src/test/java/com/reality/neoforge/creator/building/BuildingStorageLayoutProbeTest.java'
if ($Mode -eq 'Prepared') { Copy-Item -LiteralPath $supportPath -Destination (Join-Path $outputPath 'BuildingStorageLayoutProbeTest.java') }
Copy-Item -LiteralPath $PSCommandPath -Destination (Join-Path $outputPath 'measure-building-storage.ps1')
$testMethod = switch ($Mode) { 'Prepared' { 'comparePreparedBaseAndEditableMcaThroughRealCompiler' }; 'Hybrid' { 'compareIndexedPakAndMcaWithModificationLayers' }; default { 'compareRealBuildingPayloadsAndNativeRegionUpdates' } }
$sourcePath=$null
if ($Mode -in @('Hybrid','Prepared')) {
    if (-not $SourceDirectory) { throw 'Hybrid mode requires a completed layout run storage directory.' }
    $sourcePath=[IO.Path]::GetFullPath($SourceDirectory)
    if (-not $sourcePath.StartsWith($evidenceRoot,[StringComparison]::OrdinalIgnoreCase)) { throw 'Reuse only workspace evidence, not game data.' }
    $prior=Get-Content -LiteralPath (Join-Path $sourcePath 'results.json') -Raw | ConvertFrom-Json
    if (-not $prior.passed) { throw 'Source layout run must have passed.' }
}
$arguments = @(':versions:neoforge-1.21.1:test', '--rerun', '--tests', "*$probeName.$testMethod", '--offline', '--console=plain')
$record = [ordered]@{
    started=(Get-Date).ToString('o');project=$projectPath;arguments=$arguments;mode=$Mode;sourceDirectory=$sourcePath
    java=(& $javaPath -version 2>&1 | Out-String).Trim()
    fixture=$fixturePath;fixtureSha256=(Get-FileHash -LiteralPath $fixturePath -Algorithm SHA256).Hash
    probeSha256=(Get-FileHash -LiteralPath $probePath -Algorithm SHA256).Hash
    supportSha256=(Get-FileHash -LiteralPath $supportPath -Algorithm SHA256).Hash
    runnerSha256=(Get-FileHash -LiteralPath $PSCommandPath -Algorithm SHA256).Hash
    scope='Isolated storage experiment only; no world write, Minecraft frame/tick or Axiom end-to-end measurement.'
}
$record | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $outputPath 'run.json') -Encoding utf8
$oldReport=$env:RF_STORAGE_PROBE_REPORT
$oldFixture=$env:RF_STORAGE_PROBE_FIXTURE
$oldSource=$env:RF_STORAGE_HYBRID_SOURCE
$exitCode = -1
Push-Location $projectPath
try {
    $env:RF_STORAGE_PROBE_REPORT=Join-Path $outputPath 'storage'
    $env:RF_STORAGE_PROBE_FIXTURE=$fixturePath
    $env:RF_STORAGE_HYBRID_SOURCE=$sourcePath
    & ./gradlew.bat @arguments > (Join-Path $outputPath 'gradle.log') 2>&1
    $exitCode=$LASTEXITCODE
    $xml=Join-Path $projectPath "versions/neoforge-1.21.1/build/test-results/test/TEST-com.reality.neoforge.creator.building.$probeName.xml"
    if ((Test-Path -LiteralPath $xml) -and (Get-Item -LiteralPath $xml).LastWriteTime -ge [datetime]$record.started) {
        Copy-Item -LiteralPath $xml -Destination (Join-Path $outputPath 'test-results.xml')
        [xml]$result=Get-Content -LiteralPath $xml -Raw
        $record.tests=$result.testsuite.tests;$record.failures=$result.testsuite.failures
        $record.errors=$result.testsuite.errors;$record.skipped=$result.testsuite.skipped
    }
} finally {
    $env:RF_STORAGE_PROBE_REPORT=$oldReport;$env:RF_STORAGE_PROBE_FIXTURE=$oldFixture
    $env:RF_STORAGE_HYBRID_SOURCE=$oldSource
    Pop-Location
    $record.exitCode=$exitCode;$record.finished=(Get-Date).ToString('o')
    $record.sourceUnchanged=((Get-FileHash -LiteralPath $probePath -Algorithm SHA256).Hash -eq $record.probeSha256)
    $record.sourceUnchanged=$record.sourceUnchanged -and ((Get-FileHash -LiteralPath $supportPath -Algorithm SHA256).Hash -eq $record.supportSha256)
    $record | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $outputPath 'run.json') -Encoding utf8
}
if ($exitCode -ne 0) { Get-Content -LiteralPath (Join-Path $outputPath 'gradle.log') -Tail 60; throw "Probe failed with exit $exitCode; evidence retained." }
$resultPath=Join-Path $outputPath 'storage/results.json'
if (-not (Test-Path -LiteralPath $resultPath)) { throw 'Test did not produce results; a skipped probe is not success.' }
$data=Get-Content -LiteralPath $resultPath -Raw | ConvertFrom-Json
if (-not $data.passed -or -not $record.sourceUnchanged) { throw 'Probe incomplete or source changed during run.' }
if ($Mode -eq 'Prepared') { $data.prepared | Select-Object layout,modifiedColumnPercent,@{n='nearbyMs';e={$_.nearby32.totalMs}},@{n='allMs';e={$_.all.totalMs}},@{n='compiled';e={$_.all.runtimeCompiledSections}} | Format-Table }
elseif ($Mode -eq 'Hybrid') { $data.hybrid | Select-Object layout,modifiedColumnPercent,round,openAndNearby32Ms,allReadMergeVerifyMs,allReadMergeJsonParseMs | Format-Table }
else { $data.incremental | Select-Object format,pattern,mode,columnWrites,totalIncludingDrainMs | Format-Table }
Write-Output "Evidence: $outputPath"
