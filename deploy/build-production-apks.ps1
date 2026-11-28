[CmdletBinding()]
param(
    [string]$SigningDirectory = "$env:USERPROFILE\.tereka-signing",
    [ValidateSet("Staff", "Proprietor", "Member")]
    [string[]]$Apps = @("Staff", "Proprietor", "Member")
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$credentialFile = Join-Path $SigningDirectory "credentials.clixml"
$flutter = @(
    (Get-Command flutter.bat -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source -First 1),
    "M:\flutter_windows_3.44.4-stable\flutterProjects\flutter\bin\flutter.bat"
) | Where-Object { $_ -and (Test-Path -LiteralPath $_) } | Select-Object -First 1

if (-not $flutter) { throw "Flutter was not found." }
if (-not (Test-Path -LiteralPath $credentialFile -PathType Leaf)) {
    throw "Protected production signing credentials are missing."
}

$credentials = Import-Clixml -LiteralPath $credentialFile
$allBuilds = @(
    @{ Name = "Staff"; Key = "staff"; Directory = "mobile\staff_app"; Output = "Staff_Tereka.apk"; Prefix = "SACCO_STAFF_UPLOAD" },
    @{ Name = "Proprietor"; Key = "proprietor"; Directory = "mobile\proprietor_app"; Output = "Tereka_Proprietor.apk"; Prefix = "TEREKA_PROPRIETOR_UPLOAD" },
    @{ Name = "Member"; Key = "member"; Directory = "mobile\member_app"; Output = "Tereka.apk"; Prefix = "TEREKA_MEMBER_UPLOAD" }
)
$builds = @($allBuilds | Where-Object { $Apps -contains $_.Name })
if ($builds.Count -eq 0) { throw "At least one application must be selected." }
$apkDirectory = Join-Path $repo "mobile\apk"
New-Item -ItemType Directory -Path $apkDirectory -Force | Out-Null

foreach ($build in $builds) {
    $credential = $credentials[$build.Key]
    if (-not $credential -or -not (Test-Path -LiteralPath $credential.StoreFile -PathType Leaf)) {
        throw "$($build.Name) production signing material is incomplete."
    }

    $passwordPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($credential.Password)
    try {
        $password = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($passwordPointer)
        Set-Item "Env:$($build.Prefix)_STORE_FILE" $credential.StoreFile
        Set-Item "Env:$($build.Prefix)_STORE_PASSWORD" $password
        Set-Item "Env:$($build.Prefix)_KEY_ALIAS" $credential.Alias
        Set-Item "Env:$($build.Prefix)_KEY_PASSWORD" $password

        Write-Host "==> Building production-signed $($build.Name) APK"
        Push-Location (Join-Path $repo $build.Directory)
        try {
            & $flutter build apk --release
            if ($LASTEXITCODE -ne 0) { throw "$($build.Name) APK build failed." }
        } finally {
            Pop-Location
        }
    } finally {
        foreach ($suffix in @("STORE_FILE", "STORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")) {
            Remove-Item "Env:$($build.Prefix)_$suffix" -ErrorAction SilentlyContinue
        }
        $password = $null
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($passwordPointer)
    }

    $source = Join-Path $repo "$($build.Directory)\build\app\outputs\flutter-apk\app-release.apk"
    Copy-Item -LiteralPath $source -Destination (Join-Path $apkDirectory $build.Output) -Force
}

& (Join-Path $repo "scripts\assert-production-apk-signing.ps1") -ApkPaths ($allBuilds | ForEach-Object { Join-Path $apkDirectory $_.Output })

$checksumLines = foreach ($build in $allBuilds) {
    $hash = (Get-FileHash -LiteralPath (Join-Path $apkDirectory $build.Output) -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $($build.Output)"
}
Set-Content -LiteralPath (Join-Path $apkDirectory "SHA256SUMS.txt") -Value $checksumLines -Encoding ascii
Write-Host "PRODUCTION_APKS=PASS"
