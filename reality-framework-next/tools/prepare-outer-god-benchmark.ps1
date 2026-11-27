param([string]$Source = 'G:\Games\MC\.minecraft\versions\深空孤舰')
$ErrorActionPreference = 'Stop'
$project = Split-Path $PSScriptRoot -Parent
$run = Join-Path $project 'versions\neoforge-1.21.1\run-outer-god-benchmark'
if (Test-Path -LiteralPath $run) { throw "Already exists; preserve previous experiment: $run" }
$evidence = Join-Path (Split-Path $project -Parent) 'deliverables\outer-god-benchmark-20261110'
New-Item -ItemType Directory -Path $run,$evidence -Force | Out-Null
$blueprint = Join-Path $Source 'config\axiom\blueprints\外神内部空间_仅船外新增结构.bp'
if ((Get-FileHash -LiteralPath $blueprint -Algorithm SHA256).Hash -ne '43E8A483686901EF3CEBC5E5D26E4677077CA1D80403E0D9A9AC1BEADA493821') { throw 'Blueprint differs from verified asset' }
foreach ($directory in @('mods','config','resourcepacks')) {
    & robocopy (Join-Path $Source $directory) (Join-Path $run $directory) /E /R:1 /W:1 /MT:4 /NFL /NDL /NJH /NJS /XF 'reality framework.jar' 'session.lock'
    if ($LASTEXITCODE -ge 8) { throw "Copy failed: $directory ($LASTEXITCODE)" }
}
& robocopy (Join-Path $Source 'saves\deep-space-drifter') (Join-Path $run 'saves\OuterGodQA') /E /R:1 /W:1 /MT:4 /NFL /NDL /NJH /NJS /XF 'session.lock'
if ($LASTEXITCODE -ge 8) { throw "Save copy failed: $LASTEXITCODE" }
Copy-Item -LiteralPath (Join-Path $Source 'options.txt') -Destination $run
# Test-only marker: the client refuses to open any other run directory/world.
'isolated copy; never sync this world back to source' | Set-Content -LiteralPath (Join-Path $run 'OUTER_GOD_TEST_COPY.txt') -Encoding utf8
$files = Get-ChildItem -LiteralPath (Join-Path $Source 'saves\deep-space-drifter') -Recurse -File | Where-Object Name -ne 'session.lock'
$manifest = foreach($file in $files) {
    [ordered]@{path=$file.FullName.Substring((Join-Path $Source 'saves\deep-space-drifter').Length+1);bytes=$file.Length;sha256=(Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash}
}
$manifest | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $evidence 'source-save-manifest.json') -Encoding utf8
[ordered]@{source=$Source;copy=$run;blueprint=$blueprint;blueprintSha256=(Get-FileHash -LiteralPath $blueprint).Hash;created=(Get-Date).ToString('o');sourceWritten=$false;mods=@(Get-ChildItem -LiteralPath (Join-Path $run 'mods') -File | ForEach-Object { @{name=$_.Name;sha256=(Get-FileHash -LiteralPath $_.FullName).Hash} })} | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $evidence 'fixture.json') -Encoding utf8
Write-Output "Prepared $run"
