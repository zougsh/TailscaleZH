param(
    [Parameter(Mandatory=$true)][ValidateSet('Build','Install','Uninstall')][string]$Action,
    [string]$OfficialDirectory = "$env:ProgramFiles\Tailscale",
    [string]$TailscaleVersion = '1.104.7',
    [string]$TailscaleLicense = "$PSScriptRoot\tailscale-LICENSE.txt",
    [string]$WintunLicense = "$PSScriptRoot\wintun-LICENSE.txt"
)
$ErrorActionPreference = 'Stop'
$AppDir = Join-Path $env:ProgramFiles 'TailscaleZH'
$ServiceName = 'Tailscale'
$OwnerFile = Join-Path $AppDir '.tszh-owned-service'
$ExpectedServicePath = '"' + (Join-Path $AppDir 'tailscaled.exe') + '"'
$Payload = @('TailscaleZH.exe','tailscaled.exe','tailscale.exe','wintun.dll','install.bat','uninstall.bat','bundle.ps1','README.txt','tailscale-LICENSE.txt','wintun-LICENSE.txt')

function Assert-Administrator {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    if (-not ([Security.Principal.WindowsPrincipal]$identity).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
        throw 'Run this script as Administrator.'
    }
}
function Get-Backend {
    # Query failures are fatal, not equivalent to an absent service.
    return Get-CimInstance Win32_Service -Filter "Name='Tailscale'"
}
function Assert-OwnedService($backend) {
    if (-not (Test-Path -LiteralPath $OwnerFile -PathType Leaf) -or
        (Get-Content -LiteralPath $OwnerFile -Raw).Trim() -cne $ExpectedServicePath -or
        -not $backend -or $backend.PathName -ine $ExpectedServicePath) {
        throw 'Service ownership cannot be verified. Existing Tailscale service will not be changed.'
    }
}
function Register-Backend {
    # New-Service uses the service API directly, preserving executable path quotes.
    if (Get-Backend) { throw 'A service appeared during installation; no service changes made.' }
    New-Service -Name $ServiceName -BinaryPathName $ExpectedServicePath -StartupType Automatic -DisplayName 'Tailscale' | Out-Null
}
function Invoke-ServiceCommand([string[]]$Arguments) {
    & "$env:SystemRoot\System32\sc.exe" @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Service command failed ($LASTEXITCODE)." }
}
function Assert-OfficialBinary([string]$Path, [string]$Publisher) {
    $signature = Get-AuthenticodeSignature -LiteralPath $Path
    if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Subject -notmatch $Publisher) {
        throw "Invalid official signature: $Path"
    }
}
function Assert-Bundle([string]$Directory) {
    $manifest = Join-Path $Directory 'SHA256SUMS.txt'
    $lines = @(Get-Content -LiteralPath $manifest)
    if ($lines.Count -ne $Payload.Count) { throw 'Invalid bundle manifest.' }
    $seen = @{}
    foreach ($line in $lines) {
        if ($line -notmatch '^([0-9A-Fa-f]{64})  ([A-Za-z0-9_.-]+)$') { throw 'Invalid hash line.' }
        $hash, $name = $Matches[1], $Matches[2]
        if ($name -cnotin $Payload -or $seen.ContainsKey($name)) { throw 'Unexpected or duplicate payload.' }
        $seen[$name] = $true
        $path = Join-Path $Directory $name
        if ((Get-Item -LiteralPath $path).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Payload links are not allowed.' }
        if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ine $hash) { throw "Hash mismatch: $name" }
    }
    Assert-OfficialBinary (Join-Path $Directory 'tailscaled.exe') 'O=Tailscale Inc\.'
    Assert-OfficialBinary (Join-Path $Directory 'tailscale.exe') 'O=Tailscale Inc\.'
    Assert-OfficialBinary (Join-Path $Directory 'wintun.dll') 'O=WireGuard LLC'
}

try {
    if ($Action -eq 'Build') {
        $root = Split-Path $PSScriptRoot -Parent
        foreach ($file in @('tailscaled.exe','tailscale.exe','wintun.dll')) {
            $path = Join-Path $OfficialDirectory $file
            $publisher = if ($file -eq 'wintun.dll') { 'O=WireGuard LLC' } else { 'O=Tailscale Inc\.' }
            Assert-OfficialBinary $path $publisher
            if ($file -ne 'wintun.dll' -and (Get-Item -LiteralPath $path).VersionInfo.ProductVersion -notmatch ('^' + [regex]::Escape($TailscaleVersion) + '($|-)')) {
                throw "Expected official Tailscale version $TailscaleVersion`: $path"
            }
        }
        foreach ($license in @($TailscaleLicense,$WintunLicense)) {
            if (-not (Test-Path -LiteralPath $license -PathType Leaf) -or (Get-Item -LiteralPath $license).Length -eq 0) {
                throw "Provide the corresponding original distribution license: $license"
            }
        }
        $stage = Join-Path ([IO.Path]::GetTempPath()) ('TailscaleZH-' + [guid]::NewGuid().ToString('N'))
        New-Item -ItemType Directory -Path $stage | Out-Null
        try {
            Copy-Item -LiteralPath (Join-Path $root 'TailscaleZH.exe') -Destination $stage
            foreach ($file in @('tailscaled.exe','tailscale.exe','wintun.dll')) { Copy-Item -LiteralPath (Join-Path $OfficialDirectory $file) -Destination $stage }
            foreach ($file in @('install.bat','uninstall.bat','bundle.ps1','README.txt')) { Copy-Item -LiteralPath (Join-Path $PSScriptRoot $file) -Destination $stage }
            Copy-Item -LiteralPath $TailscaleLicense -Destination (Join-Path $stage 'tailscale-LICENSE.txt')
            Copy-Item -LiteralPath $WintunLicense -Destination (Join-Path $stage 'wintun-LICENSE.txt')
            $hashes = foreach ($file in ($Payload | Sort-Object)) { (Get-FileHash -LiteralPath (Join-Path $stage $file) -Algorithm SHA256).Hash + '  ' + $file }
            $hashes | Set-Content -LiteralPath (Join-Path $stage 'SHA256SUMS.txt') -Encoding ASCII
            Assert-Bundle $stage
            $dist = Join-Path (Split-Path $root -Parent) 'dist'
            New-Item -ItemType Directory -Force -Path $dist | Out-Null
            $zip = Join-Path $dist "TailscaleZH-1.0.1-backend-$TailscaleVersion.zip"
            if (Test-Path -LiteralPath $zip) { throw "Output already exists; refusing to overwrite: $zip" }
            Compress-Archive -Path (Join-Path $stage '*') -DestinationPath $zip
            Write-Host "Created $zip"
        } finally {
            Remove-Item -LiteralPath $stage -Recurse -Force
        }
    } elseif ($Action -eq 'Install') {
        Assert-Administrator
        if (Get-Backend) { throw 'A Tailscale service already exists. Nothing changed; use the existing installation.' }
        if (Test-Path -LiteralPath $AppDir) { throw 'Destination already exists. Refusing to overwrite existing files.' }
        Assert-Bundle $PSScriptRoot
        New-Item -ItemType Directory -Path $AppDir | Out-Null
        foreach ($file in ($Payload + @('SHA256SUMS.txt'))) { Copy-Item -LiteralPath (Join-Path $PSScriptRoot $file) -Destination $AppDir }
        # Recheck immediately before registration; New-Service never replaces a service.
        Register-Backend
        $ExpectedServicePath | Set-Content -LiteralPath $OwnerFile -Encoding UTF8
        Assert-OwnedService (Get-Backend)
        Start-Service -Name $ServiceName
        (Get-Service -Name $ServiceName).WaitForStatus('Running', [TimeSpan]::FromSeconds(30))
        $run = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
        New-Item -Path $run -Force | Out-Null
        New-ItemProperty -Path $run -Name 'TailscaleZH' -PropertyType String -Value ('"' + (Join-Path $AppDir 'TailscaleZH.exe') + '"') -Force | Out-Null
        Write-Host 'Installed. Start TailscaleZH.exe manually; no GUI was launched by this installer.'
    } else {
        Assert-Administrator
        $backend = Get-Backend
        Assert-OwnedService $backend
        # Refuse directory links or unexpected files rather than deleting someone else's data.
        if ((Get-Item -LiteralPath $AppDir).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Installation directory must not be a link.' }
        $allowed = $Payload + @('SHA256SUMS.txt','.tszh-owned-service')
        foreach ($item in (Get-ChildItem -LiteralPath $AppDir -Force)) {
            if ($item.PSIsContainer -or $item.Name -cnotin $allowed -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'Unexpected installation contents; remove manually after review.' }
        }
        $tray = @(Get-CimInstance Win32_Process -Filter "Name='TailscaleZH.exe'" | Where-Object { $_.ExecutablePath -ieq (Join-Path $AppDir 'TailscaleZH.exe') })
        if ($tray.Count) { throw 'Close this installation of TailscaleZH before uninstalling. No process was terminated.' }
        Stop-Service -Name $ServiceName
        (Get-Service -Name $ServiceName).WaitForStatus('Stopped', [TimeSpan]::FromSeconds(30))
        Assert-OwnedService (Get-Backend)
        Invoke-ServiceCommand @('delete',$ServiceName)
        $run = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
        $value = (Get-ItemProperty -Path $run -Name 'TailscaleZH' -ErrorAction SilentlyContinue).'TailscaleZH'
        if ($value -ceq ('"' + (Join-Path $AppDir 'TailscaleZH.exe') + '"')) { Remove-ItemProperty -Path $run -Name 'TailscaleZH' }
        Remove-Item -LiteralPath $AppDir -Recurse -Force
        Write-Host 'Uninstalled owned service and program files. ProgramData and network identity were retained.'
    }
} catch {
    Write-Error -ErrorAction Continue $_
    exit 1
}
