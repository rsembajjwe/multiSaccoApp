[CmdletBinding()]
param(
    [string]$Server = "deploy@188.34.193.25",
    [string]$IdentityFile = "$env:USERPROFILE\.ssh\sacco_hetzner",
    [string]$RemoteScript = "/srv/app/holding/backup-hardening/restore-drill.sh"
)

$ErrorActionPreference = "Stop"
$localScript = Join-Path $PSScriptRoot "restore-drill.sh"
if (-not (Test-Path -LiteralPath $localScript -PathType Leaf)) {
    throw "Restore drill script is missing: $localScript"
}

$sshArguments = @("-o", "IdentitiesOnly=yes", "-i", $IdentityFile)
$remoteDirectory = Split-Path -Parent $RemoteScript
& ssh @sshArguments $Server "mkdir -p '$remoteDirectory'"
if ($LASTEXITCODE -ne 0) {
    throw "Could not prepare the remote restore-drill directory."
}

& scp @sshArguments $localScript "${Server}:${RemoteScript}"
if ($LASTEXITCODE -ne 0) {
    throw "Could not upload the restore-drill script."
}

& ssh @sshArguments $Server "chmod 700 '$RemoteScript' && '$RemoteScript'"
if ($LASTEXITCODE -ne 0) {
    throw "The isolated production restore drill failed."
}
