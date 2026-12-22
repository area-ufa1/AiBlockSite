param([string]$PackageRoot)
# Test a disposable extension copy. Replace the OS integration endpoints before invoking either script.
$ErrorActionPreference='Stop'
$base=Join-Path $PSScriptRoot '..\..\.superpowers\rbx-build'
$temp=[IO.Directory]::CreateDirectory((Join-Path $base ([Guid]::NewGuid().ToString()))).FullName
$extension=Join-Path $temp 'test-extension'
$dest=Join-Path $temp 'TabGuardRoblox'
[void][IO.Directory]::CreateDirectory("$extension\src")
[void][IO.Directory]::CreateDirectory("$extension\content")
$utf=[Text.UTF8Encoding]::new($false)
$source=Join-Path $PSScriptRoot '..\extension'
$original=[IO.File]::ReadAllText("$source\manifest.json")|ConvertFrom-Json
$original.permissions=@($original.permissions | Where-Object {$_ -ne 'nativeMessaging'})
$original.content_scripts=@($original.content_scripts | Where-Object {$_.js -notcontains 'content/roblox.js'})
[IO.File]::WriteAllText("$extension\manifest.json",($original|ConvertTo-Json -Depth 20),$utf)
$worker=[IO.File]::ReadAllLines("$source\src\background.js")|Where-Object {$_ -notmatch ' // RobloxGuard$'}
[IO.File]::WriteAllLines("$extension\src\background.js",[string[]]$worker,$utf)
$manifestHash=(Get-FileHash "$extension\manifest.json").Hash
$workerHash=(Get-FileHash "$extension\src\background.js").Hash
[IO.File]::WriteAllText("$extension\other.txt","untouched")
$windowsRoot=$PSScriptRoot
if($PackageRoot) {
 $windowsRoot=Join-Path $PackageRoot 'Roblox\windows'
 Copy-Item -LiteralPath "$PackageRoot\TabGuard\manifest.json" -Destination "$extension\manifest.json" -Force
 Copy-Item -LiteralPath "$PackageRoot\TabGuard\src\background.js" -Destination "$extension\src\background.js" -Force
 $manifestHash=(Get-FileHash "$extension\manifest.json").Hash
 $workerHash=(Get-FileHash "$extension\src\background.js").Hash
}
$setup=[IO.File]::ReadAllText("$windowsRoot\install.ps1")
$setup=$setup.Substring(0,$setup.IndexOf('[void](New-Item -Path $hostKey'))
$setup=$setup.Replace('$env:LOCALAPPDATA','$temp').Replace('$PSScriptRoot','$windowsRoot').Replace('HKCU:\Software\',"$temp\registry\")
if($setup.Contains('HKCU:') -or $setup.Contains('Start-Process')) {throw 'unsafe test fixture'}
& ([scriptblock]::Create($setup)) -Extension $extension -Id ('a'*32) -Place '999' -Universe '123'
if(!(Test-Path "$extension\src\roblox.js") -or !(Test-Path "$extension\content\roblox.js") -or
   'nativeMessaging' -notin ([IO.File]::ReadAllText("$extension\manifest.json")|ConvertFrom-Json).permissions){throw 'Missing installed Roblox rules'}
$remove=[IO.File]::ReadAllText("$dest\remove.ps1")
$remove=$remove.Replace('$env:LOCALAPPDATA','$temp')
$remove=$remove.Substring(0,$remove.IndexOf('$run='))+$remove.Substring($remove.IndexOf('foreach($name in $names) {',$remove.IndexOf('$run=')))
$remove=$remove.Substring(0,$remove.LastIndexOf('Add-Type -AssemblyName'))
if($remove.Contains('HKCU:') -or $remove.Contains('Start-Process')) {throw 'unsafe uninstall fixture'}
[IO.File]::WriteAllText("$dest\remove.ps1",$remove,$utf)
$state=[IO.File]::ReadAllText("$dest\installed.json")|ConvertFrom-Json
if($state.Extension -ne $extension -or !(Test-Path "$dest\backup\manifest.json")) {throw 'wrong fixture'}
function Test-Refusal([string]$message) {
 try { & "$dest\remove.ps1" } catch { if($_.Exception.Message -match $message){return};throw }
 throw 'Expected uninstall refusal'
}
Test-Refusal 'Disable protection'
[IO.File]::WriteAllText("$dest\rules.json",'{"Enabled":false,"Requested":0,"Places":{}}')
[IO.File]::Move("$dest\backup\manifest.json","$dest\backup\saved.json")
Test-Refusal 'Verify both backup files'
if(!(Test-Path "$extension\manifest.json")) {throw 'lost original'}
[IO.File]::Move("$dest\backup\saved.json","$dest\backup\manifest.json")
& "$dest\remove.ps1"
if((Get-FileHash "$extension\manifest.json").Hash -ne $manifestHash -or
    (Get-FileHash "$extension\src\background.js").Hash -ne $workerHash -or
    (Test-Path "$extension\content\roblox.js") -or (Test-Path "$extension\src\roblox.js") -or
    (Test-Path $dest) -or [IO.File]::ReadAllText("$extension\other.txt") -ne "untouched") {throw 'restore failed'}
'PASS isolated install, enabled refusal, missing backup refusal, exact restore and unrelated file preservation'
