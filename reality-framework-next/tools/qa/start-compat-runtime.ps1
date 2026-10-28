param(
    [ValidateSet('2.6.5','2.4.1','none')][string]$Ysm='2.6.5',
    [switch]$Baseline,
    [switch]$SkinPreview,
    [switch]$VoiceRules
)
$ErrorActionPreference='Stop'
$project=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$workspace=Split-Path $project
$oldQa=Join-Path $workspace 'qa-entity-20260920'
$sourceArgs=Join-Path $oldQa 'Player1-args.txt'
$release=Join-Path $project 'versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar'
$reference=Join-Path $project '.compat-reference'
$qa=Join-Path $project ('.compat-runs/runtime-'+$Ysm+'-'+[guid]::NewGuid().ToString('N'))
$game=Join-Path $qa 'run-compat-smoke'
$mods=Join-Path $game 'mods'
$encoding=[Text.Encoding]::GetEncoding([Globalization.CultureInfo]::CurrentCulture.TextInfo.ANSICodePage)
$arguments=[IO.File]::ReadAllLines($sourceArgs,$encoding)
$tokenIndex=[Array]::IndexOf($arguments,'"--accessToken"')
if($tokenIndex -lt 0 -or $arguments[$tokenIndex+1] -ne '"0"'){throw 'Only the established offline QA identity is allowed.'}
foreach($required in @($release,(Join-Path $oldQa 'runtime/libraries'))){if(!(Test-Path -LiteralPath $required)){throw "Missing QA input: $required"}}
New-Item -ItemType Directory -Path $mods,(Join-Path $game 'natives'),(Join-Path $game 'saves/CompatQA') -Force | Out-Null
Copy-Item -LiteralPath (Join-Path $oldQa 'Player1/natives') -Destination (Join-Path $qa 'native-reference') -Recurse
Get-ChildItem -LiteralPath (Join-Path $qa 'native-reference') -File | Copy-Item -Destination (Join-Path $game 'natives')
Copy-Item -LiteralPath (Join-Path $project 'versions/neoforge-1.21.1/run-compat-smoke/saves/CompatQA/level.dat') -Destination (Join-Path $game 'saves/CompatQA/level.dat')

# Test-only copy: retain the real release layout, add the gated harness. Never distribute this JAR.
$qaJar=Join-Path $mods 'reality-compat-qa-only.jar'
Copy-Item -LiteralPath $release -Destination $qaJar
Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive=[IO.Compression.ZipFile]::Open($qaJar,[IO.Compression.ZipArchiveMode]::Update)
try{
    $classRoot=Join-Path $project 'versions/neoforge-1.21.1/build/classes/java/main'
    foreach($file in Get-ChildItem -LiteralPath (Join-Path $classRoot 'com/reality/neoforge/compat') -Filter 'CompatClientSmoke*.class'){
        $entry='com/reality/neoforge/compat/'+$file.Name
        if($archive.GetEntry($entry)){throw 'Release unexpectedly contains the QA harness.'}
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,$file.FullName,$entry) | Out-Null
    }
}finally{$archive.Dispose()}
if($SkinPreview -or $VoiceRules){
    $archive=[IO.Compression.ZipFile]::Open($qaJar,[IO.Compression.ZipArchiveMode]::Update)
    try{
        $extraHarness=if($SkinPreview){'com/reality/neoforge/client/editor/EditorSkinPreviewClientSmoke.class'}else{'com/reality/neoforge/compat/voice/VoiceClientSmoke.class'}
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,(Join-Path $classRoot $extraHarness),$extraHarness) | Out-Null
    }finally{$archive.Dispose()}
}
New-Item -ItemType Directory -Path (Join-Path $game 'config/voicechat') -Force | Out-Null
# Keep all isolated validation deafened/muted. Do not use or record live microphone input.
[IO.File]::WriteAllLines((Join-Path $game 'config/voicechat/voicechat-client.properties'),@('config_version=1','disabled=true','muted=true','mute_on_join=true','microphone_gain=0.0','onboarding_finished=true'),[Text.Encoding]::UTF8)
Copy-Item -LiteralPath (Join-Path $reference 'Jade-1.21.1-NeoForge-15.10.6.jar'),(Join-Path $reference 'voicechat-neoforge-1.21.1-2.6.22.jar') -Destination $mods
$gecko=Get-ChildItem -LiteralPath (Join-Path $env:USERPROFILE '.gradle/caches/modules-2/files-2.1/maven.modrinth/geckolib/Grwn5rUB') -Filter '*.jar' -Recurse | Select-Object -First 1
if(!$gecko){throw 'Missing pinned GeckoLib release dependency.'}
Copy-Item -LiteralPath $gecko.FullName -Destination $mods
if($Ysm -ne 'none'){
    $ysmFile=if($Ysm -eq '2.4.1'){'yesstevemodel-neoforge-1.21-2.4.1-release.jar'}else{'ysm-2.6.5-neoforge+mc1.21.1-release.jar'}
    Copy-Item -LiteralPath (Join-Path $reference $ysmFile) -Destination $mods
}
if($Ysm -ne 'none'){
    foreach($model in @(
        @{Zip='D:/Codex/动画/DrDaryl_TheYhh/达里尔_YSM安装包.zip';Id='dr_daryl_theyhh';Prefix=''},
        @{Zip='D:/Codex/动画/AuntSu_TheBCC/丰收母巢_二阶段_YSM安装包_v1.0.zip';Id='aunt_su_thebcc';Prefix='aunt_su_thebcc/'}
    )){
        $destination=[IO.Path]::GetFullPath((Join-Path $game ('config/yes_steve_model/custom/'+$model.Id)))
        New-Item -ItemType Directory -Path $destination -Force | Out-Null
        $zip=[IO.Compression.ZipFile]::OpenRead($model.Zip)
        try{foreach($entry in $zip.Entries){
            if(!$entry.FullName.StartsWith($model.Prefix,[StringComparison]::Ordinal)){continue}
            $relative=$entry.FullName.Substring($model.Prefix.Length)
            if(!$relative -or $relative.EndsWith('/')){continue}
            $target=[IO.Path]::GetFullPath((Join-Path $destination $relative))
            if(!$target.StartsWith($destination+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)){throw 'Unsafe ZIP path'}
            New-Item -ItemType Directory -Path (Split-Path $target) -Force | Out-Null
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$target,$false)
        }}finally{$zip.Dispose()}
    }
}

# Reuse only known offline libraries. All state, natives, logs and worlds go to the new directory.
$oldGame=($oldQa+'/Player1').Replace('\','/')
$gameFlag=[Array]::IndexOf($arguments,'"--gameDir"')
$originalGame=$arguments[$gameFlag+1].Trim('"')
$newGame=$game.Replace('\','/')
$arguments=@($arguments | ForEach-Object {$_.Replace($originalGame,$newGame)})
$arguments[$gameFlag+1]='"'+$newGame+'"'
$nameFlag=[Array]::IndexOf($arguments,'"--username"');$arguments[$nameFlag+1]='"CompatQA"'
$extra=@('"-Dreality.compatSmoke=true"')
if($SkinPreview){$extra+='"-Dreality.skinPreviewSmoke=true"'}
if($VoiceRules){$extra+='"-Dreality.voiceSmoke=true"'}
if($Baseline){$extra+='"-Dreality.compatSmokeBaseline=true"'}
if($Ysm -eq 'none'){$extra+='"-Dreality.compatNoYsm=true"'}
if($Ysm -eq '2.6.5'){$extra+='"-Dreality.compatUserModels=true"'}
$argsFile=Join-Path $qa 'offline-args.txt'
[IO.File]::WriteAllLines($argsFile,@($extra)+$arguments,$encoding)
$process=Start-Process -FilePath 'G:/Games/MC/JAVA/JAVA21/bin/java.exe' -ArgumentList ('@"'+$argsFile+'"') -WorkingDirectory $game -WindowStyle Hidden -RedirectStandardOutput (Join-Path $qa 'stdout.log') -RedirectStandardError (Join-Path $qa 'stderr.log') -PassThru
[pscustomobject]@{PID=$process.Id;GameDirectory=$game;Ysm=$Ysm;AdapterDisabled=[bool]$Baseline} | Format-List
