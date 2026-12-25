param(
    # Backend address: local demo http://127.0.0.1:8010 ; cloud build https://<your-domain>
    [string]$Base = 'http://127.0.0.1:8010',
    # Access token (matches server side MEALLOOP_TOKEN): empty = no X-MealLoop-Token header
    [string]$Token = '',
    # Output apk file name (relative to this directory)
    [string]$Out = 'MealLoop-debug.apk',
    # Lock down cleartext: manifest usesCleartextTraffic true -> false (auto when Base is https)
    [switch]$StrictCleartext,
    # Keep previous build artifacts (do not clean the build directory)
    [switch]$NoClean
)

$ErrorActionPreference = 'Stop'

$SDK = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $HOME 'Tools\android-sdk' }
$BT = Join-Path $SDK 'build-tools\35.0.0'
$AJ = Join-Path $SDK 'platforms\android-34\android.jar'
$proj0 = Split-Path -Parent $MyInvocation.MyCommand.Path

# https needs no cleartext channel: explicit -StrictCleartext OR https base, either one locks it down
$strict = $StrictCleartext.IsPresent -or $Base.ToLower().StartsWith('https://')

# aapt2 chokes on non-ASCII paths -> build from a temporary drive mapping
if (Test-Path 'M:\') { subst M: /D 2>$null | Out-Null }
subst M: $proj0
$proj = 'M:\'
$build = Join-Path $proj 'build'

# clean previous build artifacts via recycle bin (no permanent delete)
if (-not $NoClean -and (Test-Path (Join-Path $proj0 'build'))) {
    Add-Type -AssemblyName Microsoft.VisualBasic
    [Microsoft.VisualBasic.FileIO.FileSystem]::DeleteDirectory(
        (Join-Path $proj0 'build'), 'OnlyErrorDialogs', 'SendToRecycleBin')
}
New-Item -ItemType Directory -Force -Path (Join-Path $build 'classes'), (Join-Path $build 'dex'), (Join-Path $build 'gen') | Out-Null

# ---- build time constants: BuildConfig.java (no fixed value lives in the source tree) ----
Write-Host '0/6 generate BuildConfig'
$genPkg = Join-Path $build 'gen\com\mealloop\app'
New-Item -ItemType Directory -Force -Path $genPkg | Out-Null

function ConvertTo-JavaLiteral([string]$s) {
    if ($null -eq $s) { return '' }
    return $s.Replace('\', '\\').Replace('"', '\"')
}

$baseLit = ConvertTo-JavaLiteral $Base
$tokenLit = ConvertTo-JavaLiteral $Token
$buildConfig = @"
package com.mealloop.app;

/** Generated at build time, do not edit: values come from build-apk.ps1 -Base / -Token. */
public final class BuildConfig {
    public static final String BASE = "$baseLit";
    public static final String TOKEN = "$tokenLit";
}
"@
# write UTF-8 without BOM: javac -encoding UTF-8 rejects a BOM
[System.IO.File]::WriteAllText(
    (Join-Path $genPkg 'BuildConfig.java'), $buildConfig, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "     BASE=$Base  TOKEN=$(if ($Token) { '<set>' } else { '<empty>' })"

# ---- manifest copy: only the copy is changed, source tree manifest stays untouched ----
$manifestText = Get-Content -Raw -LiteralPath (Join-Path $proj0 'AndroidManifest.xml') -Encoding UTF8
if ($strict) {
    $manifestText = $manifestText -replace 'android:usesCleartextTraffic\s*=\s*"true"', 'android:usesCleartextTraffic="false"'
}
$manifestBuild = Join-Path $build 'AndroidManifest.build.xml'
[System.IO.File]::WriteAllText($manifestBuild, $manifestText, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "     usesCleartextTraffic=$(if ($strict) { 'false' } else { 'true' })"

Write-Host '1/6 aapt2 compile'
& (Join-Path $BT 'aapt2.exe') compile --dir (Join-Path $proj 'res') -o (Join-Path $build 'res.zip')

Write-Host '2/6 aapt2 link'
& (Join-Path $BT 'aapt2.exe') link -o (Join-Path $build 'base.apk') -I $AJ `
    --manifest $manifestBuild -R (Join-Path $build 'res.zip') `
    -A 'M:/assets' `
    --java (Join-Path $build 'gen') --min-sdk-version 24 --target-sdk-version 34 `
    --auto-add-overlay --version-code 1 --version-name 1.0

Write-Host '3/6 javac'
$javas = @(Get-ChildItem (Join-Path $proj 'java') -Recurse -Filter *.java | ForEach-Object { $_.FullName })
# build/gen holds the aapt2 generated R.java and the BuildConfig.java made above: compile both
$javas += @(Get-ChildItem (Join-Path $build 'gen') -Recurse -Filter *.java | ForEach-Object { $_.FullName })
& javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $AJ -d (Join-Path $build 'classes') $javas
if ($LASTEXITCODE -ne 0) { subst M: /D 2>$null | Out-Null; throw 'javac failed' }

Write-Host '4/6 d8'
& jar cf (Join-Path $build 'classes.jar') -C (Join-Path $build 'classes') .
& (Join-Path $BT 'd8.bat') --lib $AJ --min-api 24 --output (Join-Path $build 'dex') (Join-Path $build 'classes.jar')
if ($LASTEXITCODE -ne 0) { subst M: /D 2>$null | Out-Null; throw 'd8 failed' }

Write-Host '5/6 package dex'
python (Join-Path $proj 'tools\fix_apk.py') (Join-Path $build 'base.apk') (Join-Path $build 'unsigned.apk') (Join-Path $build 'dex\classes.dex')
if ($LASTEXITCODE -ne 0) { subst M: /D 2>$null | Out-Null; throw 'package failed' }

Write-Host '6/6 sign'
$ks = Join-Path $proj 'debug.keystore'
if (-not (Test-Path $ks)) {
    & keytool -genkeypair -v -keystore $ks -storepass android -alias androiddebugkey `
        -keypass android -keyalg RSA -keysize 2048 -validity 10000 `
        -dname "CN=Android Debug,O=Android,C=US" 2>$null
}
& (Join-Path $BT 'apksigner.bat') sign --ks $ks --ks-pass pass:android --key-pass pass:android `
    --out (Join-Path $build 'signed.apk') (Join-Path $build 'unsigned.apk')
if ($LASTEXITCODE -ne 0) { subst M: /D 2>$null | Out-Null; throw 'sign failed' }
& (Join-Path $BT 'apksigner.bat') verify --verbose (Join-Path $build 'signed.apk')
if ($LASTEXITCODE -ne 0) { subst M: /D 2>$null | Out-Null; throw 'verify failed' }

# copy signed apk back to the real (non-ASCII) path
$outReal = Join-Path $proj0 $Out
$outDir = Split-Path -Parent $outReal
if ($outDir -and -not (Test-Path $outDir)) { New-Item -ItemType Directory -Force -Path $outDir | Out-Null }
Copy-Item (Join-Path $build 'signed.apk') $outReal -Force
subst M: /D 2>$null | Out-Null

Write-Host "APK: $outReal"
Get-Item $outReal | Select-Object FullName, Length, LastWriteTime
