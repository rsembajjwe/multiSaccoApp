$ErrorActionPreference = "Stop"

$repo = Split-Path -Parent $PSScriptRoot
$flutter = "M:\flutter_windows_3.44.4-stable\flutterProjects\flutter\bin\flutter.bat"
$sshKey = Join-Path $env:USERPROFILE ".ssh\sacco_hetzner"
$server = "deploy@188.34.193.25"
$holding = "/srv/app/holding"

function Remove-DirectoryTree {
    param([Parameter(Mandatory = $true)][string]$Path)

    if (-not (Test-Path -LiteralPath $Path)) {
        return
    }
    $fullPath = [IO.Path]::GetFullPath($Path)
    $extendedPath = if ($fullPath.StartsWith("\\")) {
        "\\?\UNC\" + $fullPath.Substring(2)
    } else {
        "\\?\$fullPath"
    }
    try {
        [IO.Directory]::Delete($extendedPath, $true)
    } catch {
        Write-Warning "Temporary directory cleanup deferred for ${fullPath}: $($_.Exception.Message)"
    }
}

if (-not (Test-Path -LiteralPath $flutter)) {
    throw "Flutter was not found at $flutter"
}
if (-not (Test-Path -LiteralPath $sshKey)) {
    throw "SSH key was not found at $sshKey"
}

$workspaceTools = Join-Path $repo ".build-tools"
if (Test-Path -LiteralPath $workspaceTools) {
    $resolvedRepo = (Resolve-Path -LiteralPath $repo).Path
    $resolvedTools = (Resolve-Path -LiteralPath $workspaceTools).Path
    if (-not $resolvedTools.StartsWith($resolvedRepo + [IO.Path]::DirectorySeparatorChar)) {
        throw "Unsafe temporary-tool path: $resolvedTools"
    }
    Remove-DirectoryTree -Path $resolvedTools
}

$temporaryNames = @(
    "codex-flutter-sdk",
    "codex-gradle-home",
    "codex-pub-cache",
    "codex-android-sdk",
    "codex-staff-app",
    "codex-dart-appdata"
)
foreach ($name in $temporaryNames) {
    $path = Join-Path $env:TEMP $name
    Remove-DirectoryTree -Path $path
}

Write-Host "==> Building Staff APK from pubspec"
Push-Location (Join-Path $repo "mobile\staff_app")
try {
    & $flutter build apk --release
    if ($LASTEXITCODE -ne 0) { throw "Staff APK build failed" }
} finally {
    Pop-Location
}

Write-Host "==> Building Proprietor APK from pubspec"
Push-Location (Join-Path $repo "mobile\proprietor_app")
try {
    & $flutter build apk --release
    if ($LASTEXITCODE -ne 0) { throw "Proprietor APK build failed" }
} finally {
    Pop-Location
}

$apkDirectory = Join-Path $repo "mobile\apk"
Copy-Item -LiteralPath (Join-Path $repo "mobile\staff_app\build\app\outputs\flutter-apk\app-release.apk") -Destination (Join-Path $apkDirectory "Staff_Tereka.apk") -Force
Copy-Item -LiteralPath (Join-Path $repo "mobile\proprietor_app\build\app\outputs\flutter-apk\app-release.apk") -Destination (Join-Path $apkDirectory "Tereka_Proprietor.apk") -Force

& (Join-Path $repo "scripts\assert-production-apk-signing.ps1") -ApkPaths @(
    (Join-Path $apkDirectory "Staff_Tereka.apk"),
    (Join-Path $apkDirectory "Tereka_Proprietor.apk")
)
& (Join-Path $repo "scripts\assert-apk-version.ps1") `
    -ApkPath (Join-Path $apkDirectory "Staff_Tereka.apk") `
    -PubspecPath (Join-Path $repo "mobile\staff_app\pubspec.yaml")
& (Join-Path $repo "scripts\assert-apk-version.ps1") `
    -ApkPath (Join-Path $apkDirectory "Tereka_Proprietor.apk") `
    -PubspecPath (Join-Path $repo "mobile\proprietor_app\pubspec.yaml")

$apkNames = @("Tereka.apk", "Staff_Tereka.apk", "Tereka_Proprietor.apk")
$checksumLines = foreach ($name in $apkNames) {
    $hash = (Get-FileHash -LiteralPath (Join-Path $apkDirectory $name) -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $name"
}
Set-Content -LiteralPath (Join-Path $apkDirectory "SHA256SUMS.txt") -Value $checksumLines -Encoding ascii

$archive = Join-Path $repo "v199-backend.tar.gz"
$deployScript = Join-Path $repo "deploy\deploy-v199.sh"
if (-not (Test-Path -LiteralPath $archive)) { throw "Missing $archive" }
if (-not (Test-Path -LiteralPath $deployScript)) { throw "Missing $deployScript" }

Write-Host "==> Uploading V199 backend release"
& scp -o IdentitiesOnly=yes -i $sshKey $archive $deployScript "${server}:${holding}/"
if ($LASTEXITCODE -ne 0) { throw "V199 upload failed" }

Write-Host "==> Deploying V199 with backup and rollback protection"
& ssh -o IdentitiesOnly=yes -i $sshKey $server "chmod 700 $holding/deploy-v199.sh && $holding/deploy-v199.sh"
if ($LASTEXITCODE -ne 0) { throw "V199 production deployment failed" }

$health = Invoke-RestMethod -Uri "https://globalntereka.com/actuator/health/readiness" -Method Get
if ($health.status -ne "UP") {
    throw "Production readiness is not UP"
}

Write-Host "==> Release completed"
Write-Host "Staff APK:      $(Join-Path $apkDirectory 'Staff_Tereka.apk')"
Write-Host "Proprietor APK: $(Join-Path $apkDirectory 'Tereka_Proprietor.apk')"
Write-Host "Readiness:      $($health.status)"
