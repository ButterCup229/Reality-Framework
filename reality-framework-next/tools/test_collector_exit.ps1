# Test 1: Successful collector exit
$psi1 = New-Object System.Diagnostics.ProcessStartInfo
$psi1.FileName = "python"
$psi1.Arguments = '-c "import sys, time; time.sleep(0.5); sys.exit(0)"'
$psi1.UseShellExecute = $false
$psi1.CreateNoWindow = $true
$psi1.RedirectStandardOutput = $true
$psi1.RedirectStandardError = $true
$p1 = [System.Diagnostics.Process]::Start($psi1)
$p1.WaitForExit(5000)
$code1 = $p1.ExitCode
Write-Output "Test 1 ExitCode: $code1"

# Test 2: Failed collector exit
$psi2 = New-Object System.Diagnostics.ProcessStartInfo
$psi2.FileName = "python"
$psi2.Arguments = '-c "import sys; sys.exit(7)"'
$psi2.UseShellExecute = $false
$psi2.CreateNoWindow = $true
$psi2.RedirectStandardOutput = $true
$psi2.RedirectStandardError = $true
$p2 = [System.Diagnostics.Process]::Start($psi2)
$p2.WaitForExit(5000)
$code2 = $p2.ExitCode
Write-Output "Test 2 ExitCode: $code2"

if ($code1 -ne 0 -or $code2 -ne 7) {
    throw "Verification failed: code1=$code1 (expected 0), code2=$code2 (expected 7)"
}
Write-Output "ALL_TESTS_PASSED"
