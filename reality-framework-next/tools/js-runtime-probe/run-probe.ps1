param([ValidateSet('ProbeTest','ProbeLimitsTest','PersistentProbeTest','WindowsJobProbeTest')][string]$Suite='ProbeTest')
$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    $lock=Get-Content -LiteralPath 'dependencies.lock.json' -Raw | ConvertFrom-Json
    foreach($entry in $lock.entries){if((Get-FileHash -LiteralPath $entry.file -Algorithm SHA256).Hash.ToLowerInvariant() -ne $entry.sha256){throw "Dependency hash mismatch: $($entry.file)"}}
    & ./import-job-dependency.ps1
    $jobLock=Get-Content -LiteralPath 'job-dependency.lock.json' -Raw | ConvertFrom-Json
    foreach($entry in $jobLock.entries){if((Get-FileHash -LiteralPath $entry.file -Algorithm SHA256).Hash.ToLowerInvariant() -ne $entry.sha256){throw "Dependency hash mismatch: $($entry.file)"}}
    New-Item -ItemType Directory -Path 'classes','evidence' -Force | Out-Null
    $sourceFiles=@(Get-ChildItem -LiteralPath 'src' -Filter '*.java' -File | Select-Object -ExpandProperty FullName)
    & javac -encoding UTF-8 -cp 'deps/*;host-deps/*' -d classes $sourceFiles
    if($LASTEXITCODE -ne 0){throw 'Probe javac failed'}
    $log=Join-Path 'evidence' ('probe-console-'+[DateTime]::UtcNow.ToString('yyyyMMddTHHmmssfff')+'.log')
    & java -Xmx128m '-Dfile.encoding=UTF-8' -cp 'classes;deps/*;host-deps/*' $Suite *> $log
    $code=$LASTEXITCODE
    Get-Content -LiteralPath $log
    if($code -ne 0){throw "Probe failed with exit $code; evidence retained"}
} finally {Pop-Location}
