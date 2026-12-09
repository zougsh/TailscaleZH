param(
    [string]$PayloadPath = (Join-Path (Split-Path $PSScriptRoot -Parent) 'TailscaleZH.exe'),
    [string]$OutputDirectory = (Join-Path (Split-Path $PSScriptRoot -Parent) ('dist-setup-1.0.6-' + [guid]::NewGuid().ToString('N')))
)
$ErrorActionPreference = 'Stop'
$version = '1.0.6'

function Assert-BuildPath([string]$Path) {
    if (-not [IO.Path]::IsPathRooted($Path) -or $Path.StartsWith('\\')) { throw '只接受本机绝对路径。' }
    $current = [IO.Path]::GetFullPath($Path)
    while ($current) {
        if ((Test-Path -LiteralPath $current) -and ((Get-Item -LiteralPath $current -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw "拒绝构建路径中的链接：$current" }
        $parent = Split-Path $current -Parent
        if ($parent -eq $current) { break }
        $current = $parent
    }
}

try {
    Assert-BuildPath $PayloadPath
    Assert-BuildPath $OutputDirectory
    $PayloadPath = [IO.Path]::GetFullPath($PayloadPath)
    $OutputDirectory = [IO.Path]::GetFullPath($OutputDirectory)
    if (Test-Path -LiteralPath $OutputDirectory) { throw "输出目录已存在，拒绝覆盖：$OutputDirectory" }
    if (-not (Test-Path -LiteralPath $PayloadPath -PathType Leaf) -or (Get-Item -LiteralPath $PayloadPath).Length -eq 0) { throw "缺少应用程序：$PayloadPath。先构建 TailscaleZH.exe。" }
    $root = Split-Path $PSScriptRoot -Parent
    $sources = [ordered]@{
        'TailscaleZH.exe' = $PayloadPath
        'setup.ps1' = (Join-Path $PSScriptRoot 'setup.ps1')
        'LICENSE' = (Join-Path $root 'LICENSE')
        'README.md' = (Join-Path $root 'README.md')
        'THIRD_PARTY_NOTICES.txt' = (Join-Path $root 'THIRD_PARTY_NOTICES.txt')
    }
    $bootstrap = Join-Path $PSScriptRoot 'SetupBootstrap.cs'
    $icon = Join-Path $root 'icon.ico'
    foreach ($path in @($sources.Values) + @($bootstrap,$icon)) {
        Assert-BuildPath $path
        if (-not (Test-Path -LiteralPath $path -PathType Leaf) -or (Get-Item -LiteralPath $path).Length -eq 0) { throw "缺少构建输入：$path" }
    }
    $compiler = Join-Path $env:SystemRoot 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
    if (-not (Test-Path -LiteralPath $compiler)) { throw '缺少 Windows .NET Framework 4.x C# 编译器；不会联网下载工具。' }
    New-Item -ItemType Directory -Path $OutputDirectory | Out-Null
    $stage = Join-Path $OutputDirectory 'payload'
    New-Item -ItemType Directory -Path $stage | Out-Null
    foreach ($name in $sources.Keys) { Copy-Item -LiteralPath $sources[$name] -Destination (Join-Path $stage $name) }
    @('@echo off', 'setlocal DisableDelayedExpansion', '"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "%~dp0setup.ps1" -Action Uninstall', 'set "result=%errorlevel%"', 'if not "%result%"=="0" echo TailscaleZH uninstall failed. See the error above.', 'pause', 'exit /b %result%') | Set-Content -LiteralPath (Join-Path $stage 'uninstall.cmd') -Encoding ASCII
    # Construct the ZIP from the explicit allowlist, never a wildcard directory scan.
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zipPath = Join-Path $OutputDirectory 'payload.zip'
    $archive = [IO.Compression.ZipFile]::Open($zipPath, [IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($name in (@($sources.Keys) + @('uninstall.cmd'))) {
            [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, (Join-Path $stage $name), $name, [IO.Compression.CompressionLevel]::Optimal) | Out-Null
        }
    } finally { $archive.Dispose() }
    $target = Join-Path $OutputDirectory "TailscaleZH-Setup-$version.exe"
    & $compiler /nologo /target:winexe /platform:x64 /optimize+ '/reference:System.Windows.Forms.dll' '/reference:System.IO.Compression.dll' '/reference:System.IO.Compression.FileSystem.dll' ('/win32icon:' + $icon) ('/resource:' + $zipPath + ',payload.zip') ('/out:' + $target) $bootstrap
    if ($LASTEXITCODE -ne 0) { throw "C# 引导程序编译失败，退出码 $LASTEXITCODE。" }
    if (-not (Test-Path -LiteralPath $target -PathType Leaf)) { throw '编译器未生成安装程序。' }
    $metadata = (Get-Item -LiteralPath $target).VersionInfo
    if ($metadata.FileVersion -ne '1.0.6.0' -or $metadata.ProductName -ne 'TailscaleZH' -or $metadata.CompanyName -ne '1TaxChina') { throw '安装程序产品元数据校验失败。' }
    $hash = (Get-FileHash -LiteralPath $target -Algorithm SHA256).Hash
    "$hash  $([IO.Path]::GetFileName($target))" | Set-Content -LiteralPath (Join-Path $OutputDirectory 'SHA256SUMS.txt') -Encoding ASCII
    Write-Host "已生成：$target"
    Write-Host '仅含中文外壳及其许可证/说明，不含官方 VPN 后台或驱动。未执行安装程序。'
    Write-Host '可使用安装程序 /verify 仅验证提取和清理，不启动安装、不弹 GUI、不修改注册表。'
} catch {
    Write-Error -ErrorAction Continue $_
    exit 1
}
