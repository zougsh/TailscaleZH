param(
    [Parameter(Mandatory=$true)][string]$SetupPath,
    [string]$OutputDirectory
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
if (-not $OutputDirectory) { $OutputDirectory = Join-Path (Split-Path $root -Parent) 'dist\TailscaleZH-1.0.6' }
$version = '1.0.6'
if (Test-Path -LiteralPath $OutputDirectory) { throw "Release directory already exists; refusing to overwrite: $OutputDirectory" }
$exe = Join-Path $root 'TailscaleZH.exe'
foreach ($path in @($SetupPath,$exe)) {
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { throw "Missing release input: $path" }
    $info = (Get-Item -LiteralPath $path).VersionInfo
    if ($info.ProductVersion -ne $version -or $info.CompanyName -ne '1TaxChina') { throw "Release metadata mismatch: $path" }
}
$blocked = @(('headscale.' + '1taxchina.com'))
function Assert-PublicFile([string]$Path) {
    $data = [IO.File]::ReadAllBytes($Path)
    $text = [Text.Encoding]::UTF8.GetString($data)
    foreach ($pattern in $blocked) { if ($text.Contains($pattern)) { throw "Private release pattern detected in $Path" } }
    if ($text -match '(?i)[A-Z]:\\Users\\(?!Public\\|Default\\)[^\\\s]+\\') { throw "Personal user path detected in $Path" }
}
Assert-PublicFile $exe
New-Item -ItemType Directory -Path $OutputDirectory | Out-Null
$stage = Join-Path ([IO.Path]::GetTempPath()) ('TailscaleZH-release-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $stage | Out-Null
try {
    $portable = Join-Path $stage 'portable'
    $source = Join-Path $stage 'source'
    New-Item -ItemType Directory -Path $portable,$source | Out-Null
    foreach ($file in @('TailscaleZH.exe','LICENSE','THIRD_PARTY_NOTICES.txt','README.md','config.example.json')) {
        Assert-PublicFile (Join-Path $root $file)
        Copy-Item -LiteralPath (Join-Path $root $file) -Destination $portable
    }
    $sourceFiles = @('go.mod','go.sum','branding.go','branding_test.go','main.go','win32.go','win32_test.go','toast.go','toast_test.go','external.go','external_test.go','api.go','api_test.go','autostart.go','autostart_test.go','ui.go','genicon.go','icon.ico','rsrc_windows_amd64.syso','versioninfo.json','build.bat','README.md','RELEASE_NOTES.md','LICENSE','THIRD_PARTY_NOTICES.txt','config.example.json')
    foreach ($file in $sourceFiles) {
        Assert-PublicFile (Join-Path $root $file)
        Copy-Item -LiteralPath (Join-Path $root $file) -Destination $source
    }
    foreach ($dir in @('assets','tailscale','tests')) {
        Copy-Item -LiteralPath (Join-Path $root $dir) -Destination $source -Recurse
    }
    $packageSource = Join-Path $source 'packaging'
    New-Item -ItemType Directory -Path $packageSource | Out-Null
    foreach ($file in @('build-setup.ps1','setup.ps1','setup.tests.ps1','SetupBootstrap.cs','release.ps1','bundle.ps1','bundle.tests.ps1','build-portable.bat','install.bat','uninstall.bat','README.txt')) {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot $file) -Destination $packageSource
    }
    Get-ChildItem -LiteralPath $source -File -Recurse | ForEach-Object { Assert-PublicFile $_.FullName }
    Copy-Item -LiteralPath $SetupPath -Destination (Join-Path $OutputDirectory "TailscaleZH-Setup-$version.exe")
    Compress-Archive -Path (Join-Path $portable '*') -DestinationPath (Join-Path $OutputDirectory "TailscaleZH-Portable-$version-windows-amd64.zip")
    Compress-Archive -Path (Join-Path $source '*') -DestinationPath (Join-Path $OutputDirectory "TailscaleZH-Source-$version.zip")
    Copy-Item -LiteralPath (Join-Path $root 'RELEASE_NOTES.md') -Destination $OutputDirectory
    Get-ChildItem -LiteralPath $OutputDirectory -File | Sort-Object Name | ForEach-Object {
        (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash + '  ' + $_.Name
    } | Set-Content -LiteralPath (Join-Path $OutputDirectory 'SHA256SUMS.txt') -Encoding ASCII
    Write-Host "Release ready: $OutputDirectory"
    Write-Host "Reviewed source stage: $source"
    # Keep reviewed source for publishing; no credentials or personal configuration are copied.
} catch {
    Write-Error -ErrorAction Continue $_
    exit 1
}
