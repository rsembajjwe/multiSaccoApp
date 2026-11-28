[CmdletBinding()]
param(
    [string]$Server = "deploy@188.34.193.25",
    [string]$IdentityFile = "$env:USERPROFILE\.ssh\sacco_hetzner",
    [string]$RemoteDirectory = "/srv/app/holding/backup-hardening"
)

$ErrorActionPreference = "Stop"
$installer = Join-Path $PSScriptRoot "install-rclone-user.sh"
$offsiteScript = Join-Path $PSScriptRoot "offsite-backup.sh"
foreach ($file in @($installer, $offsiteScript)) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) {
        throw "Required file is missing: $file"
    }
}

$sshArguments = @("-o", "IdentitiesOnly=yes", "-i", $IdentityFile)
& ssh @sshArguments $Server "mkdir -p '$RemoteDirectory'"
if ($LASTEXITCODE -ne 0) {
    throw "Could not prepare the remote tooling directory."
}

foreach ($file in @($installer, $offsiteScript)) {
    & scp @sshArguments $file "${Server}:${RemoteDirectory}/"
    if ($LASTEXITCODE -ne 0) {
        throw "Upload failed for $file"
    }
}

& ssh @sshArguments $Server "chmod 700 '$RemoteDirectory/install-rclone-user.sh' '$RemoteDirectory/offsite-backup.sh' && '$RemoteDirectory/install-rclone-user.sh'"
if ($LASTEXITCODE -ne 0) {
    throw "The user-local rclone installation failed."
}
