$ErrorActionPreference='Stop'
$dir=Join-Path $PSScriptRoot '..\..\.superpowers\rbx-build'
[void][IO.Directory]::CreateDirectory($dir)
$cs=Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
$sources=@(Get-ChildItem $PSScriptRoot -Filter '*.cs' | Where-Object Name -ne Tests.cs |ForEach-Object FullName)
$refs=@('/r:System.Windows.Forms.dll','/r:System.Drawing.dll','/r:System.Web.Extensions.dll','/r:System.Management.dll','/r:System.Security.dll')
& $cs /nologo /codepage:65001 /optimize+ /target:exe /main:Tests "/out:$dir\Tests.exe" $refs $sources "$PSScriptRoot\Tests.cs"
if($LASTEXITCODE){throw 'Test build failed'}
& "$dir\Tests.exe"
if($LASTEXITCODE){throw 'Tests failed'}
& $cs /nologo /codepage:65001 /optimize+ /target:winexe /main:Program "/out:$dir\TabGuardRoblox.exe" $refs $sources
if($LASTEXITCODE){throw 'Tray build failed'}
& $cs /nologo /codepage:65001 /optimize+ /target:exe /main:Program "/out:$dir\Probe.exe" $refs $sources
if($LASTEXITCODE){throw 'Probe build failed'}
