[CmdletBinding()]
param(
    [string]$Server = "deploy@188.34.193.25",
    [string]$IdentityFile = "$env:USERPROFILE\.ssh\sacco_hetzner",
    [string]$RemoteScript = "/srv/app/holding/backup-hardening/configure-offsite-runtime.sh"
)

$ErrorActionPreference = "Stop"
$localScript = Join-Path $PSScriptRoot "configure-offsite-runtime.sh"
if (-not (Test-Path -LiteralPath $localScript -PathType Leaf)) {
    throw "Offsite runtime helper is missing: $localScript"
}

$sshArguments = @("-o", "IdentitiesOnly=yes", "-i", $IdentityFile)
$remoteDirectory = Split-Path -Parent $RemoteScript
& ssh @sshArguments $Server "mkdir -p '$remoteDirectory'"
if ($LASTEXITCODE -ne 0) {
    throw "Could not prepare the remote backup-hardening directory."
}

& scp @sshArguments $localScript "${Server}:${RemoteScript}"
if ($LASTEXITCODE -ne 0) {
    throw "Could not upload the offsite runtime helper."
}

& ssh @sshArguments $Server "chmod 700 '$RemoteScript' && '$RemoteScript'"
if ($LASTEXITCODE -ne 0) {
    throw "Could not configure or verify the protected offsite runtime."
}
