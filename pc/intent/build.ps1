param([Parameter(Mandatory)][string]$Target)
$ErrorActionPreference='Stop'
if(Test-Path -LiteralPath $Target){throw 'Use a fresh destination for the Windows package'}
$runtime=[IO.Directory]::CreateDirectory((Join-Path $Target 'runtime')).FullName
& dotnet publish "$PSScriptRoot\TabGuardIntent.csproj" -c Release -r win-x64 --self-contained true -o $runtime -m:1 -p:UseSharedCompilation=false -p:DebugType=None -p:SatelliteResourceLanguages=en --nologo
if($LASTEXITCODE){throw 'Local filter build failed'}
# Include licenses for the versions selected by this publish.
$assets=Get-Content "$PSScriptRoot\obj\project.assets.json" -Raw | ConvertFrom-Json -AsHashtable
$packages=@($assets.packageFolders.Keys)[0]
$dependencies=Get-Content "$runtime\TabGuardIntent.deps.json" -Raw | ConvertFrom-Json -AsHashtable
function Copy-ComponentNotice([string]$package,[string]$file,[string]$output){
 $key=@($dependencies.libraries.Keys|Where-Object {$_ -like "$package/*" -or $_ -like "runtimepack.$package/*"})
 if($key.Count -ne 1){throw "Missing dependency $package"}
 $version=$key[0].Split('/')[1]
 $src=Join-Path $packages "$package\$version\$file"
 Copy-Item -LiteralPath $src -Destination "$runtime\$output.txt"
}
Copy-ComponentNotice 'Microsoft.NETCore.App.Runtime.win-x64' 'LICENSE.TXT' 'dotnet-license'
Copy-ComponentNotice 'Microsoft.NETCore.App.Runtime.win-x64' 'THIRD-PARTY-NOTICES.TXT' 'dotnet-third-party'
Copy-ComponentNotice 'Microsoft.WindowsDesktop.App.Runtime.win-x64' 'LICENSE' 'desktop-license'
Copy-ComponentNotice 'Microsoft.ML.OnnxRuntime' 'LICENSE' 'onnx-license'
Copy-ComponentNotice 'Microsoft.ML.OnnxRuntime' 'ThirdPartyNotices.txt' 'onnx-third-party'
Copy-ComponentNotice 'System.Numerics.Tensors' 'LICENSE.TXT' 'tensors-license'
foreach($f in @('stage.mjs','install.ps1','restore.ps1','measure.ps1','chrome')){
 Copy-Item -LiteralPath "$PSScriptRoot\$f" -Destination $Target -Recurse
}
