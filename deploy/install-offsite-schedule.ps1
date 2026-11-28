[CmdletBinding()]
param(
    [string]$Server = "deploy@188.34.193.25",
    [string]$IdentityFile = "$env:USERPROFILE\.ssh\sacco_hetzner",
    [string]$RemoteDirectory = "/srv/app/holding/backup-hardening"
)

$ErrorActionPreference = "Stop"
$files = @(
    "offsite-backup.sh",
    "run-offsite-backup-cron.sh",
    "install-offsite-schedule.sh"
)
$sshArguments = @("-o", "IdentitiesOnly=yes", "-i", $IdentityFile)

& ssh @sshArguments $Server "mkdir -p '$RemoteDirectory'"
if ($LASTEXITCODE -ne 0) {
    throw "Could not prepare the remote backup-hardening directory."
}

foreach ($file in $files) {
    $localFile = Join-Path $PSScriptRoot $file
    if (-not (Test-Path -LiteralPath $localFile -PathType Leaf)) {
        throw "Required schedule file is missing: $localFile"
    }
    & scp @sshArguments $localFile "${Server}:${RemoteDirectory}/${file}"
    if ($LASTEXITCODE -ne 0) {
        throw "Could not upload schedule file: $file"
    }
}

& ssh @sshArguments $Server "chmod 700 '$RemoteDirectory/offsite-backup.sh' '$RemoteDirectory/run-offsite-backup-cron.sh' '$RemoteDirectory/install-offsite-schedule.sh' && '$RemoteDirectory/install-offsite-schedule.sh'"
if ($LASTEXITCODE -ne 0) {
    throw "Could not install the encrypted offsite backup schedule."
}
