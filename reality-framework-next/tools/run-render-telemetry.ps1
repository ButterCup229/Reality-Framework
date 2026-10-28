param(
    [ValidateSet('Dense','Sparse','Both','Mixed','SensorsOnly')][string]$Profile='Both',
    [ValidateRange(1,6)][int]$MixedRepeats=3,
    [ValidateSet('NEAR_FIRST','VISIBLE_FIRST','FIFO')][string]$RefreshOrder='NEAR_FIRST',
    [ValidateRange(1,64)][int]$BackgroundSections=16,
    [switch]$ReuseSamplerLocations,
    [switch]$VerifySamplerLocations,
    [switch]$NativeRenderMetrics=$true,
    [switch]$PipelineMetrics=$true,
    [switch]$NoTelemetry,
    [switch]$Detailed,
    [string]$Python,
    [string]$Gradle,
    [ValidateRange(100,2000)][int]$SampleMilliseconds=200,
    [ValidateRange(5,60)][int]$SensorSeconds=10
)
$ErrorActionPreference='Stop'
if($VerifySamplerLocations -and -not $ReuseSamplerLocations){throw '-VerifySamplerLocations requires -ReuseSamplerLocations'}
if($NoTelemetry -and ($Detailed -or $VerifySamplerLocations -or $Profile -eq 'SensorsOnly')){throw '-NoTelemetry is a pressure-only control run, incompatible with detailed/verification/sensors-only'}
if($Profile -eq 'Mixed' -and $NoTelemetry){throw 'Mixed uses its own phase reports; NoTelemetry is currently only supported by Dense/Sparse'}
if($NoTelemetry){$NativeRenderMetrics=$false;$PipelineMetrics=$false}
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$taskFixture=Join-Path $taskRoot 'versions\neoforge-1.21.1\run-building-scene-smoke'
if(-not (Test-Path -LiteralPath (Join-Path $taskFixture 'saves\BuildingQA\level.dat'))){throw 'Missing isolated BuildingQA fixture'}
if(-not $Python){
    $Python=Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\dependencies\python\python.exe'
}
if(-not (Test-Path -LiteralPath $Python)){throw 'Supply -Python with a real Python 3 interpreter (stdlib only).'}
if(-not $Gradle){
    $taskWrapper=Join-Path $env:USERPROFILE '.gradle\wrapper\dists\gradle-8.10.2-bin'
    $Gradle=Get-ChildItem -LiteralPath $taskWrapper -Filter gradle.bat -File -Recurse | Select-Object -First 1 -ExpandProperty FullName
}
if(-not $Gradle -or -not (Test-Path -LiteralPath $Gradle)){throw 'Supply -Gradle with Gradle 8.10.2 gradle.bat'}
$taskNvml=Get-ChildItem -LiteralPath 'C:\Windows\System32\DriverStore\FileRepository' -Filter nvml.dll -File -Recurse -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1 -ExpandProperty FullName
# Unavailable GPU sensors are recorded by the collector, not a fabricated zero or a blocked CPU test.
if(-not $taskNvml){$taskNvml='unavailable'}
$taskRunning=@(Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" |
    Where-Object {$_.CommandLine -match 'cpw\.mods\.|net\.minecraft\.|BootstrapLauncher|LaunchTesting|reality\.buildingRefreshPressure' })
if($taskRunning.Count){throw "A game/test process is already running: $($taskRunning.ProcessId -join ','). Close it before an uncontaminated run."}
$taskOutput=Join-Path $taskRoot ('evidence\render-telemetry-'+(Get-Date -Format 'yyyyMMdd-HHmmss')+'-'+$Profile.ToLowerInvariant())
New-Item -ItemType Directory -Path $taskOutput | Out-Null
$taskHead=& git -C $taskRoot rev-parse --verify HEAD 2>$null
if($LASTEXITCODE -ne 0){$taskHead='unborn repository: use source-sha256.csv'}
$taskMetadata=[ordered]@{
    created_utc=[DateTime]::UtcNow.ToString('o');profile=$Profile;sample_ms=$SampleMilliseconds;detailed=[bool]$Detailed
    refresh_order=$RefreshOrder;background_sections=$BackgroundSections;mixed_repeats=$MixedRepeats
    reuse_sampler_locations=[bool]$ReuseSamplerLocations;verify_sampler_locations=[bool]$VerifySamplerLocations
    native_render_metrics=[bool]$NativeRenderMetrics
    pipeline_metrics=[bool]$PipelineMetrics;no_telemetry=[bool]$NoTelemetry
    fixture=$taskFixture;python=$Python;gradle=$Gradle;nvml=$taskNvml
    cpu=@(Get-CimInstance Win32_Processor | Select-Object Name,NumberOfCores,NumberOfLogicalProcessors,MaxClockSpeed)
    machine=Get-CimInstance Win32_ComputerSystem | Select-Object Manufacturer,Model,TotalPhysicalMemory
    gpu=@(Get-CimInstance Win32_VideoController | Select-Object Name,DriverVersion)
    battery=@(Get-CimInstance Win32_Battery | Select-Object BatteryStatus,EstimatedChargeRemaining)
    git_head=$taskHead;git_status=@(& git -C $taskRoot status --short)
}
$taskMetadata | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath (Join-Path $taskOutput 'machine.json') -Encoding utf8
# Source fingerprints are necessary because this workspace includes uncommitted work.
$taskSources=@(
    (Join-Path $taskRoot 'versions\neoforge-1.21.1\src\main\java\com\reality\neoforge\creator\BuildingRefreshPressureSmoke.java'),
    (Join-Path $taskRoot 'versions\neoforge-1.21.1\src\main\java\com\reality\neoforge\creator\RenderPressureTelemetry.java'),
    (Join-Path $taskRoot 'versions\neoforge-1.21.1\src\main\java\com\reality\neoforge\mixin\client\ShaderSamplerLocationMixin.java'),
    (Join-Path $taskRoot 'versions\neoforge-1.21.1\src\main\java\com\reality\neoforge\mixin\client\SectionCompileMetricsMixin.java'),
    (Join-Path $taskRoot 'versions\neoforge-1.21.1\src\main\java\com\reality\neoforge\mixin\client\VertexUploadMetricsMixin.java'),
    (Join-Path $taskRoot 'compat\neoforge-1.21.1\src\main\java\com\reality\neoforge\compat\RenderTuningMixinPlugin.java'),
    (Join-Path $taskRoot 'versions\neoforge-1.21.1\src\main\resources\reality.client.mixins.json'),
    (Join-Path $taskRoot 'build-logic\neoforge-runs.gradle'),
    (Join-Path $taskRoot 'compat\neoforge-1.21.1\compat.gradle'),
    (Join-Path $taskRoot 'common\src\main\java\com\reality\common\diagnostics\PipelineMetrics.java'),
    (Join-Path $PSScriptRoot 'render-telemetry.py'),
    (Join-Path $PSScriptRoot 'summarize-mixed-render.py'),
    (Join-Path $PSScriptRoot 'RenderJfrSummary.java'),
    (Join-Path $PSScriptRoot 'ManagedProcess.cs'),
    $PSCommandPath
)
$csPath = Join-Path $PSScriptRoot 'ManagedProcess.cs'
if (-not ([System.Management.Automation.PSTypeName]'RealityTooling.ManagedProcess').Type) {
    Add-Type -Path $csPath
}
$taskSources+=@(Get-ChildItem -LiteralPath (Join-Path $taskRoot 'versions\neoforge-1.21.1\src\main\java\com\reality\neoforge\client\refresh') -Filter '*.java' -File | Select-Object -ExpandProperty FullName)
$taskSources+=@(foreach($taskTree in @('core/src/main/java','common/src/main/java','versions/neoforge-1.21.1/src/main/java','compat/neoforge-1.21.1/src/main/java')){
    Get-ChildItem -LiteralPath (Join-Path $taskRoot $taskTree) -Recurse -Filter '*.java' -File | Select-Object -ExpandProperty FullName
})
$taskSources=@($taskSources | Sort-Object -Unique)
$taskSources | ForEach-Object { Get-FileHash -LiteralPath $_ -Algorithm SHA256 } | Export-Csv -LiteralPath (Join-Path $taskOutput 'source-sha256.csv') -Encoding utf8 -NoTypeInformation
& $Python (Join-Path $PSScriptRoot 'render-telemetry.py') selftest
if($LASTEXITCODE -ne 0){throw 'Telemetry helper tests failed'}
Write-Host "Evidence: $taskOutput"
$taskProfiles=if($Profile -eq 'Both'){@('Dense','Sparse')}else{@($Profile)}
foreach($taskProfile in $taskProfiles){
    $taskRun=Join-Path $taskOutput $taskProfile.ToLowerInvariant()
    New-Item -ItemType Directory -Path $taskRun | Out-Null
    $taskCollector=$null
    $taskCode=$null
    $taskStarted=Get-Date
    try {
        if(-not $NoTelemetry){
            $stdoutLog = Join-Path $taskRun 'collector-stdout.log'
            $stderrLog = Join-Path $taskRun 'collector-stderr.log'
            $taskCollector = [RealityTooling.ManagedProcess]::Start(
                $Python,
                ('"{0}" capture --output "{1}" --nvml "{2}" --interval-ms {3} --timeout 1200' -f (Join-Path $PSScriptRoot 'render-telemetry.py'), $taskRun, $taskNvml, $SampleMilliseconds),
                $stdoutLog,
                $stderrLog
            )
        }
        if($Profile -eq 'SensorsOnly'){
            Start-Sleep -Seconds $SensorSeconds
            $taskCode=0
        } else {
            $taskArguments=@(':versions:neoforge-1.21.1:runBuildingRefreshPressure',
                '-PbuildingRefreshPressure','-PrefreshComplexModels','-PrefreshUncapped',
                "-PrefreshOrder=$RefreshOrder","-PrefreshBackgroundSections=$BackgroundSections",'--offline','--console=plain')
            if(-not $NoTelemetry){$taskArguments+="-PrenderTelemetryDir=$taskRun"}
            if($taskProfile -eq 'Sparse'){$taskArguments+='-PrefreshSparse'}
            if($taskProfile -eq 'Mixed'){$taskArguments+='-PrefreshMixedView';$taskArguments+="-PrefreshMixedRepeats=$MixedRepeats"}
            if($NativeRenderMetrics){$taskArguments+='-PnativeRenderMetrics'}
            if($PipelineMetrics){$taskArguments+='-PpipelineMetrics'}
            if($ReuseSamplerLocations){$taskArguments+='-PreuseShaderSamplerLocations'}
            if($VerifySamplerLocations){$taskArguments+='-PverifyShaderSamplerLocations'}
            if($Detailed){$taskArguments+='-PrenderTelemetryDetailed'}
            [pscustomobject]@{executable=$Gradle;arguments=$taskArguments;cwd=$taskRoot} | ConvertTo-Json |
                Set-Content -LiteralPath (Join-Path $taskRun 'command.json') -Encoding utf8
            Push-Location $taskRoot
            try {
                # Tee retains exact stdout/stderr without making the operator type game commands.
                & $Gradle @taskArguments 2>&1 | Tee-Object -FilePath (Join-Path $taskRun 'gradle.log')
                $taskCode=$LASTEXITCODE
            } finally {Pop-Location}
        }
    } finally {
        New-Item -ItemType File -Path (Join-Path $taskRun 'stop-collector') -Force | Out-Null
        $collectorExit = $null
        $collectorDrainTimeout = $false
        $collectorStreamError = $null
        if($taskCollector){
            try {
                if(-not $taskCollector.WaitForExit(10000)){
                    # Only this invocation's sampler process; never kill an existing game or Gradle daemon.
                    $taskCollector.Kill();$taskCollector.WaitForExit(3000)
                }
                $collectorExit = $taskCollector.Process.ExitCode
                $collectorDrainTimeout = $taskCollector.DrainTimedOut
                if ($taskCollector.StreamException) {
                    $collectorStreamError = $taskCollector.StreamException.ToString()
                }
            } finally {
                $taskCollector.Dispose()
            }
        }
        [pscustomobject]@{gradle_exit=$taskCode;collector_exit=$collectorExit;
            collector_drain_timeout=$collectorDrainTimeout;collector_stream_error=$collectorStreamError;
            started=$taskStarted.ToUniversalTime().ToString('o');ended=[DateTime]::UtcNow.ToString('o')} |
            ConvertTo-Json | Set-Content -LiteralPath (Join-Path $taskRun 'exit.json') -Encoding utf8
        Get-ChildItem -LiteralPath $taskFixture -Filter 'refresh-pressure-frames-*.csv' -File |
            Where-Object {$_.LastWriteTime -ge $taskStarted} | Copy-Item -Destination $taskRun
    }
    if($taskCode -ne 0){throw "Gradle failed; evidence retained: $taskRun"}
    if($taskCollector -and ($collectorExit -eq $null -or $collectorExit -ne 0 -or $collectorDrainTimeout -or $collectorStreamError)){
        throw "Hardware collector failed (exit=$collectorExit, drainTimeout=$collectorDrainTimeout, streamError=$collectorStreamError); evidence retained: $taskRun"
    }
    if($Profile -ne 'SensorsOnly'){
        if($taskProfile -eq 'Mixed'){
            & $Python (Join-Path $PSScriptRoot 'summarize-mixed-render.py') $taskRun --repeats $MixedRepeats
            if($LASTEXITCODE -ne 0){throw "Mixed visibility report failed: $taskRun"}
        }else{
            & (Join-Path $PSScriptRoot 'summarize-refresh-pressure.ps1') -Log (Join-Path $taskRun 'gradle.log') -OutputDirectory $taskRun
        }
        if(-not $NoTelemetry -and $taskProfile -ne 'Mixed'){
            & $Python (Join-Path $PSScriptRoot 'render-telemetry.py') report --output $taskRun
            if($LASTEXITCODE -ne 0){throw "Telemetry report failed: $taskRun"}
        }
        if($Detailed){
            $taskGameMetadata=Get-Content -LiteralPath (Join-Path $taskRun 'game.json') -Raw | ConvertFrom-Json
            $taskJava=Join-Path $taskGameMetadata.java_home 'bin\java.exe'
            if(-not (Test-Path -LiteralPath $taskJava)){throw 'The game Java runtime is unavailable for JFR analysis'}
            & $taskJava (Join-Path $PSScriptRoot 'RenderJfrSummary.java') $taskRun
            if($LASTEXITCODE -ne 0){throw "JFR summary failed: $taskRun"}
        }
    }
}
$taskAfter=@($taskSources | ForEach-Object { Get-FileHash -LiteralPath $_ -Algorithm SHA256 })
$taskAfter | Export-Csv -LiteralPath (Join-Path $taskOutput 'source-after.csv') -Encoding utf8 -NoTypeInformation
$taskBefore=Import-Csv -LiteralPath (Join-Path $taskOutput 'source-sha256.csv')
if(Compare-Object @($taskBefore | ForEach-Object {"$($_.Path)|$($_.Hash)"}) @($taskAfter | ForEach-Object {"$($_.Path)|$($_.Hash)"})){
    throw 'Measured sources changed during the run; results cannot describe a fixed candidate'
}
Write-Host "Completed. Evidence: $taskOutput"
