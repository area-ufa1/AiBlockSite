param([switch]$TestCopy)
$ErrorActionPreference='Stop'
$d=$PSScriptRoot
if(!$TestCopy -and $d -ne (Join-Path $env:LOCALAPPDATA 'TabGuardIntent')){throw 'Use the installed copy'}
$meta=[IO.File]::ReadAllText("$d\install.json") | ConvertFrom-Json
$ext=(Resolve-Path -LiteralPath $meta.Extension).Path
if($TestCopy -and $ext -ne "$d\copy"){throw 'Not an isolated test'}
$old=@('manifest.json','src\background.js')
$extra=@('intent\policy.mjs','intent\worker.mjs','intent\watch.js','intent\blocked.html')
foreach($f in $old){
 if((Get-FileHash -LiteralPath "$d\backup\$f").Hash -ne $meta.Original.$f){throw 'Backup changed'}
}
foreach($f in ($old+$extra)){
 if(!(Test-Path -LiteralPath "$ext\$f")){continue}
 $actual=(Get-FileHash -LiteralPath "$ext\$f").Hash
 if($old -contains $f -and $actual -eq $meta.Original.$f){continue}
 if($actual -ne $meta.Files.$f){throw 'Extension changed since install. Original files preserved in backup.'}
}
foreach($f in $old){Copy-Item -LiteralPath "$d\backup\$f" -Destination "$ext\$f" -Force}
foreach($f in $extra){if(Test-Path -LiteralPath "$ext\$f"){Remove-Item -LiteralPath "$ext\$f"}}
if((Test-Path -LiteralPath "$ext\intent") -and !(Get-ChildItem -LiteralPath "$ext\intent" -Force)){[IO.Directory]::Delete("$ext\intent")}
if(!$TestCopy){
 $key='HKCU:\Software\Google\Chrome\NativeMessagingHosts\com.tabguard.intent'
 $run='HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
 if((Test-Path $key) -and (Get-Item $key).GetValue('') -eq "$d\host.json"){Remove-Item -LiteralPath $key}
 if((Get-Item $run).GetValue('TabGuardIntent') -eq ('"'+$d+'\TabGuardIntent.exe" --desktop')){Remove-ItemProperty -LiteralPath $run -Name TabGuardIntent}
 $stop=$null
 if([Threading.EventWaitHandle]::TryOpenExisting('Local\TabGuardIntent.Exit.'+[Security.Principal.WindowsIdentity]::GetCurrent().User.Value,[ref]$stop)){
  [void]$stop.Set();$stop.Dispose()
 }
 'Original extension restored. Reload it in Chrome. Backup and inactive model files retained.'
}
