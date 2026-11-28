[CmdletBinding()]
param(
    [ValidateSet("Member", "Staff", "Proprietor")]
    [string[]]$Apps = @("Member", "Staff", "Proprietor")
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$evidenceDirectory = Join-Path $repo "reports\mobile-acceptance"
$allApps = @(
    @{ Name = "Member"; Package = "com.methaltech.sacco_member_app"; Version = "0.1.14"; Code = "15" },
    @{ Name = "Staff"; Package = "com.methaltech.sacco_staff_app"; Version = "0.1.37"; Code = "38" },
    @{ Name = "Proprietor"; Package = "com.methaltech.tereka.proprietor"; Version = "1.0.37"; Code = "38" }
)
$appsToTest = @($allApps | Where-Object { $Apps -contains $_.Name })
if ($appsToTest.Count -eq 0) { throw "At least one application must be selected." }

$devices = @(& adb devices | Select-String -Pattern "\sdevice$")
if ($devices.Count -ne 1) { throw "Exactly one authorized Android device is required." }

$health = Invoke-RestMethod -Uri "https://globalntereka.com/actuator/health/readiness" -Method Get
if ($health.status -ne "UP") { throw "Production readiness is not UP." }

New-Item -ItemType Directory -Path $evidenceDirectory -Force | Out-Null
foreach ($app in $appsToTest) {
    $packageInfo = & adb shell dumpsys package $app.Package
    if (-not ($packageInfo | Select-String -SimpleMatch "versionName=$($app.Version)")) {
        throw "$($app.Name) version name is incorrect."
    }
    if (-not ($packageInfo | Select-String -Pattern "versionCode=$($app.Code)\b")) {
        throw "$($app.Name) version code is incorrect."
    }

    & adb logcat -c
    & adb shell am force-stop $app.Package
    & adb shell monkey -p $app.Package -c android.intent.category.LAUNCHER 1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "$($app.Name) could not be launched." }
    Start-Sleep -Seconds 5

    $activity = & adb shell dumpsys activity activities
    $resumed = $activity | Select-String -Pattern "mResumedActivity|topResumedActivity" | Select-Object -First 1
    if (-not $resumed -or $resumed.Line -notmatch [regex]::Escape($app.Package)) {
        throw "$($app.Name) did not remain in the foreground after launch."
    }

    $logs = & adb logcat -d -t 500
    $fatal = $logs | Select-String -Pattern "FATAL EXCEPTION|Unhandled Exception|HandshakeException|CERTIFICATE_VERIFY_FAILED"
    if ($fatal) {
        throw "$($app.Name) emitted a fatal startup or TLS error: $($fatal.Line -join '; ')"
    }

    $appName = $app.Name.ToLowerInvariant()
    $remoteScreenshot = "/sdcard/Download/tereka-$appName-acceptance.png"
    $localScreenshot = Join-Path $evidenceDirectory "$appName-acceptance.png"
    & adb shell screencap -p $remoteScreenshot
    if ($LASTEXITCODE -ne 0) { throw "$($app.Name) screenshot capture failed." }
    & adb pull $remoteScreenshot $localScreenshot | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "$($app.Name) screenshot transfer failed." }
    & adb shell rm -f $remoteScreenshot

    Write-Host "$($app.Name.ToUpperInvariant())_STARTUP=PASS"
}

Write-Host "PRODUCTION_HEALTH=$($health.status)"
Write-Host "MOBILE_SMOKE_TEST=PASS"
