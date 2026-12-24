#Requires -Version 7.0
<#
.SYNOPSIS
    Build 音量守衛 / Volume Guard APK without Gradle.

.DESCRIPTION
    Compiles resources with aapt2, sources with javac, dexes with d8, then
    zipaligns and signs with apksigner. Needs build-tools 34.0.0 + platform
    android-34 + JDK 17.

.NOTES
    aapt2 cannot handle non-ASCII paths. Keep the project in an ASCII path
    (e.g. C:\tsv_build) before building, otherwise aapt2 fails with
    "failed to open directory".

.EXAMPLE
    .\scripts\build.ps1

.EXAMPLE
    .\scripts\build.ps1 -AndroidSdk "D:\sdk" -JdkHome "C:\jdk17" -Keystore ".\out\debug.jks"
#>
param(
    [string]$AndroidSdk = "",
    [string]$JdkHome = "",
    [string]$BuildToolsVersion = "34.0.0",
    [string]$Platform = "android-34",
    [string]$MinSdk = "21",

    [string]$Keystore = "",
    [string]$KsAlias = "tvkey",
    [string]$KsPass = "tv123456",
    [string]$OutDir = "",
    [string]$ApkName = "VolumeGuard-v3.0.apk"
)

$ErrorActionPreference = "Stop"

if (-not $AndroidSdk) {
    foreach ($c in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT,
            "$env:LOCALAPPDATA\Android\Sdk", "C:\Android\Sdk")) {
        if ($c -and (Test-Path -LiteralPath $c)) { $AndroidSdk = $c; break }
    }
}
if (-not $AndroidSdk) {
    throw "Android SDK not found. Pass -AndroidSdk <path> or set ANDROID_HOME."
}

if (-not $JdkHome) {
    if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME "bin\javac.exe"))) {
        $JdkHome = $env:JAVA_HOME
    } else {
        $javac = (Get-Command javac -ErrorAction SilentlyContinue).Source
        if ($javac) { $JdkHome = Split-Path -Parent (Split-Path -Parent $javac) }
    }
}
if (-not $JdkHome -or -not (Test-Path -LiteralPath (Join-Path $JdkHome "bin\javac.exe"))) {
    throw "JDK 17 not found. Pass -JdkHome <path> or set JAVA_HOME."
}

$RepoRoot = Split-Path -Parent $PSScriptRoot
$AppDir = Join-Path $RepoRoot "app"
if (-not $OutDir) { $OutDir = Join-Path $RepoRoot "out" }

$BuildTools = Join-Path $AndroidSdk "build-tools\$BuildToolsVersion"
$AndroidJar = Join-Path $AndroidSdk "platforms\$Platform\android.jar"
foreach ($p in @($BuildTools, $AndroidJar)) {
    if (-not (Test-Path -LiteralPath $p)) { throw "Missing SDK component: $p" }
}

$Aapt2     = Join-Path $BuildTools "aapt2.exe"
$D8        = Join-Path $BuildTools "d8.bat"
$ZipAlign  = Join-Path $BuildTools "zipalign.exe"
$ApkSigner = Join-Path $BuildTools "apksigner.bat"
$Javac     = Join-Path $JdkHome "bin\javac.exe"
$Keytool   = Join-Path $JdkHome "bin\keytool.exe"
$env:JAVA_HOME = $JdkHome

$OutFull = [System.IO.Path]::GetFullPath($OutDir)
if ((Test-Path -LiteralPath $OutFull) -and $OutFull -ne [System.IO.Path]::GetPathRoot($OutFull)) {
    Remove-Item -LiteralPath $OutFull -Recurse -Force
}
foreach ($d in @("flat", "gen", "classes", "dex")) {
    New-Item -ItemType Directory -Path (Join-Path $OutFull $d) -Force | Out-Null
}

Write-Host "== [1/6] aapt2 compile ==" -ForegroundColor Cyan
& $Aapt2 compile --dir (Join-Path $AppDir "res") -o (Join-Path $OutFull "flat")
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "== [2/6] aapt2 link ==" -ForegroundColor Cyan
$flats = Get-ChildItem -Path (Join-Path $OutFull "flat") -Recurse -Filter *.flat | ForEach-Object { $_.FullName }
& $Aapt2 link -o (Join-Path $OutFull "base.apk") -I $AndroidJar `
    --manifest (Join-Path $AppDir "AndroidManifest.xml") `
    --java (Join-Path $OutFull "gen") --auto-add-overlay @flats
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "== [3/6] javac ==" -ForegroundColor Cyan
$sources = @()
$sources += Get-ChildItem -Path (Join-Path $OutFull "gen") -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$sources += Get-ChildItem -Path (Join-Path $AppDir "src") -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& $Javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $AndroidJar -classpath $AndroidJar `
    -d (Join-Path $OutFull "classes") @sources
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "== [4/6] d8 ==" -ForegroundColor Cyan
$classFiles = Get-ChildItem -Path (Join-Path $OutFull "classes") -Recurse -Filter *.class | ForEach-Object { $_.FullName }
& $D8 --lib $AndroidJar --min-api $MinSdk --release --output (Join-Path $OutFull "dex") @classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "== [5/6] pack classes.dex ==" -ForegroundColor Cyan
Add-Type -AssemblyName System.IO.Compression.FileSystem
$apkPath = Join-Path $OutFull "base.apk"
$zip = [System.IO.Compression.ZipFile]::Open($apkPath, [System.IO.Compression.ZipArchiveMode]::Update)
$existing = $zip.GetEntry("classes.dex")
if ($existing) { $existing.Delete() }
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
    $zip, (Join-Path $OutFull "dex\classes.dex"), "classes.dex",
    [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
$zip.Dispose()

Write-Host "== [6/6] zipalign + sign ==" -ForegroundColor Cyan
& $ZipAlign -f 4 $apkPath (Join-Path $OutFull "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

if (-not $Keystore) {
    $Keystore = Join-Path $OutFull "debug.jks"
    Write-Host "   no keystore given, using/generating $Keystore" -ForegroundColor Yellow
}
if (-not (Test-Path -LiteralPath $Keystore)) {
    & $Keytool -genkeypair -v -keystore $Keystore -alias $KsAlias -keyalg RSA -keysize 2048 `
        -validity 10950 -storepass $KsPass -keypass $KsPass `
        -dname "CN=TV Safe Volume, OU=Home, O=Home, L=HK, S=HK, C=HK"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

$final = Join-Path $OutFull $ApkName
& $ApkSigner sign --ks $Keystore --ks-key-alias $KsAlias --ks-pass "pass:$KsPass" --key-pass "pass:$KsPass" `
    --out $final (Join-Path $OutFull "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }

Write-Host ""
Write-Host "OK -> $final" -ForegroundColor Green
Get-Item $final | Select-Object FullName, @{n = "KB"; e = { [math]::Round($_.Length / 1KB, 1) } }
