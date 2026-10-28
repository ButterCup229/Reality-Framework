param(
    [Parameter(Mandatory=$true)][string]$Control,
    [Parameter(Mandatory=$true)][string]$Measured,
    [Parameter(Mandatory=$true)][string]$OutputDirectory
)
$ErrorActionPreference='Stop'
# Inputs are per-profile evidence directories, not raw game directories.
$taskA=[IO.Path]::GetFullPath($Control);$taskB=[IO.Path]::GetFullPath($Measured)
foreach($taskPath in @($taskA,$taskB)){
    $taskExit=Get-Content -LiteralPath (Join-Path $taskPath 'exit.json') -Raw | ConvertFrom-Json
    if($taskExit.gradle_exit -ne 0){throw "Failed run: $taskPath"}
    foreach($taskFile in @('source-sha256.csv','source-after.csv')){
        if(-not (Test-Path -LiteralPath (Join-Path (Split-Path $taskPath) $taskFile))){throw "Missing source identity: $taskPath"}
    }
    $taskBefore=Import-Csv -LiteralPath (Join-Path (Split-Path $taskPath) 'source-sha256.csv')
    $taskAfter=Import-Csv -LiteralPath (Join-Path (Split-Path $taskPath) 'source-after.csv')
    if(Compare-Object @($taskBefore | ForEach-Object {"$($_.Path)|$($_.Hash)"}) @($taskAfter | ForEach-Object {"$($_.Path)|$($_.Hash)"})){throw 'Source drift within run'}
}
$taskSourceA=Import-Csv -LiteralPath (Join-Path (Split-Path $taskA) 'source-sha256.csv')
$taskSourceB=Import-Csv -LiteralPath (Join-Path (Split-Path $taskB) 'source-sha256.csv')
if(Compare-Object @($taskSourceA | ForEach-Object {"$($_.Path)|$($_.Hash)"}) @($taskSourceB | ForEach-Object {"$($_.Path)|$($_.Hash)"})){throw 'Different source revisions'}
$taskMetaA=Get-Content -LiteralPath (Join-Path (Split-Path $taskA) 'machine.json') -Raw | ConvertFrom-Json
$taskMetaB=Get-Content -LiteralPath (Join-Path (Split-Path $taskB) 'machine.json') -Raw | ConvertFrom-Json
foreach($taskKey in @('profile','refresh_order','background_sections','reuse_sampler_locations','verify_sampler_locations','fixture','detailed')){
    if($taskMetaA.$taskKey -ne $taskMetaB.$taskKey){throw "Unmatched condition: $taskKey"}
}
if(-not $taskMetaA.no_telemetry -or $taskMetaB.no_telemetry){throw 'Expected an uninstrumented control and an instrumented run'}
$taskRowsA=@(Get-Content -LiteralPath (Join-Path $taskA 'summary.json') -Raw | ConvertFrom-Json)
$taskRowsB=@(Get-Content -LiteralPath (Join-Path $taskB 'summary.json') -Raw | ConvertFrom-Json)
if($taskRowsA.Count -ne 5 -or $taskRowsB.Count -ne 5){throw 'Expected all five budgets'}
$taskRows=@(foreach($taskRow in $taskRowsA){
    $taskMatch=@($taskRowsB | Where-Object {$_.budget -eq $taskRow.budget})
    if($taskMatch.Count -ne 1 -or $taskRow.n -ne 6 -or $taskMatch[0].n -ne 6){throw 'Incomplete trials'}
    $taskOther=$taskMatch[0]
    [pscustomobject]@{
        budget=$taskRow.budget
        control_completion_ms=$taskRow.last_mesh_median_ms;measured_completion_ms=$taskOther.last_mesh_median_ms
        completion_change_percent=100*($taskOther.last_mesh_median_ms/$taskRow.last_mesh_median_ms-1)
        control_pre_fps=$taskRow.pre_mean_fps_median;measured_pre_fps=$taskOther.pre_mean_fps_median
        control_switch_fps=$taskRow.mean_fps_median;measured_switch_fps=$taskOther.mean_fps_median
        switch_fps_change_percent=100*($taskOther.mean_fps_median/$taskRow.mean_fps_median-1)
        control_p95_ms=$taskRow.per_trial_p95_median_ms;measured_p95_ms=$taskOther.per_trial_p95_median_ms
    }
})
if(Test-Path -LiteralPath $OutputDirectory){throw 'Choose a new comparison output directory'}
New-Item -ItemType Directory -Path $OutputDirectory | Out-Null
$taskRows | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $OutputDirectory 'comparison.json') -Encoding UTF8
$taskLines=@('# 采集开销对照','','同源码；每挡 6 次正式切换。以下是本次观测差值，不自动归因为探针开销。应交错复跑，核对稳定帧率和温度／频率漂移。','',
    "| 每 tick | 完成 ms（关／开） | 稳定 FPS（关／开） | 切换 FPS（关／开） | 切换 FPS 差值 | P95 ms（关／开） |",
    '|---|---|---|---|---|---|')
foreach($taskRow in $taskRows){
    $taskLines+=('| {0} | {1:F2} / {2:F2} | {3:F2} / {4:F2} | {5:F2} / {6:F2} | {7:F2}% | {8:F2} / {9:F2} |' -f
        $taskRow.budget,$taskRow.control_completion_ms,$taskRow.measured_completion_ms,$taskRow.control_pre_fps,$taskRow.measured_pre_fps,
        $taskRow.control_switch_fps,$taskRow.measured_switch_fps,$taskRow.switch_fps_change_percent,$taskRow.control_p95_ms,$taskRow.measured_p95_ms)
}
$taskLines+=@('',"Control: $taskA","Measured: $taskB",'','此场景测试渲染重建，不证明缓存读取、结构应用、网络或多人服务器性能。JFR 不在本次常规探针对照内。')
$taskLines | Set-Content -LiteralPath (Join-Path $OutputDirectory 'REPORT.md') -Encoding UTF8
$taskRows | Format-Table -AutoSize
