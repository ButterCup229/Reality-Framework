param([string]$Python)
$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path -Parent $PSScriptRoot

if (-not $Python) {
    $Python = Join-Path $env:USERPROFILE '.cache\codex-runtimes\codex-primary-runtime\dependencies\python\python.exe'
}
if (-not (Test-Path -LiteralPath $Python)) {
    throw "Python is unavailable at: $Python"
}

$csPath = Join-Path $PSScriptRoot 'ManagedProcess.cs'
if (-not ([System.Management.Automation.PSTypeName]'RealityTooling.ManagedProcess').Type) {
    Add-Type -Path $csPath
}

$testDir = Join-Path $taskRoot ('evidence\collector-selftest-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testDir | Out-Null

function Test-ProcessExecution {
    param(
        [string]$TestName,
        [string]$Executable,
        [string]$Arguments,
        [int]$TimeoutMs = 10000
    )
    $caseDir = Join-Path $testDir $TestName
    $stdoutFile = Join-Path $caseDir 'collector-stdout.log'
    $stderrFile = Join-Path $caseDir 'collector-stderr.log'

    $mp = $null
    $timedOut = $false
    $exitCode = $null
    $errorMessage = $null
    $started = $false
    $drainTimedOut = $false
    $streamError = $null

    try {
        $mp = [RealityTooling.ManagedProcess]::Start($Executable, $Arguments, $stdoutFile, $stderrFile)
        $started = $true
        if (-not $mp.WaitForExit($TimeoutMs)) {
            $timedOut = $true
            $mp.Kill()
            $mp.WaitForExit(3000)
        }
        $exitCode = $mp.Process.ExitCode
        $drainTimedOut = $mp.DrainTimedOut
        if ($mp.StreamException) { $streamError = $mp.StreamException.ToString() }
    } catch {
        $errorMessage = $_.Exception.Message
    } finally {
        if ($mp) {
            $mp.Dispose()
        }
    }

    $outBytes = if (Test-Path $stdoutFile) { (Get-Item $stdoutFile).Length } else { 0 }
    $errBytes = if (Test-Path $stderrFile) { (Get-Item $stderrFile).Length } else { 0 }

    return [pscustomobject]@{
        TestName    = $TestName
        Started     = $started
        ExitCode    = $exitCode
        TimedOut    = $timedOut
        Error       = $errorMessage
        StdoutBytes = $outBytes
        StderrBytes = $errBytes
        DrainTimedOut = $drainTimedOut
        StreamError = $streamError
    }
}

Write-Host "--- Running Collector Process Streaming Tests ---"

# 1. Quiet exit 0
$t1 = Test-ProcessExecution -TestName 'quiet_0' -Executable $Python -Arguments '-c "import sys; sys.exit(0)"'
Write-Host "Test 1 (Quiet 0): ExitCode=$($t1.ExitCode), TimedOut=$($t1.TimedOut)"
if ($t1.ExitCode -ne 0 -or $t1.TimedOut -or -not $t1.Started) { throw "Test 1 failed" }

# 2. Quiet exit 7
$t2 = Test-ProcessExecution -TestName 'quiet_7' -Executable $Python -Arguments '-c "import sys; sys.exit(7)"'
Write-Host "Test 2 (Quiet 7): ExitCode=$($t2.ExitCode), TimedOut=$($t2.TimedOut)"
if ($t2.ExitCode -ne 7 -or $t2.TimedOut -or -not $t2.Started) { throw "Test 2 failed" }

# 3. 256KiB stdout and stderr, then exit 7 (Pipe deadlock reproduction case)
$pyLarge = '-c "import sys; sys.stdout.write(''A'' * 262144); sys.stderr.write(''B'' * 262144); sys.exit(7)"'
$t3 = Test-ProcessExecution -TestName 'large_stream_256k_exit_7' -Executable $Python -Arguments $pyLarge
Write-Host "Test 3 (256KiB Stream + Exit 7): ExitCode=$($t3.ExitCode), TimedOut=$($t3.TimedOut), OutBytes=$($t3.StdoutBytes), ErrBytes=$($t3.StderrBytes)"
if ($t3.ExitCode -ne 7 -or $t3.TimedOut -or $t3.StdoutBytes -lt 262144 -or $t3.StderrBytes -lt 262144) { throw "Test 3 failed" }

# 4. Long running process triggering timeout
$t4 = Test-ProcessExecution -TestName 'timeout_kill' -Executable $Python -Arguments '-c "import time; time.sleep(60)"' -TimeoutMs 1500
Write-Host "Test 4 (Timeout Kill): TimedOut=$($t4.TimedOut), ExitCode=$($t4.ExitCode)"
if (-not $t4.TimedOut) { throw "Test 4 failed" }

# 5. Invalid executable path
$t5 = Test-ProcessExecution -TestName 'invalid_path' -Executable 'non_existent_binary_12345.exe' -Arguments ''
Write-Host "Test 5 (Invalid Path): Started=$($t5.Started), Error=$($t5.Error)"
if ($t5.Started -or $t5.Error -eq $null) { throw "Test 5 failed" }

@($t1,$t2,$t3,$t4,$t5) | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $testDir 'results.json') -Encoding UTF8
foreach ($case in @($t1,$t2,$t3)) {
    if ($case.DrainTimedOut -or $case.StreamError) { throw "Stream collection failed: $($case.TestName)" }
}
Write-Host "ALL 5 PROCESS MANAGEMENT TESTS PASSED! Evidence: $testDir"
