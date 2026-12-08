# Safe regression tests: load function definitions only; never execute bundle actions.
$ErrorActionPreference = 'Stop'
$tokens = $null
$errors = $null
$script = [Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot 'bundle.ps1'), [ref]$tokens, [ref]$errors)
if ($errors.Count) { throw $errors[0] }
foreach ($node in $script.EndBlock.Statements) {
    if ($node -is [Management.Automation.Language.FunctionDefinitionAst]) {
        . ([scriptblock]::Create($node.Extent.Text))
    }
}
$AppDir = 'C:\Program Files\TailscaleZH'
$OwnerFile = "$AppDir\.tszh-owned-service"
$ExpectedServicePath = '"C:\Program Files\TailscaleZH\tailscaled.exe"'
$Payload = @('tailscaled.exe','tailscale.exe')
$ServiceName = 'Tailscale'
function Expect-Failure([scriptblock]$Test) {
    $failed = $false
    try { & $Test } catch { $failed = $true }
    if (-not $failed) { throw 'Expected rejection did not occur.' }
}
function Test-Path { param($LiteralPath,$PathType) return $script:MarkerExists }
function Get-Content { param($LiteralPath,[switch]$Raw) if ($Raw) { return $script:Marker }; return $script:Manifest }
$script:MarkerExists = $true
$script:Marker = $ExpectedServicePath
Assert-OwnedService ([pscustomobject]@{PathName=$ExpectedServicePath})
Expect-Failure { Assert-OwnedService ([pscustomobject]@{PathName='"C:\Program Files\Tailscale\tailscaled.exe"'}) }
Expect-Failure { Assert-OwnedService ([pscustomobject]@{PathName=$ExpectedServicePath + ' /subprocess'}) }
Expect-Failure { Assert-OwnedService $null }
$script:MarkerExists = $false
Expect-Failure { Assert-OwnedService ([pscustomobject]@{PathName=$ExpectedServicePath}) }
$script:MarkerExists = $true
$script:Marker = 'not our marker'
Expect-Failure { Assert-OwnedService ([pscustomobject]@{PathName=$ExpectedServicePath}) }

function Get-CimInstance { param($ClassName,$Filter) throw 'simulated access denied' }
Expect-Failure { Get-Backend }
function Get-CimInstance { param($ClassName,$Filter) return $null }
if ($null -ne (Get-Backend)) { throw 'Absent service not recognized.' }
$script:Registered = $false
function New-Service {
    param($Name,$BinaryPathName,$StartupType,$DisplayName)
    if ($BinaryPathName -cne '"C:\Program Files\TailscaleZH\tailscaled.exe"' -or $BinaryPathName -match '/subprocess') { throw 'Invalid service executable quoting.' }
    if ($Name -ne 'Tailscale' -or $StartupType -ne 'Automatic') { throw 'Invalid service configuration.' }
    $script:Registered = $true
}
Register-Backend
if (-not $script:Registered) { throw 'Registration was not called.' }
$script:Registered = $false
function Get-CimInstance { param($ClassName,$Filter) return [pscustomobject]@{PathName='"C:\Program Files\Tailscale\tailscaled.exe"'} }
Expect-Failure { Register-Backend }
if ($script:Registered) { throw 'Existing official service was overwritten.' }

$hash = 'A' * 64
$script:Manifest = @("$hash  tailscaled.exe", "$hash  tailscale.exe")
function Get-Item { param($LiteralPath) return [pscustomobject]@{Attributes=0} }
function Get-FileHash { param($LiteralPath,$Algorithm) return [pscustomobject]@{Hash=$script:ActualHash} }
function Assert-OfficialBinary { param($Path,$Publisher) }
$script:ActualHash = $hash
Assert-Bundle 'C:\mock'
$script:ActualHash = 'B' * 64
Expect-Failure { Assert-Bundle 'C:\mock' }
$script:ActualHash = $hash
$script:Manifest = @("$hash  tailscaled.exe", "$hash  tailscaled.exe")
Expect-Failure { Assert-Bundle 'C:\mock' }
$script:Manifest = @("$hash  tailscaled.exe", "$hash  ..\tailscale.exe")
Expect-Failure { Assert-Bundle 'C:\mock' }
$script:Manifest = @("$hash  tailscaled.exe")
Expect-Failure { Assert-Bundle 'C:\mock' }
Write-Host 'Bundle ownership, service read-error and manifest regression tests passed; no service commands executed.'
