param(
  [string]$ProjectName = "saccoapp-readiness-check",
  [int]$PostgresPort = 15433,
  [int]$BackendPort = 18082,
  [int]$FrontendPort = 5179
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent $PSScriptRoot
$previousLocation = Get-Location
$composeStarted = $false

function Invoke-Checked {
  param(
    [Parameter(Mandatory = $true)]
    [string]$Command,
    [Parameter(Mandatory = $true)]
    [string[]]$Arguments
  )

  & $Command @Arguments
  if ($LASTEXITCODE -ne 0) {
    throw "Command failed with exit code $LASTEXITCODE`: $Command $($Arguments -join ' ')"
  }
}

function Test-DockerReady {
  $job = Start-Job -ScriptBlock {
    docker info *> $null
    return $LASTEXITCODE
  }
  try {
    if (Wait-Job $job -Timeout 20) {
      $exitCode = Receive-Job $job
      return $exitCode -eq 0
    }
    Stop-Job $job -ErrorAction SilentlyContinue
    return $false
  } finally {
    Remove-Job $job -Force -ErrorAction SilentlyContinue
  }
}

function Wait-ForBackend {
  $healthUrl = "http://127.0.0.1:$BackendPort/api/v1/health"
  $deadline = (Get-Date).AddMinutes(3)
  do {
    try {
      $response = Invoke-RestMethod -Uri $healthUrl -Method Get -TimeoutSec 5
      if ($response.data.ok -eq $true) {
        Write-Host "Backend health is ready at $healthUrl"
        return
      }
    } catch {
      Start-Sleep -Seconds 3
    }
  } while ((Get-Date) -lt $deadline)

  throw "Java backend did not become healthy at $healthUrl"
}

try {
  Set-Location $repoRoot

  if (-not (Test-DockerReady)) {
    throw "Docker is installed, but the Docker engine is not running. Start Docker Desktop, then rerun npm.cmd run ready:check."
  }

  $env:POSTGRES_DB = "sacco_app_readiness"
  $env:POSTGRES_USER = "sacco_readiness"
  $env:POSTGRES_PASSWORD = "sacco_readiness_password"
  $env:POSTGRES_PORT = "$PostgresPort"
  $env:BACKEND_PORT = "$BackendPort"
  $env:SACCO_DEMO_LOGINS_ENABLED = "true"
  $env:SACCO_SMS_PROVIDER = "demo_sms"
  $env:SACCO_EMAIL_PROVIDER = "demo_email"
  $env:SACCO_MOBILE_MONEY_PROVIDER = "demo_mobile_money"
  $env:SACCO_MOBILE_MONEY_PAYMENTS_ENABLED = "true"
  $env:SACCO_DOCUMENT_STORAGE_PROVIDER = "local_filesystem"
  $env:SACCO_DOCUMENT_STORAGE_LOCAL_ROOT = "/var/lib/sacco/documents"
  $env:SACCO_DOCUMENT_MALWARE_SCAN_ENABLED = "false"
  $env:SACCO_DOCUMENT_MALWARE_SCAN_REQUIRED = "false"
  $env:SACCO_MOBILE_MONEY_CALLBACK_SECRET = "readiness_check_callback_secret_2026"
  $env:SACCO_MOBILE_MONEY_REQUIRE_SIGNED_CALLBACKS = "true"

  Write-Host "Starting production-readiness Docker Compose stack: $ProjectName"
  Invoke-Checked docker @("compose", "-p", $ProjectName, "up", "-d", "--build", "postgres", "backend")
  $composeStarted = $true

  Wait-ForBackend

  Write-Host "Confirming Flyway schema history in PostgreSQL"
  Invoke-Checked docker @("compose", "-p", $ProjectName, "exec", "-T", "postgres", "psql", "-U", $env:POSTGRES_USER, "-d", $env:POSTGRES_DB, "-c", "select count(*) as applied_migrations, max(installed_rank) as latest_rank, bool_and(success) as all_successful from flyway_schema_history;")

  $env:API_BASE_URL = "http://127.0.0.1:$BackendPort/api/v1"
  $env:API_SMOKE_WAIT_MS = "60000"
  $env:API_SMOKE_MOBILE_MONEY_CALLBACK_SECRET = $env:SACCO_MOBILE_MONEY_CALLBACK_SECRET
  $env:SKIP_RATE_LIMIT_TEST = "1"

  Write-Host "Running Java/PostgreSQL API smoke test"
  try {
    Invoke-Checked node @("scripts/api-smoke-test.mjs")
  } catch {
    Write-Host "API smoke failed. Backend logs follow:" -ForegroundColor Yellow
    docker compose -p $ProjectName logs --no-color --tail=80 backend
    throw
  }

  Write-Host "Running static UI source/sync contract checks"
  Invoke-Checked node @("scripts/check-ui-panel-contracts.mjs")

  Write-Host "Running current portal browser regression, role, and accessibility checks"
  Invoke-Checked node @("scripts/test-portal-workspace.mjs")

  Remove-Item Env:\SKIP_RATE_LIMIT_TEST -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_DOCUMENT_STORAGE_PROVIDER -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_DOCUMENT_STORAGE_LOCAL_ROOT -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_DOCUMENT_MALWARE_SCAN_ENABLED -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_DOCUMENT_MALWARE_SCAN_REQUIRED -ErrorAction SilentlyContinue

  Write-Host "Running security hardening checks"
  Invoke-Checked node @("scripts/check-security-hardening.mjs")

  Write-Host "Production readiness checks passed."
} finally {
  Set-Location $repoRoot
  Remove-Item Env:\API_BASE_URL -ErrorAction SilentlyContinue
  Remove-Item Env:\API_SMOKE_WAIT_MS -ErrorAction SilentlyContinue
  Remove-Item Env:\API_SMOKE_MOBILE_MONEY_CALLBACK_SECRET -ErrorAction SilentlyContinue
  Remove-Item Env:\SKIP_RATE_LIMIT_TEST -ErrorAction SilentlyContinue
  Remove-Item Env:\JAVA_API_BASE -ErrorAction SilentlyContinue
  Remove-Item Env:\UI_REGRESSION_PORT -ErrorAction SilentlyContinue
  Remove-Item Env:\UAT_UI_PORT -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_MOBILE_MONEY_CALLBACK_SECRET -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_MOBILE_MONEY_REQUIRE_SIGNED_CALLBACKS -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_SMS_PROVIDER -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_EMAIL_PROVIDER -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_MOBILE_MONEY_PROVIDER -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_MOBILE_MONEY_PAYMENTS_ENABLED -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_DOCUMENT_STORAGE_PROVIDER -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_DOCUMENT_STORAGE_LOCAL_ROOT -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_DOCUMENT_MALWARE_SCAN_ENABLED -ErrorAction SilentlyContinue
  Remove-Item Env:\SACCO_DOCUMENT_MALWARE_SCAN_REQUIRED -ErrorAction SilentlyContinue

  if ($composeStarted) {
    Write-Host "Stopping production-readiness Docker Compose stack: $ProjectName"
    docker compose -p $ProjectName down -v
  }
  Set-Location $previousLocation
}
