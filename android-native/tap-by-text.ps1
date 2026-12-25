param(
  [Parameter(Mandatory=$true)][string]$Text,
  [int]$Index = 0
)
$ErrorActionPreference = "Stop"
$adb = "C:\Users\39007\Tools\android-sdk\platform-tools\adb.exe"
& $adb shell uiautomator dump /sdcard/ui.xml | Out-Null
$xml = (& $adb shell cat /sdcard/ui.xml) -join ""
$pattern = '<node[^>]*text="' + [regex]::Escape($Text) + '"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"'
$hits = [regex]::Matches($xml, $pattern)
if ($hits.Count -le $Index) {
  Write-Error ("text not found: " + $Text + " (index " + $Index + ", matches " + $hits.Count + ")")
}
$m = $hits[$Index]
$cx = [int](([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2)
$cy = [int](([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2)
Write-Output ("tap at " + $cx + "," + $cy)
& $adb shell input tap $cx $cy
