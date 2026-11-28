[CmdletBinding()]
param(
    [ValidateSet("Member", "Staff", "Proprietor")]
    [string[]]$Apps = @("Member", "Staff", "Proprietor"),
    [switch]$ResetExistingData
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$apkDirectory = Join-Path $repo "mobile\apk"
$allApps = @(
    @{ Name = "Member"; Package = "com.methaltech.sacco_member_app"; Apk = "Tereka.apk" },
    @{ Name = "Staff"; Package = "com.methaltech.sacco_staff_app"; Apk = "Staff_Tereka.apk" },
    @{ Name = "Proprietor"; Package = "com.methaltech.tereka.proprietor"; Apk = "Tereka_Proprietor.apk" }
)
$appsToInstall = @($allApps | Where-Object { $Apps -contains $_.Name })
if ($appsToInstall.Count -eq 0) { throw "At least one application must be selected." }

$devices = @(& adb devices | Select-String -Pattern "\sdevice$")
if ($devices.Count -ne 1) {
    throw "Exactly one authorized Android device is required; found $($devices.Count)."
}

& (Join-Path $repo "scripts\assert-production-apk-signing.ps1") -ApkPaths ($appsToInstall | ForEach-Object { Join-Path $apkDirectory $_.Apk })

foreach ($app in $appsToInstall) {
    $apk = Join-Path $apkDirectory $app.Apk
    $installed = @(& adb shell pm path $app.Package 2>$null) | Where-Object { $_ -match '^package:' }
    if ($installed -and $ResetExistingData) {
        & adb uninstall $app.Package
        if ($LASTEXITCODE -ne 0) { throw "Could not uninstall the old $($app.Name) app." }
    }
    $installArguments = @("install")
    if ($installed -and -not $ResetExistingData) { $installArguments += "-r" }
    $installArguments += $apk
    & adb @installArguments
    if ($LASTEXITCODE -ne 0) { throw "Could not install the production $($app.Name) app." }
}

foreach ($app in $appsToInstall) {
    $packageInfo = & adb shell dumpsys package $app.Package
    $versionName = $packageInfo | Select-String -Pattern "versionName=" | Select-Object -First 1
    $versionCode = $packageInfo | Select-String -Pattern "versionCode=" | Select-Object -First 1
    if (-not $versionName -or -not $versionCode) { throw "$($app.Name) package verification failed." }
    Write-Host "$($app.Name): $($versionName.Line.Trim()) $($versionCode.Line.Trim())"
}

Write-Host "DEVICE_INSTALL=PASS"
