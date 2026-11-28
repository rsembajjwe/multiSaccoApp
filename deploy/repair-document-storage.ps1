$ErrorActionPreference = "Stop"

$sshKey = Join-Path $env:USERPROFILE ".ssh\sacco_hetzner"
$server = "deploy@188.34.193.25"
$remote = @'
set -eu
docker exec -u 0 current-backend-1 sh -c 'mkdir -p /var/lib/sacco/documents && chown -R sacco:sacco /var/lib/sacco/documents && chmod 700 /var/lib/sacco/documents'
docker exec current-backend-1 sh -c 'test -w /var/lib/sacco/documents && touch /var/lib/sacco/documents/.write-test && rm /var/lib/sacco/documents/.write-test'
curl -fsS https://globalntereka.com/actuator/health/readiness
echo
echo DOCUMENT_STORAGE_WRITABLE=yes
'@

& ssh -o IdentitiesOnly=yes -i $sshKey $server $remote
if ($LASTEXITCODE -ne 0) {
    throw "Document storage repair failed"
}
