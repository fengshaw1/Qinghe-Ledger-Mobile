param([switch]$Ui,[switch]$Link)
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$cache=Join-Path $PSScriptRoot '.cache'
New-Item -ItemType Directory -Force -Path $cache,"$cache/classes" | Out-Null
function Get-TestJar([string]$Name,[string]$Path,[string]$Checksum){
    $target="$cache/$Name.jar"
    if(!(Test-Path $target)){
        if(Test-Path "../tooling/$Name.jar"){Copy-Item -LiteralPath "../tooling/$Name.jar" -Destination $target}
        else{Invoke-WebRequest -Uri "https://repo.maven.apache.org/maven2/$Path" -OutFile $target}
    }
    if((Get-FileHash -Algorithm SHA256 -LiteralPath $target).Hash -ne $Checksum){throw "Unexpected hash for $Name"}
}
Get-TestJar 'json' 'org/json/json/20240303/json-20240303.jar' '3CF6CD6892E32E2B4C1C39E0F52F5248A2F5B37646FDFBB79A66B46B618414ED'
Get-TestJar 'sqlite' 'org/xerial/sqlite-jdbc/3.42.0.0/sqlite-jdbc-3.42.0.0.jar' '53174D76087BB73CC29DB9C02766FB921FD7FC652F7952F3609E0018E3DD5DED'
$src='../app/src/main/java/cn/qinghe/ledger'
 $libraries="$cache/*;../app/libs/*"
javac.exe -encoding UTF-8 --release 11 -cp $libraries -d "$cache/classes" "$src/Ledger.java" "$src/Backup.java" "$src/Archive.java" "$src/DeskProtocol.java" "$src/DeskLink.java" "$src/DesktopReads.java" "$src/QrReader.java" Check.java RestoreChecks.java DeskChecks.java
if($LASTEXITCODE -ne 0){throw 'Test compile failed'}
java.exe '-Dfile.encoding=UTF-8' -cp "$cache/classes;$cache/*" cn.qinghe.ledger.Check
if($LASTEXITCODE -ne 0){throw 'Core tests failed'}
java.exe '-Dfile.encoding=UTF-8' -cp "$cache/classes;$libraries" cn.qinghe.ledger.DeskChecks
if($LASTEXITCODE -ne 0){throw 'Pairing tests failed'}
if($Link){
    node.exe desk-loopback.cjs
    if($LASTEXITCODE -ne 0){throw 'Loopback tests failed'}
}
if($Ui){
    node.exe ui.cjs
    if($LASTEXITCODE -ne 0){throw 'UI tests failed'}
}
