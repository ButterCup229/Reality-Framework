$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$workspaceRoot = [IO.Path]::GetFullPath((Join-Path $projectRoot '..'))
$deliveryRoot = Join-Path $workspaceRoot 'deliverables/creator-v0-20260920'
$zipPath = Join-Path $deliveryRoot 'reality-framework-next-V0-20260920.zip'
$jarPath = Join-Path $projectRoot 'versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar'
$jarName = 'reality-framework-next-V0-neoforge-1.21.1.jar'
if (Test-Path -LiteralPath $zipPath) { throw 'Existing V0 archive is preserved; choose a new release folder.' }
$expectedJarHash = '6FE91BA357A4BF839E8FC881D8E291D5E84925208C8E784FAB61814046A722DF'
if ((Get-FileHash -LiteralPath $jarPath).Hash -ne $expectedJarHash) { throw 'JAR differs from the reviewed V0 report.' }
$logPath = Join-Path $projectRoot 'evidence/v0/clean-build-and-server-tests.log'
$finalLog = Get-Content -LiteralPath $logPath -Raw
if ($finalLog -notmatch 'BUILD SUCCESSFUL' -or $finalLog -notmatch 'All 5 required tests passed') { throw 'Final test evidence missing.' }
$entries = [Collections.Generic.Dictionary[string,string]]::new()
function Add-Entry([string]$relative, [string]$destination) {
    $path = [IO.Path]::GetFullPath((Join-Path $projectRoot $relative))
    if (-not $path.StartsWith($projectRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) { throw 'Source outside project.' }
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { throw "Missing $relative" }
    $entries.Add($destination, $path)
}
Add-Entry 'DELIVERY_V0.md' 'README.md'
foreach ($name in @('CODEX_V0_IMPLEMENTATION.md','HUMAN_ACCEPTANCE_V0.md')) { Add-Entry $name $name }
Add-Entry 'versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar' "mod/$jarName"
foreach ($name in @('README.md','CODEX_V0_IMPLEMENTATION.md','HUMAN_ACCEPTANCE_V0.md','DELIVERY_V0.md','build.gradle','settings.gradle','gradle.properties','gradlew','gradlew.bat','.gitignore','THIRD_PARTY_NOTICES.md','core/build.gradle','common/build.gradle','versions/neoforge-1.21.1/build.gradle','docs/CREATOR_REBUILD_VNEXT.md','docs/HUMAN_ACCEPTANCE_VNEXT.md','docs/VANILLA_CAPABILITY_COVERAGE_VNEXT.md','tools/package-v0.ps1')) {
    Add-Entry $name "source/$name"
}
foreach ($directory in @('core/src','common/src','versions/neoforge-1.21.1/src','gradle')) {
    Get-ChildItem -LiteralPath (Join-Path $projectRoot $directory) -Recurse -File | ForEach-Object {
        $relative = [IO.Path]::GetRelativePath($projectRoot,$_.FullName).Replace('\','/')
        Add-Entry $relative "source/$relative"
    }
}
Add-Entry 'evidence/v0/clean-build-and-server-tests.log' 'evidence/clean-build-and-server-tests.log'
$tests = 0
foreach ($module in @('core','common','versions/neoforge-1.21.1')) {
    Get-ChildItem -LiteralPath (Join-Path $projectRoot "$module/build/test-results/test") -Filter 'TEST-*.xml' | ForEach-Object {
        $xml = [xml](Get-Content -LiteralPath $_.FullName -Raw)
        if ([int]$xml.testsuite.failures -ne 0 -or [int]$xml.testsuite.errors -ne 0 -or [int]$xml.testsuite.skipped -ne 0) { throw 'JUnit failure/error/skip in release evidence.' }
        $script:tests += [int]$xml.testsuite.tests
        Add-Entry ([IO.Path]::GetRelativePath($projectRoot,$_.FullName)) "evidence/junit/$module/$($_.Name)"
    }
}
if ($tests -ne 480) { throw "Expected 480 reviewed tests, got $tests" }
New-Item -ItemType Directory -Force -Path $deliveryRoot | Out-Null
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::Open($zipPath,[IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($entry in ($entries.GetEnumerator() | Sort-Object Key)) {
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,$entry.Value,$entry.Key,[IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
} finally { $archive.Dispose() }
$jarDestination = Join-Path $deliveryRoot $jarName
if (Test-Path -LiteralPath $jarDestination) { throw 'Standalone JAR already exists; preserved.' }
Copy-Item -LiteralPath $jarPath -Destination $jarDestination
Get-FileHash -LiteralPath $zipPath,$jarDestination | Select-Object Path,Hash | ConvertTo-Json
"Packaged $($entries.Count) entries; $tests JUnit tests and 5 server GameTests."
