param(
    [Parameter(Mandatory=$true)][string]$SoundPhysicsJar,
    [Parameter(Mandatory=$true)][string]$ReportDir
)
$ErrorActionPreference='Stop'
$jar=(Resolve-Path -LiteralPath $SoundPhysicsJar).Path
$javap=Join-Path $env:JAVA_HOME 'bin/javap.exe'
if(-not (Test-Path -LiteralPath $javap)){throw 'Set JAVA_HOME to Java 21 first'}
New-Item -ItemType Directory -Path $ReportDir -Force | Out-Null
$dump=& $javap -p -s -c -classpath $jar com.sonicether.soundphysics.SoundPhysics 2>&1
if($LASTEXITCODE -ne 0){throw 'javap failed'}
$text=$dump -join "`n"
$dump | Set-Content -LiteralPath (Join-Path $ReportDir 'soundphysics-hook-bytecode.txt') -Encoding utf8
$method=[regex]::Match($text,'(?s)public static void setEnvironment\(int, float, float, float, float, float, float, float, float, float, float\);(.*?)(?=\r?\n  (?:public|private|protected|static))').Groups[1].Value
if(-not $method.Contains('descriptor: (IFFFFFFFFFF)V')){throw 'Unexpected Sound Physics descriptor'}
if(([regex]::Matches($method,'Method org/lwjgl/openal/AL11\.alSourcei:\(III\)V')).Count -ne 1){throw 'Expected one native direct-filter installation'}
if(-not $method.Contains('int 131077')){throw 'Expected AL_DIRECT_FILTER installation'}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip=[IO.Compression.ZipFile]::OpenRead($jar)
try{$reader=[IO.StreamReader]::new($zip.GetEntry('META-INF/neoforge.mods.toml').Open());try{$metadata=$reader.ReadToEnd()}finally{$reader.Dispose()}}finally{$zip.Dispose()}
if($metadata -notmatch 'modId\s*=\s*"sound_physics_remastered"' -or $metadata -notmatch 'version\s*=\s*"1\.21\.1-1\.5\.1"'){throw 'This adapter is verified for 1.21.1-1.5.1 only'}
$report=[ordered]@{passed=$true;scope='Static installed-JAR hook contract, not a launched mixin or listening test';jar=$jar;sha256=(Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash;version='1.21.1-1.5.1';descriptor='(IFFFFFFFFFF)V';directFilterInstallations=1}
$report | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $ReportDir 'soundphysics-hook.json') -Encoding utf8
$report | ConvertTo-Json
