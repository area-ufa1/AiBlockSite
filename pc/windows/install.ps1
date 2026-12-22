# Run after verifying the Player binding in observation mode.
param(
 [Parameter(Mandatory)][string]$Extension,
 [Parameter(Mandatory)][ValidatePattern('^[a-p]{32}$')][string]$Id,
 [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$Universe,
 [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$Place,
 [switch]$CheckOnly
)
$ErrorActionPreference='Stop'
$dest=Join-Path $env:LOCALAPPDATA 'TabGuardRoblox'
$run='HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
$hostKey='HKCU:\Software\Google\Chrome\NativeMessagingHosts\com.tabguard.roblox'
$source=(Resolve-Path "$PSScriptRoot\..\extension").Path
$exe=Join-Path $PSScriptRoot 'TabGuardRoblox.exe'
if(!(Test-Path -LiteralPath $exe -PathType Leaf)){
 $exe=(Resolve-Path "$PSScriptRoot\..\..\.superpowers\rbx-build\TabGuardRoblox.exe").Path
}
$Extension=(Resolve-Path -LiteralPath $Extension).Path
$files=@('src\roblox.js','content\roblox.js','src\background.js','manifest.json')
$utf=[Text.UTF8Encoding]::new($false)
function Write-UtfFile($name,$value) { [IO.File]::WriteAllText((Join-Path $dest $name),$value,$utf) }
function Get-FlatText($path) { [IO.File]::ReadAllText($path).Replace("`r","").TrimEnd() }
if((Test-Path $dest) -or (Test-Path $hostKey) -or (Get-ItemProperty -Path $run -Name TabGuardRoblox -ErrorAction SilentlyContinue)){ throw 'Existing installation' }
$old=[IO.File]::ReadAllText("$Extension\manifest.json") | ConvertFrom-Json
$new=[IO.File]::ReadAllText("$source\manifest.json") | ConvertFrom-Json
$new.version=$old.version
$base=Get-FlatText "$source\src\background.js"
$base=($base -split "`n" | Where-Object {$_ -notmatch ' // RobloxGuard$'}) -join "`n"
if((Get-FlatText "$Extension\src\background.js") -cne $base){ throw 'Different background worker' }
$expected=[IO.File]::ReadAllText("$source\manifest.json") | ConvertFrom-Json
$expected.version=$old.version
$expected.permissions=@($expected.permissions | Where-Object {$_ -ne 'nativeMessaging'})
$expected.content_scripts=@($expected.content_scripts | Where-Object {$_.js -notcontains 'content/roblox.js'})
if(($expected|ConvertTo-Json -Depth 20 -Compress) -cne ($old|ConvertTo-Json -Depth 20 -Compress)){ throw 'Different manifest' }
foreach($name in $files) {
 if(!(Test-Path -LiteralPath "$source\$name")) {throw 'Incomplete build'}
 if($name.EndsWith('roblox.js') -and (Test-Path -LiteralPath "$Extension\$name")) {throw 'File conflict'}
}
# Use the same Windows PowerShell as Tray.Stop. Fail before modifying any files.
$ps=Join-Path $env:windir 'System32\WindowsPowerShell\v1.0\powershell.exe'
$restore=& $ps -NoProfile -NonInteractive -File "$PSScriptRoot\remove.ps1" -CheckOnly
if($LASTEXITCODE -ne 0 -or $restore -ne 'TabGuard restore ready'){throw 'Cannot run restore script under Windows PowerShell policy'}
if($CheckOnly){'Preflight OK';return}
[void][IO.Directory]::CreateDirectory("$dest\backup\src")
Copy-Item -LiteralPath "$Extension\manifest.json" -Destination "$dest\backup\manifest.json"
Copy-Item -LiteralPath "$Extension\src\background.js" -Destination "$dest\backup\src\background.js"
Copy-Item -LiteralPath "$PSScriptRoot\remove.ps1" -Destination $dest
Copy-Item -LiteralPath $exe -Destination "$dest\TabGuardRoblox.exe"
$places=@{}; $places[$Place]=$Universe
Write-UtfFile 'extension.id' $Id
Write-UtfFile 'rules.json' (@{Enabled=$true;Requested=0;Places=$places}|ConvertTo-Json)
Write-UtfFile 'host.json' (@{name='com.tabguard.roblox';description='TabGuard Roblox';path="$dest\TabGuardRoblox.exe";type='stdio';allowed_origins=@("chrome-extension://$Id/")}|ConvertTo-Json)
$hashes=@{}
foreach($name in $files) {
 if($name -eq 'manifest.json') {
  [IO.File]::WriteAllText("$Extension\$name",($new|ConvertTo-Json -Depth 20),$utf)
 } else { Copy-Item -LiteralPath "$source\$name" -Destination "$Extension\$name" -Force }
 $hashes[$name]=(Get-FileHash -LiteralPath "$Extension\$name").Hash
}
$backup=@{}
foreach($name in @('manifest.json','src\background.js')) { $backup[$name]=(Get-FileHash -LiteralPath "$dest\backup\$name").Hash }
Write-UtfFile 'installed.json' (@{Extension=$Extension;Hashes=$hashes;Backup=$backup}|ConvertTo-Json)
[void](New-Item -Path $hostKey -Force)
Set-Item -Path $hostKey -Value "$dest\host.json"
Set-ItemProperty -Path $run -Name TabGuardRoblox -Value ('"'+$dest+'\TabGuardRoblox.exe" --tray')
Start-Process -FilePath "$dest\TabGuardRoblox.exe" -ArgumentList '--tray' -WindowStyle Hidden
'Installed. Reload the unpacked extension in Chrome.'
