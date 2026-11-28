[CmdletBinding()]
param(
    [string]$Server = "deploy@188.34.193.25",
    [string]$IdentityFile = "$env:USERPROFILE\.ssh\sacco_hetzner",
    [string]$RemoteScript = "/srv/app/holding/backup-hardening/offsite-backup.sh",
    [string]$RemoteEnvironment = "/srv/app/config/offsite-backup.env"
)

$ErrorActionPreference = "Stop"
$localScript = Join-Path $PSScriptRoot "offsite-backup.sh"
if (-not (Test-Path -LiteralPath $localScript -PathType Leaf)) {
    throw "Offsite backup script is missing: $localScript"
}

$sshArguments = @("-o", "IdentitiesOnly=yes", "-i", $IdentityFile)
$remoteDirectory = Split-Path -Parent $RemoteScript
& ssh @sshArguments $Server "mkdir -p '$remoteDirectory'"
if ($LASTEXITCODE -ne 0) {
    throw "Could not prepare the remote offsite-backup directory."
}

& scp @sshArguments $localScript "${Server}:${RemoteScript}"
if ($LASTEXITCODE -ne 0) {
    throw "Could not upload the offsite-backup script."
}

& ssh @sshArguments $Server "test -s '$RemoteEnvironment' && stat -c %a '$RemoteEnvironment' | grep -Eq '^[46]00$'"
if ($LASTEXITCODE -ne 0) {
    throw "The remote environment is missing or is not mode 400/600: $RemoteEnvironment"
}

& ssh @sshArguments $Server "chmod 700 '$RemoteScript' && set -a && . '$RemoteEnvironment' && set +a && '$RemoteScript'"
if ($LASTEXITCODE -ne 0) {
    throw "Encrypted offsite backup upload or verification failed."
}
