param([switch]$MultiCards,[ValidateSet('TOP_DOWN','BOTTOM_UP','NEAR_FIRST','FAR_FIRST')][string]$Order='TOP_DOWN',[int]$ShipPriority=20,[string]$RunName='measured-1',[switch]$DataOnly,[switch]$SwitchOnly,[switch]$SwitchCycle,[string]$ReportGroup='outer-god-benchmark-20261110',
    [ValidateRange(0,2147483647)][int]$SendPerTick=0,[ValidateRange(-1,2147483647)][int]$ApplyPerTick=-1,[ValidateScript({$_ -ge -1})][int]$RefreshPerTick=-1,[switch]$Hardware,[switch]$ReusePreparedScene,
    [ValidateSet('default','distance-order','legacy-progress','unbudgeted','wide','parallel','inline-diff','combined','light-queue','column-order','sky-order','short-diff','legacy-diff','legacy-scheduling','scan-audit','light-batch','light-pipeline','legacy-light','legacy-light-work','legacy-sky-source','legacy-refresh-quota','workflow')][string]$Tuning='default',[switch]$Profile,[switch]$FlowTrace,
    [switch]$Motion,[ValidateSet('collision','direct')][string]$MotionMode='collision',[switch]$VisualAudit,
    [ValidateRange(640,3840)][int]$Width=1280,[ValidateRange(480,2160)][int]$Height=720)
$ErrorActionPreference='Stop'
if($MultiCards){$SwitchCycle=$true}
if($RunName -notmatch '^[a-zA-Z0-9_-]+$'){throw 'Unsafe run name'}
if($ReportGroup -notmatch '^[a-zA-Z0-9_-]+$'){throw 'Unsafe report group'}
$project=Split-Path $PSScriptRoot -Parent
$report=Join-Path (Split-Path $project -Parent) "deliverables\$ReportGroup\$RunName"
if(Test-Path -LiteralPath $report){throw "Do not overwrite a measured run: $report"}
New-Item -ItemType Directory -Path $report | Out-Null
$env:JAVA_HOME='C:\Users\13651\.jdks\temurin-21.0.11'
$clean='C:\Users\13651\.gradle\caches\neoformruntime\intermediate_results\rename_84b48e4927c6682fb162bbb547222c0b360e9454_output.jar'
if(!(Test-Path -LiteralPath $clean)){throw 'Connector requires the local named clean Minecraft 1.21.1 artifact'}
$running=@(Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe'" | Where-Object {$_.CommandLine -match 'cpw\.mods\.|net\.minecraft\.|BootstrapLauncher|LaunchTesting' -or $_.ExecutablePath -like '*\.minecraft\versions\*\runtime\*'})
if($running.Count){throw "Game already running: $($running.ProcessId -join ','); no concurrent benchmark started"}
if($ReusePreparedScene){
    if(!$SwitchCycle){throw 'Prepared restart requires the saved-card switch cycle'}
    $copyRoot=[IO.Path]::GetFullPath((Join-Path $project 'versions\neoforge-1.21.1\run-outer-god-benchmark'))
    if(!(Test-Path -LiteralPath "$copyRoot\OUTER_GOD_TEST_COPY.txt")){throw 'Unmarked benchmark copy'}
    $target=Join-Path $copyRoot 'saves\OuterGodQA\reality\data\building-scenes\6fe58b05-e42c-4e6e-8a82-5a847ed6f3dd.json'
    for($ancestor=Get-Item -LiteralPath $target;$ancestor;$ancestor=if($ancestor -is [IO.FileInfo]){$ancestor.Directory}else{$ancestor.Parent}){
        if($ancestor.Attributes -band [IO.FileAttributes]::ReparsePoint){throw "Linked copy ancestor: $($ancestor.FullName)"}
    }
    $manifest=Get-Content -LiteralPath $target -Raw | ConvertFrom-Json
    if($manifest.storageFormat -ne 4 -or $manifest.draft.config.id -ne '6fe58b05-e42c-4e6e-8a82-5a847ed6f3dd'){throw 'Prepared restart requires an existing format-4 scene'}
    Copy-Item -LiteralPath $target -Destination "$report\isolated-scene-before.json"
    @{preparedRestart=$true;source=$target;sourceSha256=(Get-FileHash -LiteralPath $target).Hash;revision=$manifest.revision;sourceReadOnly=$true} |
        ConvertTo-Json | Set-Content -LiteralPath "$report\saved-card-fixture.json" -Encoding utf8
}elseif($SwitchCycle){
    # This mode measures the user's saved base -> subspace -> base cards, not
    # the paste fixture. Restore only this marked copy's scene; source is read-only.
    $scene='6fe58b05-e42c-4e6e-8a82-5a847ed6f3dd'
    $source='G:\Games\MC\.minecraft\versions\深空孤舰\saves\deep-space-drifter\reality\data\building-scenes'
    $copyRoot=[IO.Path]::GetFullPath((Join-Path $project 'versions\neoforge-1.21.1\run-outer-god-benchmark'))
    if(!(Test-Path -LiteralPath "$copyRoot\OUTER_GOD_TEST_COPY.txt")){throw 'Unmarked benchmark copy'}
    $target=[IO.Path]::GetFullPath((Join-Path $copyRoot 'saves\OuterGodQA\reality\data\building-scenes'))
    if(!$target.StartsWith($copyRoot+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Copy path escaped benchmark root'}
    # Refuse linked ancestors: a nominal copy must never redirect writes into a live save.
    for($ancestor=Get-Item -LiteralPath $target;$ancestor;$ancestor=$ancestor.Parent){
        if($ancestor.Attributes -band [IO.FileAttributes]::ReparsePoint){throw "Linked copy ancestor: $($ancestor.FullName)"}
    }
    $sourceManifest=Join-Path $source "$scene.json"
    $sourceHash=(Get-FileHash -LiteralPath $sourceManifest).Hash
    $manifest=Get-Content -LiteralPath $sourceManifest -Raw | ConvertFrom-Json
    if($manifest.draft.config.id -ne $scene){throw 'Saved scene identity differs'}
    Copy-Item -LiteralPath "$target\$scene.json" -Destination "$report\isolated-scene-before.json"
    Copy-Item -LiteralPath $sourceManifest -Destination "$report\saved-scene-source.json"
    $refs=[Collections.Generic.HashSet[string]]::new()
    foreach($snapshot in @($manifest.draft,$manifest.published)){
        if(!$snapshot){continue}
        foreach($map in @($snapshot.original,$snapshot.base)+@($snapshot.states.PSObject.Properties | ForEach-Object Value)){
            foreach($value in $map.PSObject.Properties.Value){
                $parsed=[guid]::Empty
                if(![guid]::TryParseExact($value,'D',[ref]$parsed)){throw 'Unsafe saved slice reference'}
                [void]$refs.Add($value)
            }
        }
    }
    $sliceDir=Join-Path $target "$scene.slices"
    if((Get-Item -LiteralPath $sliceDir).Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'Linked slice directory'}
    $copied=0
    foreach($ref in $refs){
        $src=Join-Path $source "$scene.slices\$ref.json";$dst=Join-Path $sliceDir "$ref.json"
        if(Test-Path -LiteralPath $dst){
            if((Get-Item -LiteralPath $dst).Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'Linked slice file'}
            if((Get-FileHash -LiteralPath $src).Hash -ne (Get-FileHash -LiteralPath $dst).Hash){throw "Immutable slice collision: $ref"}
        }else{Copy-Item -LiteralPath $src -Destination $dst;$copied++}
    }
    if((Get-FileHash -LiteralPath $sourceManifest).Hash -ne $sourceHash){throw 'Live source changed during copy'}
    Copy-Item -LiteralPath "$report\saved-scene-source.json" -Destination "$target\$scene.json" -Force
    if((Get-FileHash -LiteralPath "$target\$scene.json").Hash -ne $sourceHash){throw 'Copied manifest hash differs'}
    $expectedInside=if($MultiCards -and $ShipPriority -gt 10){@('a8efc4ce-5fa8-460b-b6bd-93defb4d6359','13b3b4e6-eab9-482e-9d45-256151f83ace')}
      elseif($MultiCards){@('13b3b4e6-eab9-482e-9d45-256151f83ace','a8efc4ce-5fa8-460b-b6bd-93defb4d6359')}
      else{@('13b3b4e6-eab9-482e-9d45-256151f83ace')}
    @{source=$sourceManifest;sourceSha256=$sourceHash;revision=$manifest.revision;refs=$refs.Count;copiedSlices=$copied;
      referenceCardSequence=@('base','13b3b4e6-eab9-482e-9d45-256151f83ace','base');
      multiCardRuntime=[bool]$MultiCards;expectedActiveInside=@($expectedInside);sourceReadOnly=$true} |
      ConvertTo-Json | Set-Content -LiteralPath "$report\saved-card-fixture.json" -Encoding utf8
}
$sourceFiles=Get-ChildItem -LiteralPath (Join-Path $project 'versions\neoforge-1.21.1\src'),(Join-Path $project 'compat\neoforge-1.21.1\src'),(Join-Path $project 'common\src'),(Join-Path $project 'core\src'),(Join-Path $project 'build-logic') -Recurse -File | Where-Object {$_.Extension -in '.java','.gradle'}
@($sourceFiles | ForEach-Object { @{path=$_.FullName.Substring($project.Length+1);sha256=(Get-FileHash -LiteralPath $_.FullName).Hash} }) | ConvertTo-Json | Set-Content -LiteralPath "$report\source-manifest.json" -Encoding utf8
Copy-Item -LiteralPath (Join-Path $project 'versions\neoforge-1.21.1\src\main\java\com\reality\neoforge\creator\building\OuterGodBenchmarkSmoke.java') -Destination $report
$runtimeRoot=Join-Path $project 'versions\neoforge-1.21.1\run-outer-god-benchmark'
# Bind installed dependencies as well as source; a removed patcher must not be
# silently counted as a code optimization in a later before/after comparison.
@(Get-ChildItem -LiteralPath (Join-Path $runtimeRoot 'mods') -Filter '*.jar' -File | ForEach-Object {
    @{name=$_.Name;bytes=$_.Length;sha256=(Get-FileHash -LiteralPath $_.FullName).Hash}
}) | ConvertTo-Json | Set-Content -LiteralPath "$report\runtime-mods.json" -Encoding utf8
$argsList=@(':versions:neoforge-1.21.1:runOuterGodBenchmark','-PouterGodBenchmark',"-PouterGodReport=$report","-PaxiomCleanJar=$clean",'--offline','--console=plain')
$argsList+="-PouterGodSendPerTick=$SendPerTick";$argsList+="-PouterGodApplyPerTick=$ApplyPerTick"
$argsList+="-PouterGodRefreshPerTick=$RefreshPerTick"
$argsList+="-PouterGodTuning=$Tuning"
$argsList+="-PouterGodWidth=$Width";$argsList+="-PouterGodHeight=$Height"
if($Motion){$argsList+='-PouterGodMotion'}
$argsList+="-PouterGodMotionMode=$MotionMode"
if($VisualAudit){$argsList+='-PouterGodVisualAudit'}
if($FlowTrace){$Profile=$true;$argsList+='-PbuildingFlowTrace'}
if($Profile){
    # The VM's early JFR option parser misdecodes non-ASCII absolute paths on this Windows JDK.
    # Use an ASCII filename in the already-marked isolated game directory, then archive it after exit.
    $jfrName="rf-profile-$ReportGroup-$RunName.jfr"
    $jfrPath=Join-Path $project "versions\neoforge-1.21.1\run-outer-god-benchmark\$jfrName"
    if(Test-Path -LiteralPath $jfrPath){throw 'Do not overwrite an existing JFR recording'}
    $argsList+="-PouterGodJfr=$jfrName"
}
if($DataOnly){$argsList+='-PouterGodDataOnly'}
if($SwitchOnly){$argsList+='-PouterGodSwitchOnly'}
if($SwitchCycle){$argsList+='-PouterGodSwitchCycle'}
if($MultiCards){$argsList+='-PouterGodMultiCards';$argsList+="-PouterGodOrder=$Order";$argsList+="-PouterGodShipPriority=$ShipPriority"}
$collector=$null;$collectorExit=$null
if($Hardware){
    $python=Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\dependencies\python\python.exe'
    if(!(Test-Path -LiteralPath $python)){throw 'Missing existing telemetry Python runtime'}
    $nvml=Get-ChildItem -LiteralPath 'C:\Windows\System32\DriverStore\FileRepository' -Filter nvml.dll -Recurse -File -ErrorAction SilentlyContinue|Sort-Object LastWriteTime -Descending|Select-Object -First 1 -ExpandProperty FullName
    if(!$nvml){$nvml='unavailable'}
    @{cpu=@(Get-CimInstance Win32_Processor|Select-Object Name,NumberOfCores,NumberOfLogicalProcessors,MaxClockSpeed);gpu=@(Get-CimInstance Win32_VideoController|Select-Object Name,DriverVersion);machine=(Get-CimInstance Win32_ComputerSystem|Select-Object TotalPhysicalMemory);sampleMillis=200;nvml=$nvml}|ConvertTo-Json -Depth 5|Set-Content -LiteralPath "$report\machine.json" -Encoding utf8
    if(-not ([System.Management.Automation.PSTypeName]'RealityTooling.ManagedProcess').Type){Add-Type -Path (Join-Path $PSScriptRoot 'ManagedProcess.cs')}
    & $python (Join-Path $PSScriptRoot 'render-telemetry.py') selftest
    if($LASTEXITCODE -ne 0){throw 'Telemetry selftest failed'}
    $argsList+="-PrenderTelemetryDir=$report"
}
@{arguments=$argsList;started=(Get-Date).ToString('o');cleanJarSha256=(Get-FileHash -LiteralPath $clean).Hash} | ConvertTo-Json | Set-Content -LiteralPath "$report\command.json" -Encoding utf8
Push-Location $project
try {
    if($Hardware){$collector=[RealityTooling.ManagedProcess]::Start($python,('"{0}" capture --output "{1}" --nvml "{2}" --interval-ms 200 --timeout 1200' -f (Join-Path $PSScriptRoot 'render-telemetry.py'),$report,$nvml),"$report\collector-stdout.log","$report\collector-stderr.log")}
    & .\gradlew.bat @argsList *> "$report\gradle.log"; $code=$LASTEXITCODE
} finally {
    Pop-Location
    if($collector){
        New-Item -ItemType File -Path "$report\stop-collector" -Force|Out-Null
        try{if(!$collector.WaitForExit(10000)){throw 'Collector did not finish'};$collectorExit=$collector.Process.ExitCode;if($collector.DrainTimedOut -or $collector.StreamException){throw 'Collector output incomplete'}}finally{$collector.Dispose()}
    }
}
$passed=$code -eq 0 -and [bool](Select-String -LiteralPath "$report\gradle.log" -SimpleMatch 'OUTER_GOD_PASS') -and !(Select-String -LiteralPath "$report\gradle.log" -SimpleMatch 'OUTER_GOD_FAIL')
if($Profile -and (Test-Path -LiteralPath $jfrPath)){Move-Item -LiteralPath $jfrPath -Destination (Join-Path $report 'profile.jfr')}
@{exitCode=$code;passed=$passed;collectorExit=$collectorExit;finished=(Get-Date).ToString('o')} | ConvertTo-Json | Set-Content -LiteralPath "$report\exit.json" -Encoding utf8
if($Hardware -and $passed){
    if($collectorExit -ne 0){throw 'Hardware collector failed'}
    & $python (Join-Path $PSScriptRoot 'render-telemetry.py') outer-report --output $report
    if($LASTEXITCODE -ne 0){throw 'Outer God hardware report failed'}
}
Get-Content -LiteralPath "$report\gradle.log" -Tail 25
if(!$passed){exit 1}
