param(
    [string]$Archive="$PSScriptRoot\..\dist\TabGuard-PC.zip",
    [string]$Version=$env:TABGUARD_VERSION
)
$ErrorActionPreference='Stop'
$root=[IO.Directory]::CreateDirectory((Join-Path $env:TEMP ('TabGuard-package-'+[guid]::NewGuid()))).FullName
Expand-Archive -LiteralPath $Archive -DestinationPath $root
foreach ($file in @('install.bat','УСТАНОВКА.txt','TabGuard\blocklists\games.txt',
    'Roblox\windows\Probe.exe','Roblox\windows\TabGuardRoblox.exe','Roblox\windows\install.ps1',
    'Roblox\windows\remove.ps1','Roblox\extension\content\roblox.js','Roblox\extension\src\roblox.js')) {
    if (!(Test-Path -LiteralPath "$root\$file" -PathType Leaf)) {throw "Missing $file"}
}
if (Get-ChildItem -LiteralPath $root -Recurse -File | Where-Object Name -in @('rules.json','extension.id','Tests.exe','installed.json','host.json')) {
    throw 'Local data or test program in release'
}
foreach ($file in @('Probe.exe','TabGuardRoblox.exe')) {
    $bytes=[IO.File]::ReadAllBytes("$root\Roblox\windows\$file")
    if ($bytes.Length -lt 1024 -or $bytes[0] -ne 77 -or $bytes[1] -ne 90) { throw "Invalid $file" }
}
$plain=[IO.File]::ReadAllText("$root\TabGuard\manifest.json")|ConvertFrom-Json
$mode=[IO.File]::ReadAllText("$root\Roblox\extension\manifest.json")|ConvertFrom-Json
if ($Version -and $plain.version -ne ($Version -replace '^v','')) {throw 'Wrong version'}
if ($mode.version -ne $plain.version -or 'nativeMessaging' -in $plain.permissions -or
    'nativeMessaging' -notin $mode.permissions -or (Test-Path "$root\TabGuard\src\roblox.js") -or
    ([IO.File]::ReadAllText("$root\TabGuard\src\background.js") -match 'roblox\.js')) {throw 'Incorrect opt-in boundary'}
# Exercise the actual archive on a disposable copy, with no Windows registration or process launch.
& "$PSScriptRoot\test-install.ps1" -PackageRoot $root
'PASS packaged extension, opt-in Windows component and clean removal'
# Exercise the self-contained program as shipped, without installing any startup tasks.
$intent=Join-Path $root 'Intent'
foreach($f in @('install.ps1','restore.ps1','stage.mjs','chrome\worker.mjs','chrome\watch.js',
 'runtime\TabGuardIntent.exe','runtime\coreclr.dll','runtime\onnxruntime.dll','runtime\rubert\text.onnx',
 'runtime\rubert\LICENSE.txt','runtime\dotnet-license.txt','runtime\onnx-license.txt')){
 if(!(Test-Path -LiteralPath "$intent\$f" -PathType Leaf)){throw "Missing Intent/$f"}
}
if((Test-Path "$root\TabGuard\intent") -or (Test-Path "$root\Roblox\extension\intent")){
 throw 'Intent must remain opt-in'
}
$test=Start-Process -FilePath "$intent\runtime\TabGuardIntent.exe" -ArgumentList '--test' -WindowStyle Hidden -Wait -PassThru -RedirectStandardOutput "$root\result.txt"
if($test.ExitCode -ne 0 -or (Get-Content "$root\result.txt" -Raw) -notmatch 'PASS [1-9]'){throw 'Packaged local model failed'}
foreach($extension in @("$root\TabGuard","$root\Roblox\extension")){
 & "$intent\install.ps1" -Extension $extension -Id ('a'*32) -TestCopy
}
'PASS packaged local search and Telegram protection with and without Roblox'
