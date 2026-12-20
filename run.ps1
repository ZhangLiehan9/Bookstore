param([ValidateSet('init','web','admin','check')][string]$Mode='web')
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
if(!$env:DB_USER){$env:DB_USER='root'}
if(!$env:DB_HOST){$env:DB_HOST='localhost:3306'}
function Find-Jdk17{
 $cands=New-Object 'System.Collections.Generic.List[string]'
 if($env:JAVA_HOME){$cands.Add((Join-Path $env:JAVA_HOME 'bin\javac.exe'))}
 $cmd=Get-Command javac -ErrorAction SilentlyContinue
 if($cmd){$cands.Add($cmd.Source)}
 foreach($root in @('D:\idea','C:\Program Files\JetBrains','C:\Program Files\Java','D:\java')){
  if(Test-Path $root){Get-ChildItem -Path $root -Filter javac.exe -Recurse -ErrorAction SilentlyContinue | ForEach-Object{$cands.Add($_.FullName)}}
 }
 foreach($c in $cands){
  if(!(Test-Path $c)){continue}
  $v=& $c -version 2>&1|Out-String
  $m=[regex]::Match($v,'javac\s+(\d+)')
  if($m.Success -and [int]$m.Groups[1].Value -ge 17){return (Split-Path (Split-Path $c -Parent) -Parent)}
 }
 throw '未找到 JDK 17+，请安装后设置 JAVA_HOME'
}
$jdk=Find-Jdk17
$javac=Join-Path $jdk 'bin\javac.exe'
$java=Join-Path $jdk 'bin\java.exe'
Write-Host "使用 JDK: $jdk"
if($Mode -eq 'init'){
 $server,$port=$env:DB_HOST.Split(':')
 $mysql='C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
 if(!(Test-Path $mysql)){$mysql='mysql.exe'}
 if($null -ne $env:DB_PASS){$env:MYSQL_PWD=$env:DB_PASS}
 $pw=if($null -ne $env:DB_PASS){@()}else{@('-p')}
 & $mysql --default-character-set=utf8mb4 -h $server -P $port -u $env:DB_USER @pw -e 'source schema.sql'
 exit $LASTEXITCODE
}
$jar="$HOME\.m2\repository\com\mysql\mysql-connector-j\8.3.0\mysql-connector-j-8.3.0.jar"
if(!(Test-Path $jar)){mvn dependency:get '-Dartifact=com.mysql:mysql-connector-j:8.3.0'}
if(!(Test-Path $jar)){throw 'Connector/J missing'}
if($null -eq $env:DB_PASS){$env:DB_PASS=[Net.NetworkCredential]::new('',(Read-Host 'MySQL password' -AsSecureString)).Password}
& $javac -encoding UTF-8 Store.java Check.java
if($LASTEXITCODE){exit $LASTEXITCODE}
if($Mode -eq 'check'){& $java -cp ".;$jar" Check}
else{& $java -cp ".;$jar" Store $Mode}
