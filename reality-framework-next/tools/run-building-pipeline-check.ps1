param([switch]$Manifest, [switch]$PairedSections, [switch]$VisibleFirst, [switch]$Workflow, [string]$Gradle, [string]$Python)
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
if(-not $Gradle){$Gradle=Get-ChildItem -LiteralPath (Join-Path $env:USERPROFILE '.gradle\wrapper\dists\gradle-8.10.2-bin') -Filter gradle.bat -Recurse -File | Select-Object -First 1 -ExpandProperty FullName}
if(-not $Python){$Python=Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\dependencies\python\python.exe'}
if(-not (Test-Path -LiteralPath $Gradle) -or -not (Test-Path -LiteralPath $Python)){throw 'Gradle or Python is unavailable'}
$taskRunning=@(Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" |
    Where-Object {$_.CommandLine -match 'cpw\.mods\.|net\.minecraft\.|BootstrapLauncher|LaunchTesting'})
if($taskRunning.Count){throw "Another game is running: $($taskRunning.ProcessId -join ',')"}
$taskOut=Join-Path $taskRoot ('evidence\building-pipeline-'+(Get-Date -Format 'yyyyMMdd-HHmmss'))
New-Item -ItemType Directory -Path $taskOut | Out-Null
$taskSources=@(foreach($taskTree in @('core/src/main/java','common/src/main/java','versions/neoforge-1.21.1/src/main/java','compat/neoforge-1.21.1/src/main/java')){
    Get-ChildItem -LiteralPath (Join-Path $taskRoot $taskTree) -Recurse -Filter '*.java' -File | Select-Object -ExpandProperty FullName
})
$taskSources+=@($PSCommandPath,(Join-Path $PSScriptRoot 'render-telemetry.py'),(Join-Path $taskRoot 'build-logic/neoforge-runs.gradle'))
$taskBefore=@($taskSources | Get-FileHash -Algorithm SHA256)
$taskBefore | Export-Csv -LiteralPath (Join-Path $taskOut 'source-before.csv') -NoTypeInformation -Encoding UTF8
$taskArgs=@(':versions:neoforge-1.21.1:runBuildingCacheSmoke','-PbuildingCacheSmoke',
    '-PpipelineMetrics',"-PpipelineMetricsDir=$taskOut",'-PnativeRenderMetrics','--offline','--console=plain')
if($Manifest){$taskArgs+='-PbuildingManifestSmoke'}
if($Workflow){$taskArgs+='-PbuildingWorkflow'}
if($VisibleFirst){$taskArgs+='-PcacheSmokeVisibleFirst'}
if($PairedSections -or -not $Manifest){$taskArgs+='-PbuildingPairedSectionSmoke'}
@{executable=$Gradle;arguments=$taskArgs;cwd=$taskRoot} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $taskOut 'command.json') -Encoding UTF8
Write-Host "Evidence: $taskOut"
Push-Location $taskRoot
try{& $Gradle @taskArgs 2>&1 | Tee-Object -FilePath (Join-Path $taskOut 'gradle.log');$taskCode=$LASTEXITCODE}finally{Pop-Location}
@{exit=$taskCode;ended=(Get-Date).ToString('o')} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $taskOut 'exit.json') -Encoding UTF8
$taskAfter=@($taskSources | Get-FileHash -Algorithm SHA256)
$taskAfter | Export-Csv -LiteralPath (Join-Path $taskOut 'source-after.csv') -NoTypeInformation -Encoding UTF8
if(Compare-Object @($taskBefore | ForEach-Object {"$($_.Path)|$($_.Hash)"}) @($taskAfter | ForEach-Object {"$($_.Path)|$($_.Hash)"})){
    throw 'Sources changed during verification'
}
$taskLog=Get-Content -LiteralPath (Join-Path $taskOut 'gradle.log') -Raw
if($VisibleFirst -and $taskLog -notmatch 'BUILDING_CACHE_SMOKE_SCHEDULE order=VISIBLE_FIRST sections=16 background=16'){
    throw 'Requested diagnostic schedule was not applied'
}
if($taskCode -ne 0 -or $taskLog -match 'BUILDING_CACHE_CLIENT_FAIL' -or $taskLog -notmatch 'BUILDING_CACHE_CLIENT_PASS' -or $taskLog -notmatch 'PIPELINE_METRICS_PASS' -or $taskLog -notmatch 'RENDER_BACKEND_METRICS_PASS'){
    throw "Cache-path verification failed: $taskOut"
}
if($Workflow -and $taskLog -notmatch 'CLIENT_LIGHT_WORKFLOW_PASS'){throw 'Requested building light workflow was not exercised'}
& $Python (Join-Path $PSScriptRoot 'render-telemetry.py') stages --output $taskOut
if($LASTEXITCODE -ne 0){throw 'Stage report failed'}
Write-Host "Complete: $taskOut\STAGES.md (functional workload, not pressure or optimization benefit)"
