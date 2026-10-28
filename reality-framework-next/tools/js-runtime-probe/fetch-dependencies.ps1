param([switch]$Refresh)
$ErrorActionPreference='Stop'
$probeRoot=$PSScriptRoot
$deps=Join-Path $probeRoot 'deps'
$references=Join-Path $probeRoot 'reference'
New-Item -ItemType Directory -Path $deps,$references -Force | Out-Null
function Get-PublicFile([string]$Url,[string]$Path){
    if((Test-Path -LiteralPath $Path) -and -not $Refresh){ return }
    for($attempt=0;$attempt -lt 5;$attempt++){
        try{Invoke-WebRequest -Uri $Url -OutFile ($Path+'.download') -TimeoutSec 45; Move-Item -LiteralPath ($Path+'.download') -Destination $Path -Force; return}
        catch{if($attempt -eq 4){throw};Start-Sleep -Milliseconds (300*($attempt+1))}
    }
}
$seen=@{}
$entries=[System.Collections.Generic.List[object]]::new()
function Add-Dependency([string]$Group,[string]$Artifact,[string]$Version){
    $key="$Group`:$Artifact`:$Version"
    if($seen.ContainsKey($key)){return}
    if($Group -notmatch '^(org\.graalvm(\.[a-z]+)*|com\.google\.code\.gson)$' -or $Artifact -notmatch '^[a-z0-9-]+$' -or $Version -notmatch '^\d+\.\d+\.\d+$'){throw "Unexpected dependency coordinate: $key"}
    $seen[$key]=$true
    $base="https://repo.maven.apache.org/maven2/$($Group.Replace('.','/'))/$Artifact/$Version/$Artifact-$Version"
    $stem="$Group-$Artifact-$Version"
    $pomPath=Join-Path $deps "$stem.pom"
    Get-PublicFile "$base.pom" $pomPath
    [xml]$pom=Get-Content -LiteralPath $pomPath -Raw
    $license=@($pom.project.licenses.license | ForEach-Object { @{name=[string]$_.name;url=[string]$_.url} })
    $entries.Add(@{coordinate=$key;kind='pom';file="deps/$stem.pom";source="$base.pom";sha256=(Get-FileHash -LiteralPath $pomPath -Algorithm SHA256).Hash.ToLowerInvariant();licenses=$license})
    if([string]$pom.project.packaging -ne 'pom'){
        $jarPath=Join-Path $deps "$stem.jar"
        Get-PublicFile "$base.jar" $jarPath
        $entries.Add(@{coordinate=$key;kind='jar';file="deps/$stem.jar";source="$base.jar";sha256=(Get-FileHash -LiteralPath $jarPath -Algorithm SHA256).Hash.ToLowerInvariant();licenses=$license})
    }
    foreach($dependency in $pom.project.dependencies.dependency){
        if($null -eq $dependency){continue}
        if([string]$dependency.scope -in @('test','provided') -or [string]$dependency.optional -eq 'true'){continue}
        Add-Dependency ([string]$dependency.groupId) ([string]$dependency.artifactId) ([string]$dependency.version)
    }
}
Add-Dependency 'org.graalvm.polyglot' 'js-community' '24.1.2'
Add-Dependency 'com.google.code.gson' 'gson' '2.10.1'
$documents=@(
    @{name='Context.java';url='https://raw.githubusercontent.com/oracle/graal/vm-24.1.2/sdk/src/org.graalvm.polyglot/src/org/graalvm/polyglot/Context.java'},
    @{name='HostAccess.java';url='https://raw.githubusercontent.com/oracle/graal/vm-24.1.2/sdk/src/org.graalvm.polyglot/src/org/graalvm/polyglot/HostAccess.java'},
    @{name='IOAccess.java';url='https://raw.githubusercontent.com/oracle/graal/vm-24.1.2/sdk/src/org.graalvm.polyglot/src/org/graalvm/polyglot/io/IOAccess.java'}
)
foreach($document in $documents){
    $path=Join-Path $references $document.name
    Get-PublicFile $document.url $path
    $entries.Add(@{kind='reference';file="reference/$($document.name)";source=$document.url;sha256=(Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()})
}
@{graalVersion='24.1.2';gsonVersion='2.10.1';retrievedUtc=[DateTime]::UtcNow.ToString('o');entries=$entries} | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath (Join-Path $probeRoot 'dependencies.lock.json') -Encoding utf8
Write-Output "FETCH_PASS $($entries.Count) pinned dependency/reference artifacts; SHA256 and POM license origins recorded."
