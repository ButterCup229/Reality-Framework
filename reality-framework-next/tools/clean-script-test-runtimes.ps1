# Preview by default. -Apply removes only identical extracted runtimes in closed, isolated GameTest worlds.
[CmdletBinding()]
param([switch] $Apply)

$ErrorActionPreference = 'Stop'
$project = (Get-Item -LiteralPath (Join-Path $PSScriptRoot '..')).FullName
$platform = Join-Path $project 'versions/neoforge-1.21.1'
$fixtureName = '^(js-physical-qa|js-flow-qa|player-mixed-qa|script-clock-qa|javascript-qa)-[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$'
$copies = @{}
$locks = [Collections.Generic.List[IO.FileStream]]::new()
$lockedData = [Collections.Generic.List[string]]::new()
$summary = [Collections.Generic.List[object]]::new()

function Assert-PhysicalPath([string] $path) {
    $node = Get-Item -Force -LiteralPath $path
    while ($null -ne $node) {
        if ($node.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Redirected path: $($node.FullName)" }
        $node = $node.Parent
    }
}

function Get-TreeSignature([IO.DirectoryInfo] $directory) {
    # Include empty directories, every relative name and every file's content, even for old manifests.
    $todo = [Collections.Generic.Stack[IO.DirectoryInfo]]::new()
    $members = [Collections.Generic.List[string]]::new()
    $todo.Push($directory)
    [long] $bytes = 0
    while ($todo.Count) {
        foreach ($item in $todo.Pop().EnumerateFileSystemInfos()) {
            if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Redirected entry: $($item.FullName)" }
            $relative = [IO.Path]::GetRelativePath($directory.FullName, $item.FullName)
            if ($item -is [IO.DirectoryInfo]) {
                $members.Add("D|$relative")
                $todo.Push($item)
            } else {
                $digest = (Get-FileHash -Algorithm SHA256 -LiteralPath $item.FullName).Hash
                $members.Add("F|$relative|$digest")
                $bytes += $item.Length
            }
        }
    }
    $members.Sort([StringComparer]::Ordinal)
    $tree = [Text.Encoding]::UTF8.GetBytes(($members -join "`n"))
    [pscustomobject]@{ Hash = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($tree)); Bytes = $bytes }
}

try {
    foreach ($run in 'run-timing-test', 'run-entity-test') {
        $world = Join-Path $platform "$run/world"
        $data = Join-Path $world 'reality/data'
        if (-not (Test-Path -LiteralPath $data -PathType Container)) { continue }
        Assert-PhysicalPath $data
        $lockFile = Join-Path $world 'session.lock'
        if (-not (Test-Path -LiteralPath $lockFile -PathType Leaf)) { throw "World lock missing: $world" }
        if ((Get-Item -LiteralPath $lockFile).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Redirected world lock" }
        # Keep both locks until the end. A concurrent GameTest must not load a copy marked for removal.
        $locks.Add([IO.File]::Open($lockFile, 'Open', 'Read', 'None'))
        $lockedData.Add($data)
    }
    foreach ($data in $lockedData) {
        foreach ($fixture in (Get-ChildItem -Directory -LiteralPath $data | Sort-Object Name)) {
            if ($fixture.Name -cnotmatch $fixtureName) { continue }
            $cache = Join-Path $fixture.FullName 'javascript-runtime'
            if (-not (Test-Path -LiteralPath $cache -PathType Container)) { continue }
            Assert-PhysicalPath $cache
            foreach ($dir in (Get-ChildItem -Directory -LiteralPath $cache | Sort-Object Name)) {
                if ($dir.Name -cnotmatch '^runtime-([a-f0-9]{64})$') { continue }
                $expectedManifest = $Matches[1]
                Assert-PhysicalPath $dir.FullName
                $tree = Get-TreeSignature $dir
                $manifest = Join-Path $dir.FullName 'runtime-manifest.json'
                if (-not (Test-Path -LiteralPath $manifest -PathType Leaf) -or
                    (Get-FileHash -LiteralPath $manifest).Hash -ne $expectedManifest) { continue }
                $key = "$expectedManifest/$($tree.Hash)"
                if (-not $copies.ContainsKey($key)) {
                    $copies[$key] = $dir.FullName
                    continue
                }
                $path = (Resolve-Path -LiteralPath $dir.FullName).ProviderPath
                $expected = [IO.Path]::GetFullPath((Join-Path $data "$($fixture.Name)/javascript-runtime/$($dir.Name)"))
                if ($path -cne $expected -or $path -eq $copies[$key]) { throw "Unexpected cleanup path: $path" }
                if ($Apply) { Remove-Item -LiteralPath $path -Recurse -Force -ErrorAction Stop }
                $summary.Add([pscustomobject]@{ Path = $path; Preserved = $copies[$key]; Bytes = $tree.Bytes })
            }
        }
    }
    [pscustomobject]@{
        Applied = $Apply.IsPresent
        PreservedVersions = $copies.Count
        DuplicateDirectories = $summary.Count
        DuplicateBytes = [long](($summary | Measure-Object -Property Bytes -Sum).Sum)
        Entries = $summary.ToArray()
    }
} finally {
    foreach ($lock in $locks) { $lock.Dispose() }
}
