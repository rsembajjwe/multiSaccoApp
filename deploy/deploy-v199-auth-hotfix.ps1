$ErrorActionPreference = "Stop"

$repo = Split-Path -Parent $PSScriptRoot
$sshKey = Join-Path $env:USERPROFILE ".ssh\sacco_hetzner"
$server = "deploy@188.34.193.25"
$holding = "/srv/app/holding"
$archive = Join-Path $repo "v199-backend.tar.gz"
$deployScript = Join-Path $PSScriptRoot "deploy-v199.sh"

if (-not (Test-Path -LiteralPath $sshKey)) {
    throw "SSH key was not found at $sshKey"
}
if (-not (Test-Path -LiteralPath $deployScript)) {
    throw "Deployment script was not found at $deployScript"
}

Write-Host "==> Packaging the V199 backend authorization hotfix"
Push-Location $repo
try {
    & tar -czf $archive --exclude=backend-java/target backend-java
    if ($LASTEXITCODE -ne 0) { throw "Backend packaging failed" }
} finally {
    Pop-Location
}

$hash = (Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash.ToLowerInvariant()
Write-Host "Archive SHA256: $hash"

Write-Host "==> Uploading the backend hotfix"
& scp -o IdentitiesOnly=yes -i $sshKey $archive $deployScript "${server}:${holding}/"
if ($LASTEXITCODE -ne 0) { throw "Backend hotfix upload failed" }

Write-Host "==> Deploying with database backup and rollback protection"
& ssh -o IdentitiesOnly=yes -i $sshKey $server "chmod 700 $holding/deploy-v199.sh && $holding/deploy-v199.sh"
if ($LASTEXITCODE -ne 0) { throw "Backend hotfix deployment failed" }

$health = Invoke-RestMethod -Uri "https://globalntereka.com/actuator/health/readiness" -Method Get
if ($health.status -ne "UP") {
    throw "Production readiness is not UP"
}

Write-Host "==> Authorization hotfix deployed"
Write-Host "Readiness: $($health.status)"
Write-Host "No APK reinstall is required. Close and reopen the Staff app, then retry Organization KYC."
