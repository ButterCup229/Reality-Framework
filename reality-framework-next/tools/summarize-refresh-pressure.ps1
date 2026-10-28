param(
    [Parameter(Mandatory=$true)][string]$Log,
    [Parameter(Mandatory=$true)][string]$OutputDirectory
)
$ErrorActionPreference='Stop'
$taskLines=Get-Content -LiteralPath $Log
if(-not ($taskLines -match 'REFRESH_PRESSURE_PASS ') -or ($taskLines -match 'REFRESH_PRESSURE_FAIL')) {
    throw 'No successful complete pressure run, or a failure marker is present.'
}
function Read-Metrics([string]$Line) {
    $taskFields=[ordered]@{}
    foreach($taskMatch in [regex]::Matches($Line,'(\w+)=([^\s]+)')) {
        $taskFields[$taskMatch.Groups[1].Value]=$taskMatch.Groups[2].Value
    }
    return $taskFields
}
function Get-Median($Values) {
    $taskSorted=@($Values | Sort-Object)
    if($taskSorted.Count -eq 0){throw 'No values'}
    if($taskSorted.Count % 2){return $taskSorted[[int][math]::Floor($taskSorted.Count/2)]}
    return ($taskSorted[$taskSorted.Count/2-1]+$taskSorted[$taskSorted.Count/2])/2
}
function As-Number($Value){return [double]::Parse($Value,[Globalization.CultureInfo]::InvariantCulture)}
$taskFrames=@{}
$taskPreFrames=@{}
$taskUncapped=[bool]($taskLines -match 'REFRESH_PRESSURE_SETUP .*cap=unlimited')
$taskBudgets=if($taskUncapped){@(4,8,16,32,64)}else{@(4,8,16)}
foreach($taskLine in $taskLines | Where-Object {$_ -match 'REFRESH_PRESSURE_FRAMES label=PRE'}) {
    $taskFields=Read-Metrics $taskLine
    $taskPreFrames[[int]$taskFields.trial]=$taskFields
}
foreach($taskLine in $taskLines | Where-Object {$_ -match 'REFRESH_PRESSURE_FRAMES label=TRIAL'}) {
    $taskFields=Read-Metrics $taskLine
    $taskFrames[[int]$taskFields.trial]=$taskFields
}
$taskResults=@(foreach($taskLine in $taskLines | Where-Object {$_ -match 'REFRESH_PRESSURE_RESULT '}) {
    $taskFields=Read-Metrics $taskLine
    $taskTrial=[int]$taskFields.trial
    if(-not $taskFrames.ContainsKey($taskTrial)){throw "No frame evidence for trial $taskTrial"}
    $taskFrame=$taskFrames[$taskTrial]
    if($taskUncapped -and -not $taskPreFrames.ContainsKey($taskTrial)){throw "No paired FPS baseline for trial $taskTrial"}
    if($taskFields.targets -ne '512' -or $taskFields.visible -ne '512' -or $taskFields.dispatched -ne '512'){
        throw "Incomplete or contaminated workload in trial $taskTrial"
    }
    [pscustomobject]@{
        trial=$taskTrial;budget=[int]$taskFields.budget;warmup=$taskFields.warmup -eq 'true'
        first_ms=As-Number $taskFields.first_ms;dispatch_ms=As-Number $taskFields.dispatch_ms
        last_mesh_ms=As-Number $taskFields.last_mesh_ms;dispatch_cpu_ms=As-Number $taskFields.dispatch_cpu_ms
        palette_ms=As-Number $taskFields.palette_ms;check_mean_ms=As-Number $taskFields.check_mean_ms
        check_max_ms=As-Number $taskFields.check_max_ms;frames=[int]$taskFrame.samples
        p50_ms=As-Number $taskFrame.p50_ms;p95_ms=As-Number $taskFrame.p95_ms
        p99_ms=As-Number $taskFrame.p99_ms;max_ms=As-Number $taskFrame.max_ms
        gt33=[int]$taskFrame.gt33;gt50=[int]$taskFrame.gt50;gt100=[int]$taskFrame.gt100
        mean_fps=if($taskUncapped){As-Number $taskFrame.mean_fps}else{$null}
        pre_mean_fps=if($taskUncapped){As-Number $taskPreFrames[$taskTrial].mean_fps}else{$null}
        fps_drop_percent=if($taskUncapped){100*(1-(As-Number $taskFrame.mean_fps)/(As-Number $taskPreFrames[$taskTrial].mean_fps))}else{$null}
    }
})
$taskExpected=if($taskUncapped){35}else{21}
if($taskResults.Count -ne $taskExpected -or @($taskResults.trial | Sort-Object -Unique).Count -ne $taskExpected){
    throw "Expected $taskExpected unique trials including warm-ups"
}
$taskSummary=@(foreach($taskBudget in $taskBudgets) {
    $taskGroup=@($taskResults | Where-Object { -not $_.warmup -and $_.budget -eq $taskBudget })
    if($taskGroup.Count -ne 6){throw "Expected 6 measured trials for budget $taskBudget"}
    [pscustomobject]@{
        budget=$taskBudget;n=$taskGroup.Count
        last_mesh_median_ms=Get-Median $taskGroup.last_mesh_ms
        last_mesh_min_ms=($taskGroup.last_mesh_ms | Measure-Object -Minimum).Minimum
        last_mesh_max_ms=($taskGroup.last_mesh_ms | Measure-Object -Maximum).Maximum
        dispatch_median_ms=Get-Median $taskGroup.dispatch_ms
        first_median_ms=Get-Median $taskGroup.first_ms
        per_trial_p95_median_ms=Get-Median $taskGroup.p95_ms
        per_trial_p99_median_ms=Get-Median $taskGroup.p99_ms
        worst_frame_ms=($taskGroup.max_ms | Measure-Object -Maximum).Maximum
        frames=($taskGroup.frames | Measure-Object -Sum).Sum
        gt33=($taskGroup.gt33 | Measure-Object -Sum).Sum
        gt50=($taskGroup.gt50 | Measure-Object -Sum).Sum
        gt100=($taskGroup.gt100 | Measure-Object -Sum).Sum
        dispatch_cpu_median_ms=Get-Median $taskGroup.dispatch_cpu_ms
        excluded_palette_median_ms=Get-Median $taskGroup.palette_ms
        mean_fps_median=if($taskUncapped){Get-Median $taskGroup.mean_fps}else{$null}
        pre_mean_fps_median=if($taskUncapped){Get-Median $taskGroup.pre_mean_fps}else{$null}
        paired_fps_drop_median_percent=if($taskUncapped){Get-Median $taskGroup.fps_drop_percent}else{$null}
    }
})
New-Item -ItemType Directory -Force -Path $OutputDirectory | Out-Null
$taskResults | Export-Csv -LiteralPath (Join-Path $OutputDirectory 'trials.csv') -NoTypeInformation -Encoding utf8
$taskSummary | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $OutputDirectory 'summary.json') -Encoding utf8
Get-FileHash -Algorithm SHA256 -LiteralPath $Log | Export-Csv -LiteralPath (Join-Path $OutputDirectory 'log-sha256.csv') -NoTypeInformation -Encoding utf8
$taskSummary | Format-Table -AutoSize
