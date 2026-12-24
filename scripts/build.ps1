#Requires -Version 7.0
<#
.SYNOPSIS
    Build 音量守衛 (Safe Volume Keeper) APK without Gradle.

.EXAMPLE
    .\scripts\build.ps1 -AndroidSdk "C:\Users\me\AppData\Local\Android\Sdk"

.EXAMPLE
    # sign with your own keystore
    .\scripts\build.ps1 -AndroidSdk "D:\sdk" -Keystore "D:\my.jks" -KsAlias mykey -KsPass secret
#>
param(
    [string]$AndroidSdk = $env:ANDROID_HOME,
    [string]$BuildToolsVersion = "34.0.0",
    [string]$Platform = "android-34",
    [string]$MinSdk = "21",

    [string]$Keystore = "",
    [string]$KsAlias = "tvkey",
    [string]$KsPass = "tv123456",
    [string]$OutDir = ""
)

$ErrorActionPreference = "Stop"

if (-not $AndroidSdk) {
    $guess = @(
        "$env:LOCALAPPDATA\Android\Sdk",
        "C:\Android\Sdk",
        "$env:ANDROID_SDK_ROOT"
    ) | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
    if (-not $guess) { throw "Android SDK not found. Pass -AndroidSdk <path> or set ANDROID_HOME." }
    $AndroidSdk = $guess
}

$RepoRoot = Split-Path -Parent $PSScriptRoot
$AppDir = Join-Path $RepoRoot "app"
if (-not $OutDir) { $OutDir = Join-Path $RepoRoot "out" }

$BuildTools = Join-Path $AndroidSdk "build-tools\$BuildToolsVersion"
$AndroidJar = Join-Path $AndroidSdk "platforms\$Platform\android.jar"

foreach ($p in @($BuildTools, $AndroidJar)) {
    if (-not (Test-Path $p)) { throw "Missing SDK component: $p" }
}

$Aapt2 = Join-Path $BuildTools "aapt2.exe"
$D8 = Join-Path $BuildTools "d8.bat"
$ZipAlign = Join-Path $BuildTools "zipalign.exe"
$ApkSigner = Join-Path $BuildTools "apksigner.bat"

$Javac = (Get-Command javac -ErrorAction SilentlyContinue).Source
$Keytool = (Get-Command keytool -ErrorAction SilentlyContinue).Source
if (-not $Javac -or -not $Keytool) {
    if ($env:JAVA_HOME) {
        $Javac = Join-Path $env:JAVA_HOME "bin\javac.exe"
        $Keytool = Join-Path $env:JAVA_HOME "bin\keytool.exe"
    }
}
if (-not (Test-Path $Javac)) { throw "javac not found. Install a JDK 17 and/or set JAVA_HOME." }
$env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent $Javac)

if (Test-Path $OutDir) { Remove-Item -LiteralPath $OutDir -Recurse -Force }
foreach ($d in @("flat", "gen", "classes", "dex")) {
    New-Item -ItemType Directory -Path (Join-Path $OutDir $d) -Force | Out-Null
}

Write-Host "== [1/6] aapt2 compile ==" -ForegroundColor Cyan
& $Aapt2 compile --dir (Join-Path $AppDir "res") -o (Join-Path $OutDir "flat")
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "== [2/6] aapt2 link ==" -ForegroundColor Cyan
$flats = Get-ChildItem -Path (Join-Path $OutDir "flat") -Recurse -Filter *.flat | ForEach-Object { $_.FullName }
& $Aapt2 link -o (Join-Path $OutDir "base.apk") -I $AndroidJar `
    --manifest (Join-Path $AppDir "AndroidManifest.xml") `
    --java (Join-Path $OutDir "gen") --auto-add-overlay @flats
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "== [3/6] javac ==" -ForegroundColor Cyan
$sources = @()
$sources += Get-ChildItem -Path (Join-Path $OutDir "gen") -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$sources += Get-ChildItem -Path (Join-Path $AppDir "src") -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& $Javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $AndroidJar -classpath $AndroidJar `
    -d (Join-Path $OutDir "classes") @sources
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "== [4/6] d8 ==" -ForegroundColor Cyan
$classFiles = Get-ChildItem -Path (Join-Path $OutDir "classes") -Recurse -Filter *.class | ForEach-Object { $_.FullName }
& $D8 --lib $AndroidJar --min-api $MinSdk --release --output (Join-Path $OutDir "dex") @classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "== [5/6] pack classes.dex ==" -ForegroundColor Cyan
Add-Type -AssemblyName System.IO.Compression.FileSystem
$apkPath = Join-Path $OutDir "base.apk"
$zip = [System.IO.Compression.ZipFile]::Open($apkPath, [System.IO.Compression.ZipArchiveMode]::Update)
$existing = $zip.GetEntry("classes.dex")
if ($existing) { $existing.Delete() }
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
    $zip, (Join-Path $OutDir "dex\classes.dex"), "classes.dex",
    [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
$zip.Dispose()

Write-Host "== [6/6] zipalign + sign ==" -ForegroundColor Cyan
& $ZipAlign -f 4 $apkPath (Join-Path $OutDir "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

if (-not $Keystore) {
    $Keystore = Join-Path $OutDir "debug.jks"
    Write-Host "   no keystore given, generating a throwaway one at $Keystore" -ForegroundColor Yellow
}
if (-not (Test-Path $Keystore)) {
    & $Keytool -genkeypair -v -keystore $Keystore -alias $KsAlias -keyalg RSA -keysize 2048 `
        -validity 10950 -storepass $KsPass -keypass $KsPass `
        -dname "CN=TV Safe Volume, OU=Home, O=Home, L=HK, S=HK, C=HK"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

$final = Join-Path $OutDir "音量守衛.apk"
& $ApkSigner sign --ks $Keystore --ks-key-alias $KsAlias --ks-pass "pass:$KsPass" --key-pass "pass:$KsPass" `
    --out $final (Join-Path $OutDir "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }

Write-Host ""
Write-Host "OK -> $final" -ForegroundColor Green
Get-Item $final | Select-Object FullName, @{n = "KB"; e = { [math]::Round($_.Length / 1KB, 1) } }
