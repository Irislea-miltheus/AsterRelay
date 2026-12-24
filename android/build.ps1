param([string]$Sdk="$PSScriptRoot/../local/android-sdk",[string]$Jdk=$env:JAVA_HOME)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$bt=(Get-ChildItem "$Sdk/build-tools" -Directory |Where-Object {Test-Path "$($_.FullName)/aapt2.exe"}|Sort-Object Name -Descending|Select-Object -First 1).FullName
$lib="$Sdk/platforms/android-36/android.jar"
$w="$root/local/android-build"
$k="$w/asterrelay-debug.jks"
$dest="$root/dist/AsterRelay-Android-v0.3.apk"
$java="$Jdk/bin/java.exe"
function Assert-BuildStep {if($LASTEXITCODE -ne 0){throw "Build failed ($LASTEXITCODE)"}}
if(!(Test-Path $lib) -or !(Test-Path $java)){throw 'Set Sdk and Jdk paths'}
New-Item -ItemType Directory -Force $w,"$root/dist"|Out-Null
$tmp=New-Item -ItemType Directory "$w/$([guid]::NewGuid())"
Push-Location $tmp.FullName
try {
New-Item -ItemType Directory classes,test|Out-Null
$src="$PSScriptRoot/src/cn/irislea/asterrelay"
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d test "$src/Terminal.java" "$src/Protocol.java" "$src/Reconnect.java" "$PSScriptRoot/test/ProtocolTest.java"
Assert-BuildStep
& $java -ea -cp test cn.irislea.asterrelay.ProtocolTest
Assert-BuildStep
& "$bt/aapt2.exe" compile --dir "$PSScriptRoot/res" -o res.zip
Assert-BuildStep
& "$bt/aapt2.exe" link -I $lib --manifest "$PSScriptRoot/AndroidManifest.xml" -o raw.apk res.zip
Assert-BuildStep
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -cp $lib -d classes "$src/Terminal.java" "$src/Protocol.java" "$src/Reconnect.java" "$src/MainActivity.java"
Assert-BuildStep
& "$Jdk/bin/jar.exe" cf code.jar -C classes .
Assert-BuildStep
& $java -cp "$bt/lib/d8.jar" com.android.tools.r8.D8 --lib $lib --min-api 26 --output . code.jar
Assert-BuildStep
& "$Jdk/bin/jar.exe" uf raw.apk classes.dex
Assert-BuildStep
& "$bt/zipalign.exe" -f 4 raw.apk aligned.apk
Assert-BuildStep
if(!(Test-Path $k)){
 & "$Jdk/bin/keytool.exe" -genkeypair -keystore $k -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=AsterRelay Debug"
 Assert-BuildStep
}
& $java -jar "$bt/lib/apksigner.jar" sign --ks $k --ks-pass pass:android --out result.apk aligned.apk
Assert-BuildStep
& $java -jar "$bt/lib/apksigner.jar" verify --verbose result.apk
Assert-BuildStep
& "$bt/zipalign.exe" -c 4 result.apk
Assert-BuildStep
& "$bt/aapt2.exe" dump badging result.apk | Select-String 'package:|sdkVersion|uses-permission|launchable-activity'
Assert-BuildStep
Copy-Item result.apk $dest -Force
Get-FileHash $dest
} finally {Pop-Location}
