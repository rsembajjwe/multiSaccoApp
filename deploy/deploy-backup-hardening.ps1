[CmdletBinding()]
param(
    [string]$Server = "deploy@188.34.193.25",
    [string]$IdentityFile = "$env:USERPROFILE\.ssh\sacco_hetzner",
    [string]$RemoteUploadDirectory = "/srv/app/holding/backup-hardening"
)

$ErrorActionPreference = "Stop"
$repositoryRoot = Split-Path -Parent $PSScriptRoot
$files = @(
    (Join-Path $PSScriptRoot "backup.sh"),
    (Join-Path $repositoryRoot "docker-compose.prod.yml"),
    (Join-Path $PSScriptRoot "deploy-backup-hardening.sh"),
    (Join-Path $PSScriptRoot "verify-backup-hardening.sh")
)

foreach ($file in $files) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) {
        throw "Required deployment file is missing: $file"
    }
}

$sshArguments = @("-o", "IdentitiesOnly=yes", "-i", $IdentityFile)
& ssh @sshArguments $Server "mkdir -p '$RemoteUploadDirectory'"
if ($LASTEXITCODE -ne 0) {
    throw "Could not prepare the remote upload directory."
}

foreach ($file in $files) {
    & scp @sshArguments $file "${Server}:${RemoteUploadDirectory}/"
    if ($LASTEXITCODE -ne 0) {
        throw "Upload failed for $file"
    }
}

& ssh @sshArguments $Server "chmod 700 '$RemoteUploadDirectory/deploy-backup-hardening.sh' && UPLOAD_DIR='$RemoteUploadDirectory' '$RemoteUploadDirectory/deploy-backup-hardening.sh'"
if ($LASTEXITCODE -ne 0) {
    throw "The remote backup deployment failed. Review the rollback output before retrying."
}

& ssh @sshArguments $Server "docker ps --filter name=current-backup-1 --format '{{.Names}} {{.Status}}'; docker ps --filter name=current-backend-1 --format '{{.Names}} {{.Status}}'"
if ($LASTEXITCODE -ne 0) {
    throw "Deployment succeeded, but the final service status check failed."
}
