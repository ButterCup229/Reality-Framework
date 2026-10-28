$ErrorActionPreference = 'Stop'
$project = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$workspace = [IO.Path]::GetFullPath((Join-Path $project '..'))
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead((Join-Path $project 'evidence/full-refactor-20261012-source.zip'))
$changes = @(); $archived = @(); $unexplained = @(); $oldSizes = @{}
try {
    foreach ($entry in $zip.Entries) {
        $relative = $entry.FullName; $path = [IO.Path]::GetFullPath((Join-Path $workspace $relative))
        if (!$path.StartsWith($workspace + '\')) { throw 'Unsafe baseline entry' }
        $stream = $entry.Open(); $hasher = [Security.Cryptography.SHA256]::Create()
        try { $hash = [BitConverter]::ToString($hasher.ComputeHash($stream)).Replace('-','') }
        finally { $stream.Dispose(); $hasher.Dispose() }
        $oldSizes[$relative] = $entry.Length
        if (Test-Path -LiteralPath $path -PathType Leaf) {
            if ((Get-FileHash -LiteralPath $path).Hash -ne $hash) { $changes += $relative }
        } else {
            $suffix = if ($relative.StartsWith('reality-framework-next/')) { $relative.Substring(23) } else { $relative }
            $archive = Join-Path $project ('archive/pre-refactor-20261012/' + $suffix)
            if ((Test-Path -LiteralPath $archive -PathType Leaf) -and (Get-FileHash -LiteralPath $archive).Hash -eq $hash) { $archived += $relative }
            else { $unexplained += $relative }
        }
    }
} finally { $zip.Dispose() }
if ($unexplained.Count) { throw "Source removed without an identical archived copy: $($unexplained -join ', ')" }
$sizes = foreach ($relative in @('reality-framework-next/versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/command/RealityServerCommands.java','creator-ui-prototype/features/workspace/studio-v3.js','creator-ui-prototype/features/workspace/canvas-engine.cjs')) {
    [ordered]@{path=$relative;beforeBytes=$oldSizes[$relative];afterBytes=(Get-Item -LiteralPath (Join-Path $workspace $relative)).Length}
}
$report = [ordered]@{baseline='full-refactor-20261012-source.zip';changed=$changes;archived=$archived;unexplainedMissing=$unexplained;entryPointSizes=$sizes}
$json = $report | ConvertTo-Json -Depth 8
[IO.File]::WriteAllText((Join-Path $project 'evidence/full-refactor-source-audit-20261012.json'),$json,[Text.UTF8Encoding]::new($false))
Write-Output "SOURCE_AUDIT_PASS changed=$($changes.Count); archived=$($archived.Count); all baseline files still present or recoverable"
$sizes | Format-Table
