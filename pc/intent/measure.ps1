# Run after installation in PowerShell 7 with Chrome and Telegram quiet.
# All traffic here is synthetic, through the local native messaging executable.
# Working set includes shared pages. Private is committed memory, not private RSS.
$ErrorActionPreference='Stop'
$dir=Join-Path $env:LOCALAPPDATA 'TabGuardIntent'
$guard=Join-Path $dir TabGuardIntent.exe
function Get-GuardMemory{
  $ps=@(Get-Process -Name TabGuardIntent -ErrorAction SilentlyContinue|Where-Object Path -eq $guard)
  [pscustomobject]@{Count=$ps.Count;WS=[math]::Round((($ps|Measure-Object -Property WorkingSet64 -Sum).Sum/1MB),1);Private=[math]::Round((($ps|Measure-Object -Property PrivateMemorySize64 -Sum).Sum/1MB),1)}
}
function Invoke-GuardTest([string[]]$sample,[bool]$expected){
 $info=[Diagnostics.ProcessStartInfo]::new($guard,('chrome-extension://'+[IO.File]::ReadAllText((Join-Path $dir extension.id)).Trim()+'/'))
 $info.UseShellExecute=$false;$info.CreateNoWindow=$true;$info.RedirectStandardInput=$true;$info.RedirectStandardOutput=$true
 $bytes=[Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -InputObject @{lines=$sample} -Compress))
 $clock=[Diagnostics.Stopwatch]::StartNew()
 $proc=[Diagnostics.Process]::Start($info)
 $in=$proc.StandardInput.BaseStream
 $in.Write([BitConverter]::GetBytes($bytes.Length),0,4)
 $in.Write($bytes,0,$bytes.Length);$in.Flush()
 $samples=@()
 while(!$proc.HasExited -and $clock.ElapsedMilliseconds -lt 12000){
   $samples+=Get-GuardMemory
   Start-Sleep -Milliseconds 35
 }
 if(!$proc.HasExited -or $proc.ExitCode -ne 0){throw "Native message failure $($proc.ExitCode)"}
 $reader=[IO.BinaryReader]::new($proc.StandardOutput.BaseStream)
 $length=$reader.ReadInt32()
 if($length -lt 1 -or $length -gt 512){throw 'frame'}
 $result=[Text.Encoding]::UTF8.GetString($reader.ReadBytes($length))|ConvertFrom-Json
 $proc.Dispose()
 if(!$result.ready -or $result.block -ne $expected){throw "Expected $expected got $($result.block) ready=$($result.ready)"}
 [pscustomobject]@{Block=$result.block;Elapsed=$clock.ElapsedMilliseconds;MaxProcesses=($samples|Measure-Object -Property Count -Maximum).Maximum;WS=($samples|Measure-Object -Property WS -Maximum).Maximum;Private=($samples|Measure-Object -Property Private -Maximum).Maximum}
}
$timeout=[Diagnostics.Stopwatch]::StartNew()
while((Get-GuardMemory).Count -gt 1 -and $timeout.Elapsed.TotalSeconds -lt 80){Start-Sleep -Seconds 1}
if((Get-GuardMemory).Count -ne 1){throw 'No cold start'}
"Before";Get-GuardMemory |Format-Table
$results=@()
$results+=Invoke-GuardTest @('мокрая киска тгк') $true
$results+=Invoke-GuardTest @('рецепт яблочного пирога') $false
$results+=Invoke-GuardTest @('мокрая киска после купания') $false
$results+=Invoke-GuardTest @('хендай') $false
$results+=Invoke-GuardTest @('сегодня будет хорошая погода','афиша на завтра','новые серии любимого сериала') $false
$results+=Invoke-GuardTest @('хент манга тгк') $true
$results|Format-Table
"Resident";Get-GuardMemory|Format-Table
$t=[Diagnostics.Stopwatch]::StartNew()
do{
 Start-Sleep -Seconds 1;$current=Get-GuardMemory
 if($t.Elapsed.Seconds -in 10,30,55 -and $t.Elapsed.TotalSeconds -lt 60){"at $($t.Elapsed.Seconds) seconds";$current|Format-Table}
}while($current.Count -gt 1 -and $t.Elapsed.TotalSeconds -lt 75)
"After $([math]::Round($t.Elapsed.TotalSeconds,1))s";$current|Format-Table
if($current.Count -ne 1){throw 'Idle state not reached'}
Invoke-GuardTest @('прогноз погоды на понедельник') $false|Format-Table
Get-GuardMemory |Format-Table
