param(
    [switch]$Metrics,
    [switch]$Hardware,
    [switch]$RenderFollowup,
    [switch]$WorkAllocation,
    [ValidateSet('unit','regression','network','protocol','published','mainworld','refresh','complex','pressure','client','window','iris-window','iris-shaders','assets','multi','compare','layout','full')][string]$Mode = 'unit',
    [string]$Gradle = 'C:\Users\13651\.gradle\wrapper\dists\gradle-8.10.2-bin\a04bxjujx95o3nb99gddekhwo\gradle-8.10.2\bin\gradle.bat',
    [string]$JavaHome = 'G:\Games\MC\JAVA\JAVA21',
    [string]$SodiumJar = 'G:\Games\MC\.minecraft\versions\深空孤舰-建筑精修-v4\mods\[钠] sodium-neoforge-0.8.13+mc1.21.1.jar',
    [string]$IrisJar = 'G:\Games\MC\.minecraft\versions\深空孤舰-建筑精修-v4\mods\iris-neoforge-1.8.14-beta.1+mc1.21.1.jar'
)
$ErrorActionPreference = 'Stop'
if($Hardware -and $Mode -notin @('compare','refresh')){throw '-Hardware supports compare/refresh only'}
if($RenderFollowup -and $Mode -ne 'compare'){throw '-RenderFollowup requires compare'}
if($WorkAllocation -and ($Mode -ne 'compare' -or $RenderFollowup)){throw '-WorkAllocation requires compare and cannot be combined with RenderFollowup'}
if($Hardware){$Metrics=$true}
$taskCollector=$null
$taskPriorJavaHome = $env:JAVA_HOME
$taskRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$taskModule = Join-Path $taskRoot 'versions\neoforge-1.21.1'
$taskEvidence = Join-Path $taskRoot ('evidence\sodium-peek-20261022\runs\' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + $Mode + '-' + [guid]::NewGuid().ToString('N').Substring(0,6))
New-Item -ItemType Directory -Path $taskEvidence | Out-Null
$taskStartedUtc = [DateTime]::UtcNow
$taskResult = [ordered]@{ mode=$Mode; startedUtc=$taskStartedUtc.ToString('o'); status='running'; exitCode=$null; command=@(); sourceHashes=@(); sourceUnchanged=$false }
function Source-Hashes {
    if ($Mode -eq 'full') {
        $files = @('build.gradle','settings.gradle','gradle.properties','tools/run-sodium-peek-probe.ps1','tools/verify-closeout-release.ps1',
            'tools/render-telemetry.py','tools/ManagedProcess.cs','tools/RenderJfrSummary.java','tools/summarize-sodium-followup.py')
        foreach ($module in @('core','common','script-worker','versions/neoforge-1.21.1')) {
            $files += "$module/build.gradle"
            $files += @(Get-ChildItem (Join-Path $taskRoot "$module/src") -File -Recurse | ForEach-Object { [IO.Path]::GetRelativePath($taskRoot,$_.FullName) })
        }
        foreach ($dir in @('compat','build-logic')) {
            $files += @(Get-ChildItem (Join-Path $taskRoot $dir) -File -Recurse | ForEach-Object { [IO.Path]::GetRelativePath($taskRoot,$_.FullName) })
        }
        $files += 'script-worker/dependencies.lock.json'
        $files += @(Get-ChildItem (Join-Path $taskRoot '../creator-ui-prototype') -File | Where-Object { $_.Extension -in @('.js','.cjs','.json','.css','.html') } | ForEach-Object { [IO.Path]::GetRelativePath($taskRoot,$_.FullName) })
        return @($files | Sort-Object -Unique | ForEach-Object { [ordered]@{ path=$_; sha256=(Get-FileHash -LiteralPath (Join-Path $taskRoot $_)).Hash } })
    }
    $files = @('build-logic/neoforge-runs.gradle','compat/neoforge-1.21.1/compat.gradle',
        'versions/neoforge-1.21.1/src/main/resources/META-INF/neoforge.mods.toml',
        'compat/neoforge-1.21.1/src/main/java/com/reality/neoforge/compat/RenderTuningMixinPlugin.java',
        'versions/neoforge-1.21.1/src/main/resources/reality.client.mixins.json','tools/run-sodium-peek-probe.ps1')
    $files += 'versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/render/block/NativeVisualShapes.java'
    $files += 'versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/render/block/RealityVisualBakedModelWrapper.java'
    $files += @(Get-ChildItem (Join-Path $taskRoot 'versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/peek') -File | ForEach-Object { [IO.Path]::GetRelativePath($taskRoot,$_.FullName) })
    $files += @(Get-ChildItem (Join-Path $taskRoot 'versions/neoforge-1.21.1/src/test/java/com/reality/neoforge/client/peek') -File | ForEach-Object { [IO.Path]::GetRelativePath($taskRoot,$_.FullName) })
    $files += @('build-logic/release-layout.gradle','versions/neoforge-1.21.1/build.gradle')
    $files += 'common/src/main/java/com/reality/common/diagnostics/PipelineMetrics.java'
    $files += @('versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/creator/render/RenderPressureTelemetry.java',
        'tools/render-telemetry.py','tools/ManagedProcess.cs','tools/RenderJfrSummary.java')
    foreach($dir in @('common/src/main/java/com/reality/common/creator/cache','common/src/test/java/com/reality/common/creator/cache',
        'versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/buildingcache',
        'versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/work',
        'versions/neoforge-1.21.1/src/test/java/com/reality/neoforge/client/work',
        'versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/refresh',
        'versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/peek',
        'versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/network/peek')) {
        $files += @(Get-ChildItem (Join-Path $taskRoot $dir) -Filter '*.java' -File -Recurse | ForEach-Object { [IO.Path]::GetRelativePath($taskRoot,$_.FullName) })
    }
    foreach($name in @('ExternalCanvasSmoke','ExternalScaleSmoke','BuildingPressureSmoke','SodiumRefreshSmoke','PeekVisualAssetSmoke','PublishedPeekClientSmoke','BuildingCacheClientSmoke','BuildingCacheGameTests','PeekSubscriptionGameTests','BuildingCacheServer')){
        $path="versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/creator/$name.java"
        if(Test-Path -LiteralPath (Join-Path $taskRoot $path)){$files+=$path}
    }
    $files += @(Get-ChildItem (Join-Path $taskRoot 'versions/neoforge-1.21.1/src/test/java/com/reality/neoforge/network') -Filter 'Peek*Test.java' -File | ForEach-Object { [IO.Path]::GetRelativePath($taskRoot,$_.FullName) })
    $files += @(Get-ChildItem (Join-Path $taskRoot 'compat/neoforge-1.21.1/src/main/java/com/reality/neoforge/compat/sodium') -File | ForEach-Object { [IO.Path]::GetRelativePath($taskRoot,$_.FullName) })
    $files += @(Get-ChildItem (Join-Path $taskRoot 'compat/neoforge-1.21.1/src/main/java/com/reality/neoforge/mixin/client') -Filter 'Sodium*.java' | ForEach-Object { [IO.Path]::GetRelativePath($taskRoot,$_.FullName) })
    $files += @(Get-ChildItem (Join-Path $taskRoot 'compat/neoforge-1.21.1/src/test/java/com/reality/neoforge/compat/sodium') -File | ForEach-Object { [IO.Path]::GetRelativePath($taskRoot,$_.FullName) })
    @($files | Sort-Object -Unique | ForEach-Object { [ordered]@{ path=$_; sha256=(Get-FileHash -LiteralPath (Join-Path $taskRoot $_)).Hash } })
}
function No-Reparse([string]$path) {
    $item = Get-Item -LiteralPath $path
    while ($null -ne $item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Reparse path not allowed for test preparation: $path" }
        $item = $item.Parent
    }
}
try {
    if (!(Test-Path -LiteralPath (Join-Path $JavaHome 'bin\java.exe'))) { throw 'Java 21 installation not found; specify -JavaHome' }
    $env:JAVA_HOME = $JavaHome
    $taskResult.javaHome = $JavaHome
    $taskResult.sourceHashes = Source-Hashes
    $taskResult.sourceHashes | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $taskEvidence 'sources-before.json') -Encoding utf8
    $taskArgs = @('--offline','--console=plain')
    if($Metrics){$taskArgs += '-PpipelineMetrics'}
    switch ($Mode) {
        'full' { $taskArgs += @('build','--rerun-tasks') }
        'unit' { $taskArgs += @(':versions:neoforge-1.21.1:test','--tests','*SodiumPeekGateTest','--rerun-tasks') }
        'regression' { $taskArgs += @(':versions:neoforge-1.21.1:test','--tests','com.reality.neoforge.client.peek.*',
            '--tests','com.reality.neoforge.client.work.*',
            '--tests','com.reality.neoforge.client.refresh.*','--tests','com.reality.neoforge.client.render.block.*',
            '--tests','*Sodium*Test','--rerun-tasks') }
        'layout' { $taskArgs += ':versions:neoforge-1.21.1:verifyJarJarLayout' }
        'network' { $taskArgs += @(':common:test','--tests','com.reality.common.creator.cache.*','--tests','com.reality.common.diagnostics.*',
            ':versions:neoforge-1.21.1:test','--tests','com.reality.neoforge.network.Peek*Test','--rerun-tasks') }
        { $_ -in @('client','window','iris-window','iris-shaders','assets','multi','refresh','complex','pressure','compare','published','mainworld','protocol') } {
            $running = @(Get-CimInstance Win32_Process -Filter "name='java.exe' or name='javaw.exe'" | Where-Object { $_.CommandLine -match 'BootstrapLauncher|--launchTarget|KnotClient|minecraft.client.main.Main' })
            $running += @(Get-CimInstance Win32_Process -Filter "name='java.exe' or name='javaw.exe'" | Where-Object { $_.CommandLine -match 'net.caffeinemc.sodium / net.minecraft.client.main.Main' })
            if ($running) { throw 'A Minecraft process is already running; do not interfere with it.' }
            if ((Get-FileHash -LiteralPath $SodiumJar).Hash -ne '575D187B15328D7BDDD8A9B1BEE64333C22C14735F5780EC49EAC0CD5503C08D') { throw 'Sodium fixture hash differs from the audited version' }
            $taskResult.sodiumSha256 = (Get-FileHash -LiteralPath $SodiumJar).Hash
            No-Reparse $taskModule
            $fixture = Join-Path $taskModule $(if($Mode -eq 'protocol'){'run-timing-test'}elseif($Mode -eq 'mainworld'){'run-building-scene-smoke'}elseif($Mode -eq 'published'){'run-sodium-peek-published-smoke'}elseif($Mode -eq 'compare'){'run-sodium-peek-benchmark'}elseif($Mode -eq 'iris-shaders'){'run-sodium-peek-iris-shader-smoke'}elseif($Mode -eq 'iris-window'){'run-sodium-peek-iris-smoke'}else{'run-sodium-peek-smoke'})
            if($Mode -in @('assets','multi')){$fixture=Join-Path $taskModule "run-sodium-completion-$Mode"}
            if($Mode -eq 'refresh'){$fixture=Join-Path $taskModule 'run-sodium-refresh-smoke'}
            if($Mode -eq 'complex'){$fixture=Join-Path $taskModule 'run-sodium-peek-complex-smoke'}
            if($Mode -eq 'pressure'){$fixture=Join-Path $taskModule 'run-building-scene-smoke'}
            New-Item -ItemType Directory -Force -Path $fixture | Out-Null
            No-Reparse $fixture
            New-Item -ItemType Directory -Force -Path (Join-Path $fixture 'screenshots') | Out-Null
            $save = Join-Path $fixture 'saves\CanvasQA'
            if ($Mode -notin @('mainworld','protocol') -and !(Test-Path -LiteralPath $save)) {
                $template = Join-Path $taskModule 'run-external-canvas-smoke\saves\CanvasQA'
                No-Reparse $template
                if (!(Test-Path -LiteralPath (Join-Path $template 'level.dat'))) { throw 'Missing disposable CanvasQA template' }
                if (Get-ChildItem -LiteralPath $template -Recurse -Force | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint }) { throw 'Template contains reparse points' }
                New-Item -ItemType Directory -Force -Path (Split-Path $save) | Out-Null
                No-Reparse (Split-Path $save)
                Copy-Item -LiteralPath $template -Destination $save -Recurse
            }
            if($Mode -notin @('mainworld','protocol')){No-Reparse $save}
            if($Mode -eq 'protocol') {
                $taskArgs += @(':versions:neoforge-1.21.1:runTimingTest','-PtimingNamespace=reality_building_cache_qa')
                break
            }
            $mods = Join-Path $fixture 'mods'
            New-Item -ItemType Directory -Force -Path $mods | Out-Null
            No-Reparse $mods
            $localJar = Join-Path $mods 'sodium-neoforge-0.8.13+mc1.21.1.jar'
            if (!(Test-Path -LiteralPath $localJar)) { Copy-Item -LiteralPath $SodiumJar -Destination $localJar }
            $allowedJars = @($localJar)
            if($Mode -eq 'complex'){
                $ae='G:\Games\MC\.minecraft\versions\深空孤舰-建筑精修-v4\mods\appliedenergistics2-19.2.18.jar'
                $taskResult.aeSha256=(Get-FileHash -LiteralPath $ae).Hash
                if($taskResult.aeSha256 -ne 'DF15A07F86CA1CA93AA66373F9D5D84DD3D4586631FCEB38F4FBC85DAD591E39'){throw 'AE fixture changed'}
                $localAe=Join-Path $mods 'appliedenergistics2-19.2.18.jar'
                if(!(Test-Path -LiteralPath $localAe)){Copy-Item -LiteralPath $ae -Destination $localAe}
                if((Get-FileHash -LiteralPath $localAe).Hash -ne $taskResult.aeSha256){throw 'Unexpected AE content'}
                $allowedJars+=$localAe
                $guide='G:\Games\MC\.minecraft\versions\深空孤舰-建筑精修-v4\mods\guideme-21.1.19.jar'
                $taskResult.guideSha256=(Get-FileHash -LiteralPath $guide).Hash
                if($taskResult.guideSha256 -ne '2CE254EDB931C3C3CF81D69ABAF8F4CE5B871BF85E64984F366BF044173BD66A'){throw 'AE dependency changed'}
                $localGuide=Join-Path $mods 'guideme-21.1.19.jar'
                if(!(Test-Path -LiteralPath $localGuide)){Copy-Item -LiteralPath $guide -Destination $localGuide}
                if((Get-FileHash -LiteralPath $localGuide).Hash -ne $taskResult.guideSha256){throw 'Unexpected AE dependency content'}
                $allowedJars+=$localGuide
            }
            if($Mode -in @('iris-window','iris-shaders','assets')) {
                $taskResult.irisSha256=(Get-FileHash -LiteralPath $IrisJar).Hash
                if($taskResult.irisSha256 -ne '60D5F8BF52F25E9986440F4A4270A6BD986D9CFF994510E1108AC1547063B314'){throw 'Iris fixture hash differs from the audited version'}
                $localIris=Join-Path $mods 'iris-neoforge-1.8.14-beta.1+mc1.21.1.jar'
                if(!(Test-Path -LiteralPath $localIris)){Copy-Item -LiteralPath $IrisJar -Destination $localIris}
                if((Get-FileHash -LiteralPath $localIris).Hash -ne $taskResult.irisSha256){throw 'Unexpected Iris fixture content'}
                $allowedJars += $localIris
            }
            if($Mode -in @('iris-shaders','assets')) {
                $packSource=Join-Path $taskModule 'run-external-canvas-smoke\shaderpacks\ComplementaryReimagined_r5.9.3.zip'
                $packDir=Join-Path $fixture 'shaderpacks'
                New-Item -ItemType Directory -Force -Path $packDir | Out-Null
                No-Reparse $packDir
                $pack=Join-Path $packDir 'ComplementaryReimagined_r5.9.3.zip'
                if(!(Test-Path -LiteralPath $pack)){Copy-Item -LiteralPath $packSource -Destination $pack}
                $taskResult.shaderSha256=(Get-FileHash -LiteralPath $packSource).Hash
                if((Get-FileHash -LiteralPath $pack).Hash -ne $taskResult.shaderSha256){throw 'Unexpected shader fixture content'}
                $shaderConfig=Join-Path $fixture 'config\iris.properties'
                No-Reparse $shaderConfig
                if(!(Select-String -LiteralPath $shaderConfig -Pattern '^enableShaders=true$' -Quiet)){throw 'Shader fixture must explicitly enable the pack'}
                $taskResult.shaderConfigSha256=(Get-FileHash -LiteralPath $shaderConfig).Hash
            }
            $unexpected = @(Get-ChildItem -LiteralPath $mods -File | Where-Object { $_.FullName -notin $allowedJars })
            if ($unexpected.Count -or (Get-FileHash -LiteralPath $localJar).Hash -ne $taskResult.sodiumSha256) { throw 'Unexpected test Mods: refusing to move or replace them' }
            $taskArgs += @(':versions:neoforge-1.21.1:runSodiumPeekSmoke','-PsodiumPeekSmoke')
            if ($Mode -in @('window','iris-window','iris-shaders')) { $taskArgs += '-PsodiumPeekWindowSmoke' }
            if ($Mode -in @('iris-window','iris-shaders')) { $taskArgs += '-PsodiumPeekIrisSmoke' }
            if ($Mode -eq 'iris-shaders') { $taskArgs += '-PsodiumPeekIrisShaders' }
            if ($Mode -eq 'compare') { $taskArgs += '-PsodiumPeekCompare' }
            if ($Mode -eq 'published') { $taskArgs += '-PpeekDeltaSmoke' }
            if ($Mode -eq 'complex') {$taskArgs+=@('-PsodiumComplexSmoke','-PsodiumPeekWindowSmoke')}
            if ($Mode -eq 'assets') {$taskArgs=@('--offline','--console=plain',':versions:neoforge-1.21.1:runExternalCanvasSmoke','-PexternalCanvasSmoke','-PsodiumCompletionAssets','-PpeekVisualAssetSmoke','-PpeekIrisSmoke')}
            if ($Mode -eq 'multi') {$taskArgs=@('--offline','--console=plain',':versions:neoforge-1.21.1:runExternalCanvasSmoke','-PexternalCanvasSmoke','-PsodiumCompletionMulti','-PexternalScaleSmoke')}
            if ($Mode -eq 'refresh') {$taskArgs=@('--offline','--console=plain',':versions:neoforge-1.21.1:runSodiumRefreshSmoke','-PsodiumRefreshSmoke')}
            if ($Mode -eq 'pressure') {$taskArgs=@('--offline','--console=plain',':versions:neoforge-1.21.1:runBuildingSceneSmoke','-PbuildingSceneSmoke','-PbuildingStressSmoke','-PsodiumCompletionPressure')}
            if ($Mode -eq 'mainworld') {
                $taskArgs=@('--offline','--console=plain',':versions:neoforge-1.21.1:runBuildingCacheSmoke','-PbuildingCacheSmoke',
                    '-PbuildingManifestSmoke','-PbuildingPairedSectionSmoke','-PcacheSmokeVisibleFirst','-PpipelineMetrics',('-PpipelineMetricsDir='+$taskEvidence))
            }
        }
    }
    $taskResult.command = @($Gradle) + $taskArgs
    if($RenderFollowup){$taskArgs+='-PpeekRenderFollowup'}
    if($WorkAllocation){$taskArgs+='-PpeekWorkAllocationCompare'}
    if($Hardware){
        $taskArgs+=@("-PrenderTelemetryDir=$taskEvidence",'-PrenderTelemetryDetailed')
        $taskPython=Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\dependencies\python\python.exe'
        if(!(Test-Path -LiteralPath $taskPython)){throw 'Missing telemetry Python runtime'}
        $taskNvml=Get-ChildItem -LiteralPath 'C:\Windows\System32\DriverStore\FileRepository' -Filter nvml.dll -File -Recurse -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending | Select-Object -First 1 -ExpandProperty FullName
        if(!$taskNvml){$taskNvml='unavailable'}
        if(-not ([System.Management.Automation.PSTypeName]'RealityTooling.ManagedProcess').Type){Add-Type -Path (Join-Path $PSScriptRoot 'ManagedProcess.cs')}
        $taskCollector=[RealityTooling.ManagedProcess]::Start($taskPython,
            ('"{0}" capture --output "{1}" --nvml "{2}" --interval-ms 200 --timeout 600' -f (Join-Path $PSScriptRoot 'render-telemetry.py'),$taskEvidence,$taskNvml),
            (Join-Path $taskEvidence 'collector-stdout.log'),(Join-Path $taskEvidence 'collector-stderr.log'))
        $taskResult.hardware=$true
    }
    $taskResult.renderFollowup=[bool]$RenderFollowup
    $taskResult.workAllocation=[bool]$WorkAllocation
    $taskResult.command = @($Gradle) + $taskArgs
    Write-Output "Evidence: $taskEvidence"
    Push-Location $taskRoot
    try {
        & $Gradle @taskArgs *> (Join-Path $taskEvidence 'gradle.log')
        $taskResult.exitCode = $LASTEXITCODE
    } finally { Pop-Location }
    if ($taskResult.exitCode -ne 0) { throw "Gradle exited $($taskResult.exitCode)" }
    if($Hardware){
        $telemetry=Get-Content -LiteralPath (Join-Path $taskEvidence 'telemetry-status.json') -Raw | ConvertFrom-Json
        if(!$telemetry.passed){throw 'In-game telemetry failed'}
        & (Join-Path $JavaHome 'bin/java.exe') (Join-Path $PSScriptRoot 'RenderJfrSummary.java') $taskEvidence *> (Join-Path $taskEvidence 'jfr-summary.log')
        if($LASTEXITCODE -ne 0){throw 'JFR summary failed'}
    }
    if($Metrics -and $Mode -in @('window','iris-window','iris-shaders')) {
        $stageFile=Join-Path $fixture 'peek-stages.json'
        if((Get-Item -LiteralPath $stageFile).LastWriteTimeUtc -lt $taskStartedUtc){throw 'Stale stage metrics'}
        Copy-Item -LiteralPath $stageFile -Destination $taskEvidence
        Copy-Item -LiteralPath (Join-Path $fixture 'peek-gpu.json') -Destination $taskEvidence
        if(!(Select-String -LiteralPath (Join-Path $fixture 'logs/latest.log') -SimpleMatch 'SODIUM_PEEK_METRICS_PASS' -Quiet)){throw 'Stage metrics did not execute'}
    }
    if ($Mode -eq 'unit') {
        $xmlFile = Join-Path $taskModule 'build\test-results\test\TEST-com.reality.neoforge.compat.sodium.SodiumPeekGateTest.xml'
        Copy-Item -LiteralPath $xmlFile -Destination (Join-Path $taskEvidence 'tests.xml')
        [xml]$xml = Get-Content -LiteralPath $xmlFile -Raw
        if ($xml.testsuite.tests -ne 8 -or $xml.testsuite.failures -ne 0 -or $xml.testsuite.errors -ne 0 -or $xml.testsuite.skipped -ne 0) { throw 'Unit tests did not all execute successfully' }
        $taskResult.tests = 8
    }
    if ($Mode -in @('regression','network','full')) {
        $xmlFiles = @(Get-ChildItem -LiteralPath (Join-Path $taskModule 'build\test-results\test') -Filter 'TEST-*.xml')
        if($Mode -in @('network','full')){$xmlFiles += @(Get-ChildItem -LiteralPath (Join-Path $taskRoot 'common/build/test-results/test') -Filter 'TEST-*.xml')}
        if($Mode -eq 'full'){
            foreach($module in @('core','script-worker')){$xmlFiles += @(Get-ChildItem -LiteralPath (Join-Path $taskRoot "$module/build/test-results/test") -Filter 'TEST-*.xml')}
        }
        $counts = [ordered]@{ tests=0; failures=0; errors=0; skipped=0; suites=$xmlFiles.Count }
        New-Item -ItemType Directory -Path (Join-Path $taskEvidence 'xml') | Out-Null
        foreach ($file in $xmlFiles) {
            if ($file.LastWriteTimeUtc -lt $taskStartedUtc) { throw "Stale test result: $($file.Name)" }
            Copy-Item -LiteralPath $file.FullName -Destination (Join-Path $taskEvidence 'xml')
            [xml]$suite = Get-Content -LiteralPath $file.FullName -Raw
            foreach ($key in @('tests','failures','errors','skipped')) { $counts[$key] += [int]$suite.testsuite.$key }
        }
        $taskResult.counts = $counts
        if ($counts.tests -le 0 -or $counts.failures -or $counts.errors) { throw 'Rendering regression did not pass' }
    }
    if ($Mode -eq 'full') {
        $uiReport=Join-Path $taskRoot 'build/editor-tests/summary.json'
        if((Get-Item -LiteralPath $uiReport).LastWriteTimeUtc -lt $taskStartedUtc){throw 'Stale editor results'}
        Copy-Item -LiteralPath $uiReport -Destination (Join-Path $taskEvidence 'editor-tests.json')
        & (Join-Path $PSScriptRoot 'verify-closeout-release.ps1') *> (Join-Path $taskEvidence 'release-check.log')
        if(!$?){throw 'Release content check failed'}
        $jar=Join-Path $taskModule 'build/libs/neoforge-1.21.1-0.1.0.jar'
        $taskResult.jarSha256=(Get-FileHash -LiteralPath $jar).Hash
        Copy-Item -LiteralPath $jar -Destination (Join-Path $taskEvidence 'reality-framework-neoforge-1.21.1-0.1.0-render-network-20261023.jar')
    }
    if($Mode -eq 'refresh'){
        $log=Join-Path $fixture 'logs/latest.log'
        $content=Get-Content -LiteralPath $log -Raw
        if((Get-Item -LiteralPath $log).LastWriteTimeUtc -lt $taskStartedUtc -or $content -notmatch 'SODIUM_REFRESH_PASS' -or $content -match 'SODIUM_REFRESH_FAIL'){throw 'Sodium main-world refresh comparison failed'}
        Copy-Item -LiteralPath (Join-Path $fixture 'sodium-refresh.json') -Destination $taskEvidence
        Copy-Item -LiteralPath (Join-Path $fixture 'screenshots/sodium-refresh.png') -Destination $taskEvidence
    }
    if($Mode -eq 'complex'){
        $log=Join-Path $fixture 'logs/latest.log';$content=Get-Content -LiteralPath $log -Raw
        if((Get-Item -LiteralPath $log).LastWriteTimeUtc -lt $taskStartedUtc -or $content -notmatch 'SODIUM_COMPLEX_MATRIX_PASS' -or $content -notmatch 'SODIUM_COMPLEX_DATA_PASS' -or $content -match 'SODIUM_PEEK_WINDOW_FAIL'){throw 'Complex native matrix failed'}
        Copy-Item -LiteralPath (Join-Path $fixture 'screenshots') -Destination $taskEvidence -Recurse
    }
    if($Mode -eq 'pressure'){
        $content=Get-Content -LiteralPath (Join-Path $fixture 'logs/latest.log') -Raw
        if($content -notmatch 'BUILDING_PRESSURE_HOST_PASS' -or $content -notmatch 'BUILDING_PRESSURE_DISTINCT_VIEWS_PASS' -or $content -match 'BUILDING_PRESSURE_FAIL'){throw 'Building pressure host failed'}
        $guests=@(Get-ChildItem -LiteralPath $fixture -Directory -Filter 'run-building-pressure-guest-*' | Where-Object {$_.CreationTimeUtc -ge $taskStartedUtc})
        if($guests.Count -ne 1){throw 'Expected fresh pressure guest'}
        $guestLog=Join-Path $guests[0].FullName 'logs/latest.log';$guestContent=Get-Content -LiteralPath $guestLog -Raw
        if($guestContent -notmatch 'BUILDING_PRESSURE_GUEST_PASS' -or $guestContent -notmatch 'BUILDING_PRESSURE_DISTINCT_VIEWS_PASS' -or $guestContent -match 'BUILDING_PRESSURE_FAIL'){throw 'Building pressure guest failed'}
        Copy-Item -LiteralPath $guestLog -Destination (Join-Path $taskEvidence 'guest.log')
        Copy-Item -LiteralPath (Join-Path $guests[0].FullName 'screenshots') -Destination (Join-Path $taskEvidence 'guest-screenshots') -Recurse
        $screenOut=New-Item -ItemType Directory -Path (Join-Path $taskEvidence 'screenshots')
        Get-ChildItem -LiteralPath (Join-Path $fixture 'screenshots') -Filter 'building-pressure-*.png' | Where-Object {$_.LastWriteTimeUtc -ge $taskStartedUtc} | Copy-Item -Destination $screenOut
    }
    if($Mode -in @('assets','multi')) {
        $log=Join-Path $fixture 'logs/latest.log'
        if((Get-Item -LiteralPath $log).LastWriteTimeUtc -lt $taskStartedUtc){throw 'Stale completion log'}
        Copy-Item -LiteralPath $log -Destination (Join-Path $taskEvidence 'client.log')
        $content=Get-Content -LiteralPath $log -Raw
        $markers=if($Mode -eq 'assets'){@('PEEK_VISUAL_ASSETS_PASS','PEEK_NATIVE_OUTLINE_PASS')}else{@('TWO_REAL_CLIENT_VIEWS_PASS','TWO_REAL_CLIENT_PEEK_PASS','EXTERNAL_SCALE_PASS','P4_SECOND_CLIENT_ASSETS_PASS')}
        foreach($marker in $markers){if($content -notmatch $marker){throw "Missing integration marker $marker"}}
        if($content -match 'AssertionError|Optional Sodium peek backend stopped'){throw 'Completion integration failed'}
        if(Test-Path -LiteralPath (Join-Path $fixture 'screenshots')){Copy-Item -LiteralPath (Join-Path $fixture 'screenshots') -Destination $taskEvidence -Recurse}
        if($Mode -eq 'multi') {
            $guests=@(Get-ChildItem -LiteralPath $fixture -Directory -Filter 'run-scale-guest-*' | Where-Object {$_.CreationTimeUtc -ge $taskStartedUtc})
            if($guests.Count -ne 1){throw 'Expected one fresh isolated guest'}
            $guestLog=Join-Path $guests[0].FullName 'logs/latest.log'
            $guestContent=Get-Content -LiteralPath $guestLog -Raw
            if($guestContent -notmatch 'SCALE_GUEST_PASS' -or $guestContent -notmatch 'SCALE_GUEST_ASSETS_PASS'){throw 'Guest did not complete'}
            Copy-Item -LiteralPath $guestLog -Destination (Join-Path $taskEvidence 'guest.log')
            Copy-Item -LiteralPath (Join-Path $guests[0].FullName 'screenshots') -Destination (Join-Path $taskEvidence 'guest-screenshots') -Recurse
        }
    }
    if($Mode -in @('published','mainworld','protocol')) {
        $log=Join-Path $fixture 'logs/latest.log'
        if((Get-Item -LiteralPath $log).LastWriteTimeUtc -lt $taskStartedUtc){throw 'Stale integration log'}
        Copy-Item -LiteralPath $log -Destination (Join-Path $taskEvidence 'client.log')
        $content=Get-Content -LiteralPath $log -Raw
        $marker=switch($Mode){'published'{'PUBLISHED_PEEK_BODY_CLIENT_PASS'}'mainworld'{'BUILDING_CACHE_CLIENT_PASS'}'protocol'{'BUILDING_CACHE_PROTOCOL_PASS'}}
        if($content -notmatch $marker -or $content -match 'BUILDING_CACHE_CLIENT_FAIL|AssertionError'){throw "Integration marker failed: $Mode"}
        if($Mode -eq 'protocol' -and $content -notmatch 'PEEK_SUBSCRIPTION_ADMISSION_PASS'){throw 'Missing subscription admission test'}
        if($Mode -eq 'mainworld' -and $content -notmatch 'SODIUM_MAINWORLD_DEFAULT_PASS explicit_enable_properties=false mesh_checks=16'){throw 'Main-world default Sodium path was not exercised'}
    }
    if ($Mode -eq 'client') {
        $log = Join-Path $taskModule 'run-sodium-peek-smoke\logs\latest.log'
        if ((Get-Item -LiteralPath $log).LastWriteTimeUtc -lt $taskStartedUtc) { throw 'Client log predates this run' }
        Copy-Item -LiteralPath $log -Destination (Join-Path $taskEvidence 'client.log')
        $content = Get-Content -LiteralPath $log -Raw
        if ($content -match 'SODIUM_PEEK_ISOLATION_FAIL' -or $content -notmatch 'SODIUM_PEEK_ISOLATION_PASS' -or $content -notmatch 'SODIUM_PEEK_GPU_PASS') { throw 'Client exited without successful isolation and GPU markers' }
        foreach ($image in @('stone','diamond','glass','water')) {
            Copy-Item -LiteralPath (Join-Path $taskModule "run-sodium-peek-smoke\screenshots\sodium-peek-$image.png") -Destination $taskEvidence
        }
    }
    if ($Mode -eq 'window') {
        $log = Join-Path $taskModule 'run-sodium-peek-smoke\logs\latest.log'
        if ((Get-Item -LiteralPath $log).LastWriteTimeUtc -lt $taskStartedUtc) { throw 'Client log predates this run' }
        Copy-Item -LiteralPath $log -Destination (Join-Path $taskEvidence 'client.log')
        $content = Get-Content -LiteralPath $log -Raw
        if ($content -match 'SODIUM_PEEK_WINDOW_FAIL|Optional Sodium peek backend stopped' -or $content -notmatch 'SODIUM_PEEK_WINDOW_PASS' -or $content -notmatch 'SODIUM_PEEK_COMPLEX_PASS samples=12') { throw 'Formal window/complex-block test did not pass' }
        foreach ($label in @('native','legacy-fallback','reopened','moved','warmed','rejoined','complex-4','complex-6','complex-8')) {
            $image = Join-Path $taskModule "run-sodium-peek-smoke\screenshots\sodium-window-$label.png"
            if ((Get-Item -LiteralPath $image).LastWriteTimeUtc -lt $taskStartedUtc) { throw 'Stale window screenshot' }
            Copy-Item -LiteralPath $image -Destination $taskEvidence
        }
    }
    if($Mode -in @('iris-window','iris-shaders')) {
        $log=Join-Path $fixture 'logs\latest.log'
        if((Get-Item -LiteralPath $log).LastWriteTimeUtc -lt $taskStartedUtc){throw 'Iris log predates this run'}
        Copy-Item -LiteralPath $log -Destination (Join-Path $taskEvidence 'client.log')
        $content=Get-Content -LiteralPath $log -Raw
        if($content -match 'SODIUM_PEEK_WINDOW_FAIL|Optional Sodium peek backend stopped' -or $content -notmatch 'SODIUM_PEEK_IRIS_PASS'){throw 'Iris fallback did not pass'}
        foreach($label in @('iris-legacy','iris-moved','iris-reloaded')) {
            $image=Join-Path $fixture "screenshots\sodium-window-$label.png"
            if((Get-Item -LiteralPath $image).LastWriteTimeUtc -lt $taskStartedUtc){throw 'Stale Iris screenshot'}
            Copy-Item -LiteralPath $image -Destination $taskEvidence
        }
    }
    if($Mode -eq 'compare') {
        $log=Join-Path $fixture 'logs\latest.log'
        if((Get-Item -LiteralPath $log).LastWriteTimeUtc -lt $taskStartedUtc){throw 'Comparison log predates run'}
        $content=Get-Content -LiteralPath $log -Raw
        if($content -match 'SODIUM_PEEK_COMPARE_FAIL|Optional Sodium peek backend stopped' -or $content -notmatch 'SODIUM_PEEK_COMPARE_PASS'){throw 'Backend comparison did not complete'}
        $comparisonFiles=@('peek-comparison.json','peek-comparison-frames.csv')
        $comparisonFiles+=if($WorkAllocation){@('peek-compare-fixed-work.png','peek-compare-auto-work.png')}elseif($RenderFollowup){@('peek-compare-empty-passes.png','peek-compare-skip-empty.png')}else{@('peek-compare-legacy.png','peek-compare-sodium.png')}
        foreach($name in $comparisonFiles) {
            $file=Join-Path $fixture $name
            if((Get-Item -LiteralPath $file).LastWriteTimeUtc -lt $taskStartedUtc){throw 'Stale comparison output'}
            Copy-Item -LiteralPath $file -Destination $taskEvidence
        }
        $rows=Get-Content -LiteralPath (Join-Path $fixture 'peek-comparison.json') -Raw | ConvertFrom-Json
        if($rows.Count -ne 32 -or @($rows | Where-Object {!$_.warmup}).Count -ne 24){throw 'Incomplete comparison phases'}
        if($WorkAllocation -and (@($rows | Where-Object {$_.backend -ne 'sodium'}).Count -gt 0 -or
            @($rows | Where-Object {$_.automaticWorkAllocation -eq $true}).Count -ne 16 -or
            @($rows | Where-Object {$_.automaticWorkAllocation -eq $false}).Count -ne 16)) {throw 'Automatic work comparison variants were not exercised'}
        $taskResult.comparisonRows=$rows.Count
    }
    if($Mode -in @('window','iris-window','iris-shaders')) {
        if($content -notmatch 'SODIUM_PEEK_DEFAULT_PASS explicit_enable_properties=false enabled=true'){throw 'Window did not exercise the default Sodium configuration'}
        if($content -notmatch 'SODIUM_PEEK_ESTIMATION_PASS'){throw 'Native task estimation was not exercised'}
    }
    if($Mode -in @('window','complex') -and $content -notmatch 'PEEK_CAPTURE_FOLLOWUP_PASS comparisons=16 full_snapshots=12 fallback_pairs=4 checked_cells=96000'){
        throw 'Capture equivalence checks did not complete with the expected workload'
    }
    $taskResult.sourceUnchanged = (($taskResult.sourceHashes | ConvertTo-Json -Compress) -ceq ((Source-Hashes) | ConvertTo-Json -Compress))
    if (!$taskResult.sourceUnchanged) { throw 'Source inputs changed during this run' }
    $taskResult.status = 'passed'
} catch {
    $taskResult.status = 'failed'; $taskResult.error = $_.Exception.Message
    throw
} finally {
    if($taskCollector){
        New-Item -ItemType File -Path (Join-Path $taskEvidence 'stop-collector') -Force | Out-Null
        try {
            if(!$taskCollector.WaitForExit(10000)){$taskCollector.Kill();$taskCollector.WaitForExit(3000) | Out-Null}
            $taskResult.collectorExit=$taskCollector.Process.ExitCode
            if($taskResult.collectorExit -ne 0 -or $taskCollector.DrainTimedOut -or $taskCollector.StreamException){
                $taskResult.status='failed';$taskResult.collectorError='Hardware collector failed'
                if(!$taskResult.error){$taskResult.error=$taskResult.collectorError}
            }
        } finally {$taskCollector.Dispose()}
    }
    if ($Mode -in @('client','window','iris-window','iris-shaders','assets','multi','refresh','complex','pressure','compare','published','mainworld','protocol') -and $fixture) {
        $log = Join-Path $fixture 'logs\latest.log'
        if ((Test-Path -LiteralPath $log) -and (Get-Item -LiteralPath $log).LastWriteTimeUtc -ge $taskStartedUtc) {
            Copy-Item -LiteralPath $log -Destination (Join-Path $taskEvidence 'client.log')
        }
    }
    $taskResult.finishedUtc = [DateTime]::UtcNow.ToString('o')
    $taskResult | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $taskEvidence 'run.json') -Encoding utf8
    Write-Output "Result: $($taskResult.status); $taskEvidence"
    $env:JAVA_HOME = $taskPriorJavaHome
}
if($taskResult.status -ne 'passed'){throw "Verification failed: $($taskResult.error)"}
