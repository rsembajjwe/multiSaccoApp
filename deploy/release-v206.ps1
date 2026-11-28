[CmdletBinding()]
param(
    [string]$Server = "deploy@188.34.193.25",
    [string]$IdentityFile = "$env:USERPROFILE\.ssh\sacco_hetzner"
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $PSScriptRoot
$archive = Join-Path $repo "v206-backend.tar.gz"
$deployScript = Join-Path $repo "deploy\deploy-v206.sh"
$holding = "/srv/app/holding"

if (-not (Test-Path -LiteralPath $IdentityFile -PathType Leaf)) {
    throw "SSH key was not found at $IdentityFile"
}

Push-Location $repo
try {
    if (Test-Path -LiteralPath $archive) { Remove-Item -LiteralPath $archive -Force }
    & tar -czf $archive --exclude=backend-java/target backend-java
    if ($LASTEXITCODE -ne 0) { throw "Backend archive creation failed." }
} finally {
    Pop-Location
}

$sshArguments = @("-o", "IdentitiesOnly=yes", "-i", $IdentityFile)
& scp @sshArguments $archive $deployScript "${Server}:${holding}/"
if ($LASTEXITCODE -ne 0) { throw "V206 upload failed." }

& ssh @sshArguments $Server "chmod 700 $holding/deploy-v206.sh && $holding/deploy-v206.sh"
if ($LASTEXITCODE -ne 0) { throw "V206 production deployment failed." }

$health = Invoke-RestMethod -Uri "https://globalntereka.com/actuator/health/readiness" -Method Get
if ($health.status -ne "UP") { throw "Production readiness is not UP." }
Write-Host "V206_RELEASE=PASS"
