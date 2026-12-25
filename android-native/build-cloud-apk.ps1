param(
    # Cloud backend address, e.g. https://mealloop.example.com (fill in the real domain)
    [Parameter(Mandatory = $true)]
    [string]$Base,
    # Access token (matches the server side MEALLOOP_TOKEN): empty means the api is open
    [string]$Token = '',
    # Output apk file name
    [string]$Out = 'MealLoop-cloud.apk'
)

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $MyInvocation.MyCommand.Path

if (-not $Base.Trim()) { throw 'Base is required: cloud backend address, e.g. https://mealloop.example.com' }
if (-not $Base.ToLower().StartsWith('https://')) {
    Write-Warning "Base is not https ($Base): Android 9+ blocks cleartext by default, use https for cloud."
}

# hashtable splat passes named parameters; an array splat would bind by position
$buildArgs = @{ Base = $Base; Token = $Token; Out = $Out }
& (Join-Path $root 'build-apk.ps1') @buildArgs
if ($LASTEXITCODE -ne 0) { throw 'cloud apk build failed' }

$apk = Join-Path $root $Out
Write-Host ''
Write-Host "cloud apk: $apk"
Write-Host "  backend : $Base"
Write-Host "  token   : $(if ($Token) { 'embedded (every request carries X-MealLoop-Token)' } else { 'not set' })"
Write-Host '  install : adb install -r "' + $apk + '"'
