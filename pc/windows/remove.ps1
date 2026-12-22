param([int]$TrayPid=0,[switch]$CheckOnly)
if($CheckOnly){ 'TabGuard restore ready'; return }
$ErrorActionPreference='Stop'
$dest=Join-Path $env:LOCALAPPDATA 'TabGuardRoblox'
if($PSScriptRoot -ne $dest) {throw 'Use installed copy only'}
if($TrayPid){ Wait-Process -Id $TrayPid -Timeout 10 -ErrorAction SilentlyContinue }
$state=[IO.File]::ReadAllText("$dest\installed.json")|ConvertFrom-Json
$extension=(Resolve-Path -LiteralPath $state.Extension).Path
$names=@('manifest.json','src\background.js','content\roblox.js','src\roblox.js')
$originals=@('manifest.json','src\background.js')
foreach($name in $originals) {
 if(!(Test-Path -LiteralPath "$dest\backup\$name" -PathType Leaf) -or
    (Get-FileHash -LiteralPath "$dest\backup\$name").Hash -ne $state.Backup.$name) {
  throw 'Cannot restore. Verify both backup files.'
 }
}
foreach($name in $names) {
 if((Get-FileHash -LiteralPath "$extension\$name").Hash -ne $state.Hashes.$name) {
  Add-Type -AssemblyName System.Windows.Forms
  [void][Windows.Forms.MessageBox]::Show('TabGuard files changed. Automatic restore cancelled. See TabGuardRoblox\backup.')
  throw 'Updated files'
 }
}
if((Get-Process -Name TabGuardRoblox -ErrorAction SilentlyContinue | Where-Object {$_.Id -eq $TrayPid -and $_.Path -eq "$dest\TabGuardRoblox.exe"})){throw 'Still open'}
$rules=[IO.File]::ReadAllText("$dest\rules.json")|ConvertFrom-Json
if($rules.Enabled) {throw 'Disable protection in the tray first'}
Start-Sleep -Seconds 2
[IO.File]::WriteAllText("$dest\removing",'1')
$run='HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
$hostKey='HKCU:\Software\Google\Chrome\NativeMessagingHosts\com.tabguard.roblox'
if((Get-Item $hostKey).GetValue('') -eq "$dest\host.json"){Remove-Item -LiteralPath $hostKey}
if((Get-Item $run).GetValue('TabGuardRoblox') -eq ('"'+$dest+'\TabGuardRoblox.exe" --tray')){Remove-ItemProperty -LiteralPath $run -Name TabGuardRoblox}
Start-Sleep -Seconds 2
foreach($name in $names) {
 if($name -in $originals) {Copy-Item -LiteralPath "$dest\backup\$name" -Destination "$extension\$name" -Force}
 else {Remove-Item -LiteralPath "$extension\$name"}
}
foreach($file in @('TabGuardRoblox.exe','host.json','extension.id','installed.json','rules.json','removing','backup\src\background.js','backup\manifest.json','remove.ps1')) {
 Remove-Item -LiteralPath "$dest\$file"
}
foreach($dir in @("$dest\backup\src","$dest\backup",$dest)) {if(!(Get-ChildItem -LiteralPath $dir -Force)){[IO.Directory]::Delete($dir)}}
Add-Type -AssemblyName System.Windows.Forms
[void][Windows.Forms.MessageBox]::Show('TabGuard Roblox removed. Reload the extension in Chrome.')
