param(
    [string]$Sdk=$env:ANDROID_HOME,
    [string]$Jdk=$env:JAVA_HOME,
    [string]$Platform,
    [string]$Tools
)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
if(!$Sdk -and !$Platform -and (Test-Path "$PSScriptRoot/tooling/platform.zip")){
    $local="$PSScriptRoot/build/sdk"
    New-Item -ItemType Directory -Force -Path $local | Out-Null
    if(!(Test-Path "$local/android-35/android.jar")){
        tar.exe -xf "$PSScriptRoot/tooling/platform.zip" -C $local
        if($LASTEXITCODE -ne 0){throw 'Cannot unpack SDK platform'}
    }
    if(!(Test-Path "$local/android-15/lib/d8.jar")){
        tar.exe -xf "$PSScriptRoot/tooling/tools.zip" -C $local
        if($LASTEXITCODE -ne 0){throw 'Cannot unpack SDK tools'}
    }
    $Platform="$local/android-35"
    $Tools="$local/android-15"
}
if(!$Sdk -and !$Platform){throw 'Pass -Sdk <Android SDK location> or set ANDROID_HOME.'}
if(!$Platform){$Platform=Join-Path $Sdk 'platforms/android-35'}
if(!$Tools){$Tools=Join-Path $Sdk 'build-tools/35.0.0'}
$android=Join-Path $Platform 'android.jar'
if(!(Test-Path $android) -or !(Test-Path "$Tools/lib/d8.jar")){throw 'Android SDK 35 + Build Tools 35 required'}
if(!$Jdk -and (Test-Path 'D:/idea/jbr/bin/javac.exe')){$Jdk='D:/idea/jbr'}
if(!$Jdk){throw 'Set JAVA_HOME to a JDK 17 installation'}
function Invoke-BuildStep([string]$Exe, [string[]]$Arguments) {
    & $Exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Exe failed ($LASTEXITCODE)" }
}
$src="app/src/main"
$out=Join-Path $PSScriptRoot 'build'
$tmp=Join-Path $out ([guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path "$tmp/classes","$tmp/dex","$PSScriptRoot/signing" | Out-Null
$manifest=(Get-Content -LiteralPath "$src/AndroidManifest.xml" -Raw -Encoding utf8).Replace('<manifest ', '<manifest package="cn.qinghe.ledger" ')
[IO.File]::WriteAllText("$tmp/AndroidManifest.xml",$manifest,[Text.UTF8Encoding]::new($false))
Invoke-BuildStep "$Tools/aapt2.exe" @('compile','--dir',"$src/res",'-o',"$tmp/res.zip")
Invoke-BuildStep "$Tools/aapt2.exe" @('link','--manifest',"$tmp/AndroidManifest.xml",'-I',$android,'-A',"$src/assets",'--min-sdk-version','29','--target-sdk-version','35','--version-code','5','--version-name','1.1.0','-o',"$tmp/app.apk","$tmp/res.zip")
$libs=(Get-ChildItem -LiteralPath "$PSScriptRoot/app/libs" -Filter '*.jar' | Sort-Object Name).FullName
if($libs.Count -ne 5){throw 'Expected five bundled scanner and network libraries'}
$files=(Get-ChildItem -Recurse -Path "$src/java" -Filter '*.java').FullName
Invoke-BuildStep "$Jdk/bin/javac.exe" (@('-encoding','UTF-8','--release','11','-classpath',($android+';'+($libs -join ';')),'-d',"$tmp/classes")+$files)
$jarExe=if(Test-Path "$Jdk/bin/jar.exe"){"$Jdk/bin/jar.exe"}else{(Get-Command jar.exe).Source}
Invoke-BuildStep $jarExe @("-J-Djava.io.tmpdir=$tmp",'cf',"$tmp/code.jar",'-C',"$tmp/classes",'.')
Invoke-BuildStep "$Jdk/bin/java.exe" (@('-cp',"$Tools/lib/d8.jar",'com.android.tools.r8.D8','--release','--lib',$android,'--min-api','29','--output',"$tmp/dex","$tmp/code.jar")+$libs)
Invoke-BuildStep $jarExe @("-J-Djava.io.tmpdir=$tmp",'uf',"$tmp/app.apk",'-C',"$tmp/dex",'classes.dex')
Invoke-BuildStep "$Tools/zipalign.exe" @('-f','4',"$tmp/app.apk","$tmp/aligned.apk")
$ks="$PSScriptRoot/signing/qinghe.p12"
$pw="$PSScriptRoot/signing/password.txt"
if (!(Test-Path -LiteralPath $ks)){
    if (Test-Path -LiteralPath $pw){throw 'Signing key missing. Restore the key before building an update.'}
    $bytes=New-Object byte[] 32
    $rng=[Security.Cryptography.RandomNumberGenerator]::Create()
    $rng.GetBytes($bytes)
    $rng.Dispose()
    [IO.File]::WriteAllText($pw,[Convert]::ToBase64String($bytes),[Text.UTF8Encoding]::new($false))
    Invoke-BuildStep "$Jdk/bin/keytool.exe" @('-genkeypair','-storetype','PKCS12','-keystore',$ks,'-storepass:file',$pw,'-keyalg','RSA','-keysize','3072','-alias','qinghe','-dname','CN=Qinghe Local','-validity','10950')
}
$apk="$out/Qinghe.apk"
Invoke-BuildStep "$Jdk/bin/java.exe" @('-jar',"$Tools/lib/apksigner.jar",'sign','--ks',$ks,'--ks-pass',"file:$pw",'--out',$apk,"$tmp/aligned.apk")
Invoke-BuildStep "$Jdk/bin/java.exe" @('-jar',"$Tools/lib/apksigner.jar",'verify','--verbose',$apk)
Invoke-BuildStep "$Tools/zipalign.exe" @('-c','4',$apk)
Write-Host "Signed APK: $apk"
