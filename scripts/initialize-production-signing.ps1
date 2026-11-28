[CmdletBinding()]
param(
    [string]$SigningDirectory = "$env:USERPROFILE\.tereka-signing"
)

$ErrorActionPreference = "Stop"
$keytool = @(
    (Get-Command keytool.exe -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source -First 1),
    "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"
) | Where-Object { $_ -and (Test-Path -LiteralPath $_) } | Select-Object -First 1
if (-not $keytool) {
    throw "Java keytool was not found."
}

$credentialFile = Join-Path $SigningDirectory "credentials.clixml"
$definitions = @(
    @{ Name = "staff"; File = "tereka-staff-upload.p12"; Alias = "tereka-staff"; CommonName = "Tereka Staff" },
    @{ Name = "proprietor"; File = "tereka-proprietor-upload.p12"; Alias = "tereka-proprietor"; CommonName = "Tereka Proprietor" },
    @{ Name = "member"; File = "tereka-member-upload.p12"; Alias = "tereka-member"; CommonName = "Tereka Member" }
)

if (Test-Path -LiteralPath $credentialFile) {
    $existing = Import-Clixml -LiteralPath $credentialFile
    foreach ($definition in $definitions) {
        $entry = $existing[$definition.Name]
        if (-not $entry -or -not (Test-Path -LiteralPath $entry.StoreFile -PathType Leaf)) {
            throw "Existing signing configuration is incomplete. Refusing to replace production keys."
        }
    }
    Write-Host "PRODUCTION_SIGNING=READY"
    Write-Host "SIGNING_DIRECTORY=$SigningDirectory"
    exit 0
}

New-Item -ItemType Directory -Path $SigningDirectory -Force | Out-Null
$credentials = @{}

foreach ($definition in $definitions) {
    $storeFile = Join-Path $SigningDirectory $definition.File
    if (Test-Path -LiteralPath $storeFile) {
        throw "Signing file already exists without a credential inventory: $storeFile"
    }

    $bytes = New-Object byte[] 32
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    $random.GetBytes($bytes)
    $random.Dispose()
    $password = [Convert]::ToBase64String($bytes).TrimEnd("=").Replace("+", "A").Replace("/", "B")
    $env:TEREKA_KEYSTORE_PASSWORD = $password
    try {
        & $keytool -genkeypair -v -storetype PKCS12 -keystore $storeFile `
            -alias $definition.Alias -keyalg RSA -keysize 4096 -validity 10000 `
            -dname "CN=$($definition.CommonName), OU=Mobile, O=Methaltech, L=Kampala, ST=Central, C=UG" `
            -storepass:env TEREKA_KEYSTORE_PASSWORD -keypass:env TEREKA_KEYSTORE_PASSWORD | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw "Could not generate the $($definition.Name) production signing key."
        }
        $credentials[$definition.Name] = [pscustomobject]@{
            StoreFile = $storeFile
            Alias = $definition.Alias
            Password = ConvertTo-SecureString $password -AsPlainText -Force
        }
    } finally {
        Remove-Item Env:TEREKA_KEYSTORE_PASSWORD -ErrorAction SilentlyContinue
        $password = $null
        [Array]::Clear($bytes, 0, $bytes.Length)
    }
}

$credentials | Export-Clixml -LiteralPath $credentialFile -Force
$principal = [Security.Principal.WindowsIdentity]::GetCurrent().Name
& icacls.exe $SigningDirectory /inheritance:r /grant:r "${principal}:(OI)(CI)F" "SYSTEM:(OI)(CI)F" | Out-Null
if ($LASTEXITCODE -ne 0) {
    throw "Could not restrict signing-directory permissions."
}

Write-Host "PRODUCTION_SIGNING=CREATED"
Write-Host "SIGNING_DIRECTORY=$SigningDirectory"
Write-Warning "Back up this directory securely before distributing the APKs beyond the connected test phone."
