param([string]$EvidenceName='legacy-render-native-20260927-c',[int]$Start=0,[switch]$Reload,[switch]$Items,[switch]$PotionEditor,[switch]$StatusEditor,[switch]$NativeStatusEditor,[switch]$ChangeEditor,[switch]$ItemChangeEditor,[switch]$BlockEditor,[switch]$EntityEditor,[switch]$PlayerView,[switch]$ItemAssets,[switch]$ModelAssets,[switch]$PeekTerrain,[switch]$ColdStart)
$ErrorActionPreference='Stop'
$qaRoot=[System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$qaMods=Join-Path $qaRoot 'versions/neoforge-1.21.1/run-external-canvas-smoke/mods'
$qaFiles=@('iris-neoforge-1.8.12+mc1.21.1.jar','sodium-neoforge-0.6.13+mc1.21.1.jar')
$qaMoved=@()
try {
    foreach($qaName in $qaFiles){
        $qaPath=[System.IO.Path]::GetFullPath((Join-Path $qaMods $qaName))
        if([System.IO.Path]::GetDirectoryName($qaPath) -ne $qaMods.Replace('/','\')){throw 'Unsafe QA mod target'}
        $qaDisabled=$qaPath+'.qa-disabled'
        if(Test-Path -LiteralPath $qaDisabled){throw 'QA backup already exists; do not overwrite'}
        $qaHash=(Get-FileHash -LiteralPath $qaPath -Algorithm SHA256).Hash
        Move-Item -LiteralPath $qaPath -Destination $qaDisabled
        $qaMoved+=@{Original=$qaPath;Disabled=$qaDisabled;Hash=$qaHash}
    }
    $env:GRADLE_USER_HOME='C:/Users/13651/.gradle'
    Push-Location $qaRoot
    [string[]]$qaExtra=if($EntityEditor){@('-PexternalEditorOnlySmoke','-PexternalEntityEditorSmoke')}elseif($BlockEditor){@('-PexternalEditorOnlySmoke','-PexternalBlockEditorSmoke')}elseif($ItemChangeEditor){@('-PexternalEditorOnlySmoke','-PexternalItemChangeEditorSmoke')}elseif($ChangeEditor){@('-PexternalEditorOnlySmoke','-PexternalChangeEditorSmoke')}elseif($NativeStatusEditor){@('-PexternalEditorOnlySmoke','-PexternalNativeStatusEditorSmoke')}elseif($StatusEditor){@('-PexternalEditorOnlySmoke','-PexternalStatusEditorSmoke')}elseif($PotionEditor){@('-PexternalEditorOnlySmoke','-PexternalPotionEditorSmoke')}elseif($Items){@('-PexternalItemVisualSmoke')}else{@('-PexternalBlockRenderSmoke','-PexternalLegacyRenderSmoke',"-PexternalRenderStart=$Start")};if($Reload){$qaExtra+=('-PexternalRenderReload')}
    if($PlayerView){$qaExtra=@('-PexternalPlayerViewSmoke')}
    if($ItemAssets){$qaExtra=@('-PexternalItemAssetSmoke')}
    if($ModelAssets){$qaExtra=@('-PexternalModelAssetSmoke')}
    if($PeekTerrain){$qaExtra=@('-PpeekTerrainSmoke')}
    if($ColdStart){$qaExtra+=('-PexternalColdStartSmoke')}
    try{ & ./gradlew.bat :versions:neoforge-1.21.1:runExternalCanvasSmoke -PexternalCanvasSmoke @qaExtra --offline --no-daemon --console=plain *> (Join-Path $qaRoot ('evidence/'+$EvidenceName+'.log'));$qaExit=$LASTEXITCODE }
    finally{Pop-Location}
} finally {
    foreach($qaEntry in $qaMoved){
        Move-Item -LiteralPath $qaEntry.Disabled -Destination $qaEntry.Original
        if((Get-FileHash -LiteralPath $qaEntry.Original -Algorithm SHA256).Hash -ne $qaEntry.Hash){throw 'Restored QA mod hash differs'}
        Write-Output ('QA dependency restored and hash verified: '+[System.IO.Path]::GetFileName($qaEntry.Original))
    }
}
if($null -ne $qaExit -and $qaExit -ne 0){exit $qaExit}
