param(
    [string]$SdkRoot,
    [string]$JdkRoot = $env:JAVA_HOME
)

$ErrorActionPreference = 'Stop'

function Invoke-Native($Program, $Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "$Program exited with code $LASTEXITCODE"
    }
}

if (!$SdkRoot) {
    $candidates = @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME,
        (Join-Path $env:LOCALAPPDATA 'Android\Sdk'))
    $SdkRoot = $candidates | Where-Object { $_ -and (Test-Path -LiteralPath $_ -PathType Container) } |
        Select-Object -First 1
}
if (!$SdkRoot -or !(Test-Path -LiteralPath $SdkRoot -PathType Container)) {
    throw 'Set ANDROID_SDK_ROOT or pass -SdkRoot with the Android SDK path.'
}
if (!$JdkRoot -or !(Test-Path -LiteralPath (Join-Path $JdkRoot 'bin\javac.exe') -PathType Leaf)) {
    throw 'Set JAVA_HOME or pass -JdkRoot with the JDK 17 path.'
}

$sdk = (Resolve-Path -LiteralPath $SdkRoot).Path
$jdk = Join-Path (Resolve-Path -LiteralPath $JdkRoot).Path 'bin'
$tools = Join-Path $sdk 'build-tools\36.0.0'
$androidJar = Join-Path $sdk 'platforms\android-35\android.jar'
if (!(Test-Path -LiteralPath $androidJar -PathType Leaf) -or
        !(Test-Path -LiteralPath "$tools\aapt2.exe" -PathType Leaf)) {
    throw 'Install Android SDK Platform 35 and Android SDK Build-Tools 36.0.0.'
}

$build = (New-Item -ItemType Directory -Force (Join-Path $PSScriptRoot 'build')).FullName
$classes = (New-Item -ItemType Directory -Force "$build\classes").FullName
$dex = (New-Item -ItemType Directory -Force "$build\dex").FullName
$generated = (New-Item -ItemType Directory -Force "$build\generated").FullName
$deps = (New-Item -ItemType Directory -Force (Join-Path $PSScriptRoot 'deps')).FullName
$zxing = Join-Path $deps 'zxing-core-3.5.4.jar'
$zxingHash = '71DE5D89341B5FCF5DD89DA7F44E84D825D0E084CDF3EC77C9ABE26B0F0CEB13'
if (!(Test-Path -LiteralPath $zxing -PathType Leaf) -or
        (Get-FileHash -LiteralPath $zxing -Algorithm SHA256).Hash -ne $zxingHash) {
    $download = "$zxing.download"
    Invoke-WebRequest -UseBasicParsing -Uri 'https://repo.maven.apache.org/maven2/com/google/zxing/core/3.5.4/core-3.5.4.jar' -OutFile $download
    if ((Get-FileHash -LiteralPath $download -Algorithm SHA256).Hash -ne $zxingHash) {
        throw 'ZXing Core download did not match the expected SHA-256.'
    }
    Move-Item -LiteralPath $download -Destination $zxing -Force
}

$resources = Join-Path $PSScriptRoot 'res'
$assets = Join-Path $PSScriptRoot 'assets'
$source = Join-Path $PSScriptRoot 'src'
$manifest = Join-Path $PSScriptRoot 'AndroidManifest.xml'
$apk = Join-Path $build 'qr-text.apk'
$debugStore = Join-Path $build 'debug.keystore'

Invoke-Native "$tools\aapt2.exe" @('compile', '--dir', $resources, '-o', "$build\resources.zip")
Invoke-Native "$tools\aapt2.exe" @('link', '-I', $androidJar, '--manifest', $manifest,
    '--java', $generated, '-A', $assets, '-o', "$build\unsigned.apk", "$build\resources.zip")
$sources = Get-ChildItem -LiteralPath $source,$generated -Recurse -Filter *.java |
    Select-Object -ExpandProperty FullName
Invoke-Native "$jdk\javac.exe" (@('--release', '8', '-encoding', 'UTF-8', '-cp',
    "$androidJar;$zxing", '-d', $classes) + $sources)
Invoke-Native "$jdk\jar.exe" @('cf', "$build\app-classes.jar", '-C', $classes, '.')
Invoke-Native "$tools\d8.bat" @('--release', '--min-api', '23', '--lib', $androidJar,
    '--output', $dex, "$build\app-classes.jar", $zxing)
Invoke-Native "$jdk\jar.exe" @('uf', "$build\unsigned.apk", '-C', $dex, 'classes.dex')
Invoke-Native "$tools\zipalign.exe" @('-f', '4', "$build\unsigned.apk", "$build\aligned.apk")

if (!(Test-Path -LiteralPath $debugStore -PathType Leaf)) {
    Invoke-Native "$jdk\keytool.exe" @('-genkeypair', '-keystore', $debugStore, '-storetype', 'PKCS12',
        '-storepass', 'android', '-alias', 'androiddebugkey', '-keyalg', 'RSA', '-keysize', '2048',
        '-validity', '10000', '-dname', 'CN=Android Debug')
}
Invoke-Native "$tools\apksigner.bat" @('sign', '--ks', $debugStore, '--ks-pass', 'pass:android',
    '--v4-signing-enabled', 'false', '--out', $apk, "$build\aligned.apk")
Invoke-Native "$tools\apksigner.bat" @('verify', $apk)
Invoke-Native "$tools\zipalign.exe" @('-c', '4', $apk)
Write-Output "APK: $apk"
