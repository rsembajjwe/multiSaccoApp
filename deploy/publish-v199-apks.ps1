$ErrorActionPreference = "Stop"

$repo = Split-Path -Parent $PSScriptRoot
$sshKey = Join-Path $env:USERPROFILE ".ssh\sacco_hetzner"
$server = "deploy@188.34.193.25"
$apkDirectory = Join-Path $repo "mobile\apk"
$files = @(
    "Staff_Tereka.apk",
    "Tereka_Proprietor.apk",
    "SHA256SUMS.txt",
    "RELEASE.md"
)

foreach ($name in $files) {
    $path = Join-Path $apkDirectory $name
    if (-not (Test-Path -LiteralPath $path)) {
        throw "Missing release artifact: $path"
    }
}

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

& ssh -o IdentitiesOnly=yes -i $sshKey $server "mkdir -p /srv/app/holding/v199-apks"
if ($LASTEXITCODE -ne 0) { throw "Could not prepare the server upload directory" }

$paths = $files | ForEach-Object { Join-Path $apkDirectory $_ }
& scp -o IdentitiesOnly=yes -i $sshKey $paths "${server}:/srv/app/holding/v199-apks/"
if ($LASTEXITCODE -ne 0) { throw "APK upload failed" }

$remote = @'
set -eu
cd /srv/app/current
mkdir -p dist-vite/downloads
cp /srv/app/holding/v199-apks/Staff_Tereka.apk dist-vite/downloads/Staff_Tereka.apk
cp /srv/app/holding/v199-apks/Tereka_Proprietor.apk dist-vite/downloads/Tereka_Proprietor.apk
cp /srv/app/holding/v199-apks/SHA256SUMS.txt dist-vite/downloads/SHA256SUMS.txt
cp /srv/app/holding/v199-apks/RELEASE.md dist-vite/downloads/RELEASE.md
docker compose -p current --env-file deploy/hetzner.env -f docker-compose.yml -f docker-compose.prod.yml up -d --no-deps --force-recreate caddy
i=1
while [ "$i" -le 20 ]; do
  if curl -fsSI https://globalntereka.com/downloads/Staff_Tereka.apk >/dev/null && curl -fsSI https://globalntereka.com/downloads/Tereka_Proprietor.apk >/dev/null; then
    break
  fi
  sleep 3
  i=$((i + 1))
done
curl -fsSI https://globalntereka.com/downloads/Staff_Tereka.apk | grep -iE 'HTTP/|content-length|content-type'
curl -fsSI https://globalntereka.com/downloads/Tereka_Proprietor.apk | grep -iE 'HTTP/|content-length|content-type'
curl -fsS https://globalntereka.com/downloads/SHA256SUMS.txt
'@

& ssh -o IdentitiesOnly=yes -i $sshKey $server $remote
if ($LASTEXITCODE -ne 0) { throw "APK publication verification failed" }

Write-Host "Staff:      https://globalntereka.com/downloads/Staff_Tereka.apk"
Write-Host "Proprietor: https://globalntereka.com/downloads/Tereka_Proprietor.apk"
Write-Host "Checksums:  https://globalntereka.com/downloads/SHA256SUMS.txt"
