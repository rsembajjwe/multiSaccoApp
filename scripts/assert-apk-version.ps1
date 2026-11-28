param(
    [Parameter(Mandatory = $true)][string]$ApkPath,
    [Parameter(Mandatory = $true)][string]$PubspecPath
)

$ErrorActionPreference = "Stop"

$pubspec = Get-Content -LiteralPath $PubspecPath -Raw
if ($pubspec -notmatch '(?m)^version:\s*([^+\s]+)\+(\d+)\s*$') {
    throw "Could not read versionName+versionCode from $PubspecPath"
}
$expectedName = $Matches[1]
$expectedCode = $Matches[2]

$resolvedApk = (Resolve-Path -LiteralPath $ApkPath).Path
$sdkRoot = if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$aapt = Get-ChildItem -LiteralPath (Join-Path $sdkRoot 'build-tools') -Recurse -Filter aapt.exe -ErrorAction SilentlyContinue |
    Sort-Object FullName -Descending |
    Select-Object -First 1
if (-not $aapt) {
    throw "Android aapt was not found. Install Android SDK build-tools before publishing APKs."
}

$badging = & $aapt.FullName dump badging $resolvedApk 2>&1
if ($LASTEXITCODE -ne 0) {
    throw "Could not inspect APK version: $resolvedApk`n$($badging -join [Environment]::NewLine)"
}
$packageLine = $badging | Where-Object { $_ -match '^package:' } | Select-Object -First 1
if (-not $packageLine -or $packageLine -notmatch "versionCode='([^']+)'.*?versionName='([^']+)'" ) {
    throw "Android aapt did not report versionCode and versionName for $resolvedApk"
}
$actualCode = $Matches[1]
$actualName = $Matches[2]

if ($actualName -ne $expectedName -or $actualCode -ne $expectedCode) {
    throw "Stale APK blocked: expected $expectedName+$expectedCode from $PubspecPath, found $actualName+$actualCode in $resolvedApk"
}

Write-Host "APK version verified: $actualName+$actualCode ($resolvedApk)"
