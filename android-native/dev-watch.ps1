param(
    [switch]$Preview,
    [switch]$NoInstall
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$adb = 'C:\Users\39007\Tools\android-sdk\platform-tools\adb.exe'
$scrcpy = 'C:\Users\39007\Tools\scrcpy\scrcpy.exe'
$apk = Join-Path $root 'MealLoop-debug.apk'
$manifest = Join-Path $root 'AndroidManifest.xml'
$watchDirs = @((Join-Path $root 'java'), (Join-Path $root 'res'), (Join-Path $root 'assets'))

if ($Preview -and (Test-Path $scrcpy)) {
    Start-Process -FilePath $scrcpy -ArgumentList '--max-size=900', '--no-audio', '--window-title=MealLoop preview'
}

$last = @{}
Write-Host 'watching java/ res/ assets/ and AndroidManifest.xml ... Ctrl+C to stop'
while ($true) {
    $changed = $false
    $files = @(Get-Item $manifest)
    foreach ($dir in $watchDirs) {
        if (Test-Path $dir) { $files += Get-ChildItem $dir -Recurse -File }
    }
    foreach ($f in $files) {
        $t = $f.LastWriteTimeUtc.Ticks
        if (-not $last.ContainsKey($f.FullName)) { $last[$f.FullName] = $t; continue }
        if ($last[$f.FullName] -ne $t) {
            $last[$f.FullName] = $t
            $changed = $true
        }
    }
    if ($changed) {
        Write-Host ("[{0}] change detected, rebuilding..." -f (Get-Date -Format 'HH:mm:ss'))
        try {
            & powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $root 'build-apk.ps1') -NoClean | Out-Host
            if ($LASTEXITCODE -ne 0) { throw 'build script failed' }
            if (-not $NoInstall) {
                & $adb install -r $apk | Out-Host
                & $adb shell am force-stop com.mealloop.app
                & $adb shell am start -n com.mealloop.app/.MainActivity | Out-Null
            }
            Write-Host 'reloaded on device.'
        } catch {
            Write-Host ("build failed: {0}" -f $_.Exception.Message) -ForegroundColor Red
        }
    }
    Start-Sleep -Milliseconds 700
}
