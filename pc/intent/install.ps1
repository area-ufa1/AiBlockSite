param([Parameter(Mandatory)][string]$Extension,
      [Parameter(Mandatory)][ValidatePattern('^[a-p]{32}$')][string]$Id,
      [switch]$TestCopy)
$ErrorActionPreference='Stop'
if($PSVersionTable.PSVersion.Major -lt 7){throw 'PowerShell 7 is required'}
if(Test-Path -LiteralPath "$PSScriptRoot\runtime"){
 $source=Join-Path $PSScriptRoot 'runtime'
 $stage=[IO.Path]::GetTempPath()
 $preflight=Start-Process -FilePath "$source\TabGuardIntent.exe" -ArgumentList '--test' -WindowStyle Hidden -Wait -PassThru
 if($preflight.ExitCode -ne 0){throw 'Local model test failed. Check Microsoft Visual C++ Redistributable v14 x64 and unpack all files.'}
} else {
 $stage=(Resolve-Path "$PSScriptRoot\..\..\.superpowers").Path
 $source=Join-Path $stage 'intent-publish'
}
$dest=Join-Path $env:LOCALAPPDATA TabGuardIntent
$Extension=(Resolve-Path -LiteralPath $Extension).Path
$hostKey='HKCU:\Software\Google\Chrome\NativeMessagingHosts\com.tabguard.intent'
$run='HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
if($TestCopy){
 $dest=Join-Path $stage ('intent-test-'+[guid]::NewGuid())
 $testext=Join-Path $dest 'copy'
 [void][IO.Directory]::CreateDirectory("$testext\src")
 foreach($f in @('manifest.json','src\background.js')){ Copy-Item -LiteralPath "$Extension\$f" -Destination "$testext\$f" }
 $Extension=$testext
} else {
 if((Test-Path -LiteralPath $dest) -or (Test-Path $hostKey) -or (Get-Item $run).GetValue('TabGuardIntent')){throw 'Existing installation'}
 $prefs=[IO.File]::ReadAllText("$env:LOCALAPPDATA\Google\Chrome\User Data\Default\Secure Preferences")|ConvertFrom-Json -AsHashtable -Depth 100
 if($prefs.extensions.settings[$Id].path -ne $Extension){throw 'Chrome path or ID mismatch'}
 $prefs=$null
}
$utf=[Text.UTF8Encoding]::new($false)
$staged=Join-Path $stage ('intent-stage-'+[guid]::NewGuid())
& node "$PSScriptRoot\stage.mjs" $Extension $staged
if($LASTEXITCODE){throw 'Extension preflight failed'}
foreach($f in @('TabGuardIntent.exe','TabGuardIntent.dll','onnxruntime.dll','rubert\text.onnx','keywords.txt')){
 if(!(Test-Path "$source\$f")){throw 'Missing publish output'}
}
[void][IO.Directory]::CreateDirectory("$dest\backup\src")
foreach($f in @('manifest.json','src\background.js')){Copy-Item -LiteralPath "$Extension\$f" -Destination "$dest\backup\$f"}
foreach($file in Get-ChildItem $source -File|Where-Object Extension -in '.json','.exe','.dll','.txt'){
 Copy-Item -LiteralPath $file.FullName -Destination $dest
}
Copy-Item -LiteralPath "$source\rubert" -Destination $dest -Recurse
Copy-Item -LiteralPath "$PSScriptRoot\restore.ps1" -Destination $dest
[IO.File]::WriteAllText("$dest\extension.id",$Id,$utf)
$program="$dest\TabGuardIntent.exe"
$manifest=@{name='com.tabguard.intent';description='TabGuard offline classifier';path=$program;type='stdio';allowed_origins=@("chrome-extension://$Id/")}
[IO.File]::WriteAllText("$dest\host.json",($manifest|ConvertTo-Json),$utf)
$meta=@{Extension=$Extension;Files=@{};Original=@{}}
foreach($name in @('manifest.json','src\background.js')){
 $meta.Original[$name]=(Get-FileHash -LiteralPath "$dest\backup\$name").Hash
}
foreach($name in @('intent\policy.mjs','intent\worker.mjs','intent\watch.js','intent\blocked.html','src\background.js','manifest.json')){
 $meta.Files[$name]=(Get-FileHash -LiteralPath "$staged\$name").Hash
}
[IO.File]::WriteAllText("$dest\install.json",($meta|ConvertTo-Json -Depth 4),$utf)
try {
if(!$TestCopy){
 [void](New-Item -Path $hostKey -Force)
 Set-Item -Path $hostKey -Value "$dest\host.json"
 Set-ItemProperty -Path $run -Name TabGuardIntent -Value ('"'+$program+'" --desktop')
 $p=Start-Process -FilePath $program -ArgumentList '--desktop' -WindowStyle Hidden -PassThru
 Start-Sleep -Seconds 2
 if($p.HasExited){throw 'Desktop component did not start'}
}
[void][IO.Directory]::CreateDirectory("$Extension\intent")
foreach($f in @('intent\policy.mjs','intent\worker.mjs','intent\watch.js','intent\blocked.html','src\background.js','manifest.json')){
 Copy-Item -LiteralPath "$staged\$f" -Destination "$Extension\$f" -Force
}
 }catch{
 & "$dest\restore.ps1" -TestCopy:$TestCopy
 throw
}
if($TestCopy){
 $manifest=Get-Content -Raw -LiteralPath "$Extension\manifest.json" | ConvertFrom-Json
 if('nativeMessaging' -notin $manifest.permissions -or 'intent/watch.js' -notin $manifest.content_scripts.js){throw 'Missing content guard'}
 $worker=[IO.File]::ReadAllText("$Extension\src\background.js")
 if(!$worker.Contains('installIntent(store)') -or !$worker.Contains('const input = search ?')){throw 'Missing background guard'}
 if($worker.Contains('import ''./roblox.js''') -ne ([IO.File]::ReadAllText("$dest\backup\src\background.js")).Contains('import ''./roblox.js''')){throw 'Roblox integration changed'}
 & "$dest\restore.ps1" -TestCopy
 # Simulate power loss mid-update with only some files copied.
 [void][IO.Directory]::CreateDirectory("$Extension\intent")
 foreach($f in @('intent\policy.mjs','src\background.js')){
  Copy-Item -LiteralPath "$staged\$f" -Destination "$Extension\$f" -Force
 }
 & "$dest\restore.ps1" -TestCopy
 foreach($f in @('manifest.json','src\background.js')){
  if((Get-FileHash -LiteralPath "$Extension\$f").Hash -ne $meta.Original[$f]){throw 'Restore failed'}
 }
 if(Test-Path -LiteralPath "$Extension\intent"){throw 'Residual browser files'}
 'PASS isolated extension restore'
} else {'Installed for current user. Reload this extension only.'}
