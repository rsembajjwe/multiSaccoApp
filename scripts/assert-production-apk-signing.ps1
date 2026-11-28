param(
    [Parameter(Mandatory = $true)]
    [string[]]$ApkPaths
)

$ErrorActionPreference = "Stop"

function Find-ApkSigner {
    $command = Get-Command apksigner.bat -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }

    $buildTools = Join-Path $env:LOCALAPPDATA "Android\Sdk\build-tools"
    if (Test-Path -LiteralPath $buildTools) {
        return Get-ChildItem -LiteralPath $buildTools -Recurse -Filter apksigner.bat |
            Sort-Object FullName -Descending |
            Select-Object -First 1 -ExpandProperty FullName
    }
    return $null
}

$apkSigner = Find-ApkSigner
if (-not $apkSigner) {
    throw "Android apksigner was not found. Install Android SDK build-tools before publishing APKs."
}

foreach ($path in $ApkPaths) {
    $resolved = Resolve-Path -LiteralPath $path -ErrorAction Stop
    $output = & $apkSigner verify --verbose --print-certs $resolved.Path 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw "APK signature verification failed for $($resolved.Path): $($output -join [Environment]::NewLine)"
    }

    $certificateLine = $output | Where-Object { $_ -match "certificate DN:" } | Select-Object -First 1
    if (-not $certificateLine) {
        throw "No signing certificate was reported for $($resolved.Path)."
    }
    if ($certificateLine -match "CN=Android Debug") {
        throw "Release publication blocked: $($resolved.Path) uses the Android debug certificate."
    }
    if (-not ($output | Where-Object { $_ -match "Verified using v2 scheme .*: true" })) {
        throw "Release publication blocked: $($resolved.Path) is not verified with APK Signature Scheme v2."
    }

    Write-Host "Production APK signature verified: $($resolved.Path)"
    Write-Host $certificateLine
}
