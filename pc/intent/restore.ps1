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
 if((Get-FileHash -LiteralPath "$ext\$f").Hash -ne $meta.Files.$f){throw 'Extension changed since install. Original files preserved in backup.'}
}
foreach($f in $old){Copy-Item -LiteralPath "$d\backup\$f" -Destination "$ext\$f" -Force}
foreach($f in $extra){Remove-Item -LiteralPath "$ext\$f"}
if(!(Get-ChildItem -LiteralPath "$ext\intent" -Force)){[IO.Directory]::Delete("$ext\intent")}
if(!$TestCopy){
 $key='HKCU:\Software\Google\Chrome\NativeMessagingHosts\com.tabguard.intent'
 $run='HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
 if((Get-Item $key).GetValue('') -eq "$d\host.json"){Remove-Item -LiteralPath $key}
 if((Get-Item $run).GetValue('TabGuardIntent') -eq ('"'+$d+'\TabGuardIntent.exe" --desktop')){Remove-ItemProperty -LiteralPath $run -Name TabGuardIntent}
 $stop=[Threading.EventWaitHandle]::OpenExisting('Local\TabGuardIntent.Exit.'+[Security.Principal.WindowsIdentity]::GetCurrent().User.Value)
 [void]$stop.Set();$stop.Dispose()
 'Original extension restored. Reload it in Chrome. Backup and inactive model files retained.'
}
