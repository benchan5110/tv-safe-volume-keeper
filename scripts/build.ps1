#Requires -Version 7.0
<#
  音量守衛 v3.4 — 無 Gradle 直接出 APK
  用法：
    .\scripts\build.ps1
    .\scripts\build.ps1 -Keystore "D:\path\debug.jks"
  注意：-OutDir 會被整份刪除重建；若 keystore 放在 out\ 內會先自動備份再還原。
#>
param(
    [string]$AndroidSdk = "C:\Users\chank\Doubao\chats\2026-12-21\new-chat-1\tools\android-sdk",
    [string]$BuildToolsVersion = "34.0.0",
    [string]$Platform = "android-34",
    [string]$MinSdk = "21",
    [string]$Keystore = "",
    [string]$KsAlias = "tvkey",
    [string]$KsPass = "tv123456",
    [string]$OutDir = "",
    [string]$JdkHome = "C:\Users\chank\Doubao\chats\2026-12-21\new-chat-1\tools\jdk17",
    [string]$Variant = "v3.4"
)

$ErrorActionPreference = "Stop"

$RepoRoot = Split-Path -Parent $PSScriptRoot
$AppDir = Join-Path $RepoRoot "app"
if (-not $OutDir) { $OutDir = Join-Path $RepoRoot "out" }

$BuildTools = Join-Path $AndroidSdk "build-tools\$BuildToolsVersion"
$AndroidJar = Join-Path $AndroidSdk "platforms\$Platform\android.jar"
foreach ($p in @($BuildTools, $AndroidJar)) {
    if (-not (Test-Path $p)) { throw "Missing SDK component: $p" }
}

$Aapt2     = Join-Path $BuildTools "aapt2.exe"
$D8        = Join-Path $BuildTools "d8.bat"
$ZipAlign  = Join-Path $BuildTools "zipalign.exe"
$ApkSigner = Join-Path $BuildTools "apksigner.bat"

$Javac    = Join-Path $JdkHome "bin\javac.exe"
$Keytool  = Join-Path $JdkHome "bin\keytool.exe"
if (-not (Test-Path $Javac)) { throw "Missing JDK: $Javac (use -JdkHome)" }
$env:JAVA_HOME = $JdkHome

# 若 keystore 就係放在 OutDir 內，先備份到 temp，否則下一步 Remove-Item 會連簽名金鑰一齊刪掉
$KsBackup = ""
if ($Keystore -and (Test-Path -LiteralPath $Keystore)) {
    $ksFull = [System.IO.Path]::GetFullPath($Keystore)
    $outFull = [System.IO.Path]::GetFullPath($OutDir).TrimEnd('\') + '\'
    if ($ksFull.StartsWith($outFull, [System.StringComparison]::OrdinalIgnoreCase)) {
        $KsBackup = Join-Path $env:TEMP ("ksbackup-" + [guid]::NewGuid().ToString("N") + ".jks")
        Copy-Item -LiteralPath $ksFull -Destination $KsBackup -Force
        Write-Host "   keystore 在 OutDir 內，已備份到 $KsBackup" -ForegroundColor Yellow
    }
}

if (Test-Path $OutDir) { Remove-Item -LiteralPath $OutDir -Recurse -Force }
foreach ($d in @("flat", "gen", "classes", "dex")) {
    New-Item -ItemType Directory -Path (Join-Path $OutDir $d) -Force | Out-Null
}

if ($KsBackup -and (Test-Path -LiteralPath $KsBackup)) {
    Copy-Item -LiteralPath $KsBackup -Destination $Keystore -Force
    Remove-Item -LiteralPath $KsBackup -Force
    Write-Host "   keystore 已還原到 $Keystore" -ForegroundColor Yellow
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

$final = Join-Path $OutDir "音量守衛-$Variant.apk"
& $ApkSigner sign --ks $Keystore --ks-key-alias $KsAlias --ks-pass "pass:$KsPass" --key-pass "pass:$KsPass" `
    --out $final (Join-Path $OutDir "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }

Write-Host ""
Write-Host "OK -> $final" -ForegroundColor Green
Get-Item $final | Select-Object FullName, @{n = "KB"; e = { [math]::Round($_.Length / 1KB, 1) } }
