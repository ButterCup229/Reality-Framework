param(
    [Parameter(Mandatory)][string]$FullRun,
    [Parameter(Mandatory)][string[]]$Runs
)
$ErrorActionPreference='Stop'
$taskRoot=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$taskRunRoot=Join-Path $taskRoot 'evidence/sodium-peek-20261022/runs'
$taskDelivery=Join-Path $taskRoot '../deliverables/render-network-closeout-20261023'
$taskRelease=Join-Path $taskDelivery 'release'
if(Test-Path -LiteralPath $taskRelease){throw 'Release already exists; do not overwrite a prior delivery'}
$taskInputs=@()
foreach($taskName in (@($FullRun)+$Runs | Select-Object -Unique)){
    if($taskName -notmatch '^[0-9]{8}-[0-9]{6}-[a-z-]+-[0-9a-f]{6}$'){throw "Invalid run name: $taskName"}
    $taskDir=Join-Path $taskRunRoot $taskName
    $taskRecord=Get-Content -LiteralPath (Join-Path $taskDir 'run.json') -Raw | ConvertFrom-Json
    if($taskRecord.status -ne 'passed' -or !$taskRecord.sourceUnchanged -or $taskRecord.exitCode -ne 0){throw "Unverified run: $taskName"}
    foreach($taskInput in $taskRecord.sourceHashes){
        # A test runner may acquire new modes after an earlier run. Production sources,
        # fixtures, resources and Gradle configuration must still match exactly.
        if($taskRecord.mode -ne 'full' -and $taskInput.path -match '^tools[\\/]'){continue}
        if((Get-FileHash -LiteralPath (Join-Path $taskRoot $taskInput.path)).Hash -ne $taskInput.sha256){throw "Changed input: $taskName -> $($taskInput.path)"}
    }
    $taskInputs+= [pscustomobject]@{name=$taskName;directory=$taskDir;record=$taskRecord}
}
$taskFull=$taskInputs | Where-Object name -eq $FullRun
if($taskFull.record.mode -ne 'full'){throw 'FullRun must be a complete build/regression run'}
foreach($taskMode in @('compare','window','iris-window','iris-shaders','published','mainworld','protocol','client')){
    if(!($taskInputs | Where-Object {$_.record.mode -eq $taskMode})){throw "Missing verification mode: $taskMode"}
}
$taskJarName='reality-framework-neoforge-1.21.1-0.1.0-render-network-20261023.jar'
$taskJar=Join-Path $taskFull.directory $taskJarName
if((Get-FileHash -LiteralPath $taskJar).Hash -ne $taskFull.record.jarSha256){throw 'Verified JAR changed'}
& (Join-Path $PSScriptRoot 'verify-closeout-release.ps1') -JarPath $taskJar
if(!$?){throw 'Release inspection failed'}
New-Item -ItemType Directory -Path $taskRelease | Out-Null
Copy-Item -LiteralPath $taskJar -Destination (Join-Path $taskRelease $taskJarName)
$taskSourceDir=Join-Path $taskRelease 'source-files'
foreach($taskInput in $taskFull.record.sourceHashes){
    $taskSource=(Resolve-Path -LiteralPath (Join-Path $taskRoot $taskInput.path)).Path
    $taskRelative=$taskInput.path.Replace('\','/')
    if($taskRelative.StartsWith('../creator-ui-prototype/')){$taskRelative='creator-ui-prototype/'+$taskRelative.Substring('../creator-ui-prototype/'.Length)}
    elseif($taskRelative.StartsWith('../') -or [IO.Path]::IsPathRooted($taskRelative)){throw 'Source path outside declared projects'}
    $taskTarget=Join-Path $taskSourceDir $taskRelative
    New-Item -ItemType Directory -Force -Path (Split-Path $taskTarget) | Out-Null
    Copy-Item -LiteralPath $taskSource -Destination $taskTarget
    if((Get-FileHash -LiteralPath $taskTarget).Hash -ne $taskInput.sha256){throw "Source snapshot differs: $taskRelative"}
}
Copy-Item -LiteralPath $PSCommandPath -Destination $taskRelease
$taskEvidenceDir=New-Item -ItemType Directory -Path (Join-Path $taskRelease 'runs')
foreach($taskInput in $taskInputs){Copy-Item -LiteralPath $taskInput.directory -Destination $taskEvidenceDir.FullName -Recurse}
$taskCompare=$taskInputs | Where-Object {$_.record.mode -eq 'compare'} | Select-Object -Last 1
$taskRows=Get-Content -LiteralPath (Join-Path $taskCompare.directory 'peek-comparison.json') -Raw | ConvertFrom-Json
$taskComparison=foreach($taskPhase in @('cold','switch','steady-diamond','steady-stone')){
    foreach($taskBackend in @('legacy','sodium')){
        $taskGroup=@($taskRows | Where-Object {!$_.warmup -and $_.phase -eq $taskPhase -and $_.backend -eq $taskBackend})
        if($taskGroup.Count -ne 3){throw 'Expected exactly three measured trials per phase/backend'}
        [ordered]@{phase=$taskPhase;backend=$taskBackend;trials=3;elapsedMedianMs=($taskGroup.elapsedMs|Sort-Object)[1];
            frameMedianMs=($taskGroup.medianFrameMs|Sort-Object)[1];frameP95MedianMs=($taskGroup.p95FrameMs|Sort-Object)[1];
            elapsedMinMs=($taskGroup.elapsedMs|Measure-Object -Minimum).Minimum;elapsedMaxMs=($taskGroup.elapsedMs|Measure-Object -Maximum).Maximum}
    }
}
$taskInventory=@(Get-ChildItem -LiteralPath $taskRelease -File -Recurse | ForEach-Object {
    [ordered]@{path=[IO.Path]::GetRelativePath($taskRelease,$_.FullName);bytes=$_.Length;sha256=(Get-FileHash -LiteralPath $_.FullName).Hash}
})
$taskManifest=[ordered]@{
    createdUtc=[DateTime]::UtcNow.ToString('o');project=$taskRoot;jar=$taskJarName;jarSha256=$taskFull.record.jarSha256;
    installed=$false;experimentalSodiumDefaultEnabled=$false;tests=$taskFull.record.counts;
    editor=(Get-Content -LiteralPath (Join-Path $taskFull.directory 'editor-tests.json') -Raw|ConvertFrom-Json);
    runs=@($taskInputs|ForEach-Object {[ordered]@{name=$_.name;mode=$_.record.mode;status=$_.record.status}});
    comparison=$taskComparison;files=$taskInventory
}
$taskManifest|ConvertTo-Json -Depth 9|Set-Content -LiteralPath (Join-Path $taskRelease 'delivery.json') -Encoding utf8
Write-Output "RENDER_NETWORK_DELIVERY_PASS $taskRelease; SHA256=$($taskFull.record.jarSha256); not installed"
