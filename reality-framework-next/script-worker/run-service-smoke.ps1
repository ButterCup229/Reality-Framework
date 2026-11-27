param()
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
Push-Location $projectRoot
try {
    & "$PSScriptRoot/prepare-dependencies.ps1" -Offline
    $output=Join-Path $PSScriptRoot ('build/service-smoke/'+[guid]::NewGuid().ToString('N'))
    $runtime=Join-Path $output 'runtime'
    New-Item -ItemType Directory -Path (Join-Path $runtime 'lib') -Force | Out-Null
    $lock=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'dependencies.lock.json') -Raw | ConvertFrom-Json
    $guestJars=@($lock.entries | Where-Object { $_.scope -eq 'guest' -and $_.kind -eq 'jar' } | ForEach-Object { Join-Path $PSScriptRoot $_.file })
    foreach($dependency in $guestJars){Copy-Item -LiteralPath $dependency -Destination (Join-Path $runtime 'lib') -Force}
    $rhino=Join-Path $PSScriptRoot ($lock.entries | Where-Object { $_.scope -eq 'external' -and $_.coordinate -like '*:rhino:*' }).file
    $workerSources=@(Get-ChildItem (Join-Path $PSScriptRoot 'src/main/java') -Filter '*.java' -File -Recurse | Select-Object -ExpandProperty FullName)
    & javac -encoding UTF-8 -cp ((@($guestJars)+$rhino) -join ';') -d (Join-Path $output 'worker') $workerSources
    if($LASTEXITCODE -ne 0){throw 'Worker compile failed'}
    & jar --create --file (Join-Path $runtime 'lib/reality-script-worker.jar') -C (Join-Path $output 'worker') .
    if($LASTEXITCODE -ne 0){throw 'Worker jar failed'}
    $hostCp=(Join-Path $PSScriptRoot 'dependencies/guest/com.google.code.gson-gson-2.10.1.jar')+';'+(Join-Path $PSScriptRoot 'dependencies/host/jna-5.14.0.jar')
    $commonClasses=Join-Path $output 'common'
    $commonSources=@(Get-ChildItem (Join-Path $projectRoot 'common/src/main/java/com/reality/common/script/javascript') -Filter '*.java' -File -Recurse | Select-Object -ExpandProperty FullName)
    & javac -encoding UTF-8 -cp $hostCp -d $commonClasses $commonSources
    if($LASTEXITCODE -ne 0){throw 'Common service compile failed'}
    $smokeClasses=Join-Path $output 'smoke'
    $smokeSources=@(Get-ChildItem (Join-Path $PSScriptRoot 'src/smoke/java') -Filter '*.java' -File -Recurse | Select-Object -ExpandProperty FullName)
    & javac -encoding UTF-8 -cp ($commonClasses+';'+$hostCp) -d $smokeClasses $smokeSources
    if($LASTEXITCODE -ne 0){throw 'Smoke compile failed'}
    $smokeCp=$commonClasses+';'+$smokeClasses+';'+$hostCp
    & java '-Dfile.encoding=UTF-8' -cp $smokeCp com.reality.scriptworker.smoke.ProductionServiceSmoke $runtime $rhino
    if($LASTEXITCODE -ne 0){throw 'Production service smoke failed'}
} finally {Pop-Location}
