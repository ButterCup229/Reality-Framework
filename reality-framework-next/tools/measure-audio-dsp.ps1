param(
    [Parameter(Mandatory=$true)][string]$OutputDirectory,
    [ValidateRange(1,128)][int]$Streams = 9,
    [ValidateRange(3,20)][int]$Rounds = 7,
    [ValidatePattern('^[a-z_]+$')][string]$Scenario = 'all'
)
$ErrorActionPreference = 'Stop'
$projectPath = Split-Path $PSScriptRoot -Parent
$outputPath = [IO.Path]::GetFullPath($OutputDirectory)
New-Item -ItemType Directory -Path $outputPath -Force | Out-Null
if(Test-Path -LiteralPath (Join-Path $outputPath 'result.json')) { throw 'Use a new result directory; historical measurements are not overwritten.' }
$javaPath = Join-Path $env:JAVA_HOME 'bin/java.exe'
$javacPath = Join-Path $env:JAVA_HOME 'bin/javac.exe'
$classPath = (Join-Path $projectPath 'core/build/classes/java/main') + ';' + (Join-Path $projectPath 'common/build/classes/java/main')
$probePath = Join-Path $PSScriptRoot 'probes/AudioDspProbe.java'
Copy-Item -LiteralPath $probePath -Destination (Join-Path $outputPath 'AudioDspProbe.java')
& $javacPath -encoding UTF-8 -cp $classPath -d $outputPath $probePath
if($LASTEXITCODE -ne 0) { throw 'Compile failed; run the project build first.' }
$resultPath=Join-Path $outputPath 'result.json'
& $javaPath -cp ($outputPath+';'+$classPath) AudioDspProbe $Streams $Rounds $Scenario > $resultPath
if($LASTEXITCODE -ne 0) { throw 'Probe failed; retain output for diagnosis.' }
$parsed=Get-Content -LiteralPath $resultPath -Raw | ConvertFrom-Json
$classFiles=@(Get-ChildItem (Join-Path $projectPath 'core/build/classes/java/main/com/reality/core/creator/media') -Filter 'AudioEffect*.class') + @(Get-ChildItem (Join-Path $projectPath 'common/build/classes/java/main/com/reality/common/creator/media') -Filter 'Audio*.class') + @(Get-ChildItem (Join-Path $projectPath 'common/build/classes/java/main/com/reality/common/creator/media/dsp') -Filter '*.class')
[ordered]@{time=(Get-Date).ToString('o');streams=$Streams;rounds=$Rounds;java=(& $javaPath -version 2>&1 | Out-String).Trim();probe=(Get-FileHash -LiteralPath $probePath -Algorithm SHA256).Hash;classes=@($classFiles | ForEach-Object { @{path=$_.FullName;sha256=(Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash} });scope='Single-thread sequential PCM groups including output consumption; excludes devices, encoding, network, world, GPU, OS scheduling guarantees.'} | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $outputPath 'run.json') -Encoding utf8
$parsed.results | Select-Object case,groupMedianMs,groupP95Ms,groupMaxMs | Format-Table
