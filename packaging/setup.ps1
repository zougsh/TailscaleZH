param(
    [ValidateSet('Install','Uninstall')][string]$Action = 'Install',
    [string]$InstallRoot
)
$ErrorActionPreference = 'Stop'
$AppVersion = '1.0.6'
$AppId = 'TailscaleZH.UserShell.v1'
$PayloadNames = @('TailscaleZH.exe','setup.ps1','uninstall.cmd','LICENSE','README.md','THIRD_PARTY_NOTICES.txt')
$MarkerName = '.tailscalezh-owner.json'
$RegistryPath = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\TailscaleZH'

function Get-FullPath([string]$Path) {
    if (-not [IO.Path]::IsPathRooted($Path) -or $Path.StartsWith('\\')) { throw '只接受本机绝对路径。' }
    return [IO.Path]::GetFullPath($Path).TrimEnd('\')
}
function Assert-NoLinks([string]$Path) {
    $current = Get-FullPath $Path
    while ($current) {
        if (Test-Path -LiteralPath $current) {
            if ((Get-Item -LiteralPath $current -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
                throw "拒绝链接或重解析点：$current"
            }
        }
        $parent = Split-Path -Path $current -Parent
        if ($parent -eq $current) { break }
        $current = $parent
    }
}
function Open-AutostartKey {
    return [Microsoft.Win32.Registry]::CurrentUser.OpenSubKey('Software\Microsoft\Windows\CurrentVersion\Run', $true)
}
function Read-AutostartValue($Key, [int]$ExpectedLength) {
    if (-not ('TailscaleZH.RawRunValue' -as [type])) {
        Add-Type -TypeDefinition @'
using System;
using System.ComponentModel;
using System.Runtime.InteropServices;
using Microsoft.Win32;
using Microsoft.Win32.SafeHandles;
namespace TailscaleZH {
    public sealed class RawRunValue {
        public uint Type;
        public uint Length;
        public byte[] Data;
        [DllImport("advapi32.dll", EntryPoint="RegQueryValueExW", CharSet=CharSet.Unicode, ExactSpelling=true)]
        private static extern int Query(SafeRegistryHandle key, string name, IntPtr reserved, out uint type, byte[] data, ref uint length);
        public static RawRunValue Read(RegistryKey key, int expectedLength) {
            uint type, length = 0;
            int status = Query(key.Handle, "TailscaleZH", IntPtr.Zero, out type, null, ref length);
            if (status == 2) return null;
            if (status != 0) throw new Win32Exception(status);
            var value = new RawRunValue { Type=type, Length=length };
            if (type != 1 || length != expectedLength) return value;
            var data = new byte[expectedLength];
            status = Query(key.Handle, "TailscaleZH", IntPtr.Zero, out type, data, ref length);
            if (status != 0) throw new Win32Exception(status);
            value.Type = type;
            value.Length = length;
            value.Data = data;
            return value;
        }
    }
}
'@
    }
    return [TailscaleZH.RawRunValue]::Read($Key, $ExpectedLength)
}
function Test-OwnedAutostart($Key, [string]$Command) {
    $expected = [Text.Encoding]::Unicode.GetBytes($Command + [char]0)
    $value = Read-AutostartValue $Key $expected.Length
    if ($null -eq $value -or $value.Type -ne 1 -or $value.Length -ne $expected.Length -or $null -eq $value.Data -or $value.Data.Length -ne $expected.Length) { return $false }
    for ($i = 0; $i -lt $expected.Length; $i++) {
        if ($value.Data[$i] -ne $expected[$i]) { return $false }
    }
    return $true
}
function Remove-OwnedAutostart([string]$Root) {
    $command = '"' + (Join-Path (Get-FullPath $Root) 'TailscaleZH.exe') + '"'
    $key = Open-AutostartKey
    if ($null -eq $key) { return }
    try {
        if (-not (Test-OwnedAutostart $key $command)) { return }
        # Reread ownership immediately before deleting just this value, never the Run key.
        if (Test-OwnedAutostart $key $command) { $key.DeleteValue('TailscaleZH', $true) }
    } finally { $key.Close() }
}
function Get-Registration([string]$Root) {
    return [ordered]@{
        DisplayName = 'Tailscale中文版 / TailscaleZH'
        DisplayVersion = $AppVersion
        Publisher = '1TaxChina'
        InstallLocation = $Root
        DisplayIcon = (Join-Path $Root 'TailscaleZH.exe')
        UninstallString = ('"' + $env:SystemRoot + '\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "' + (Join-Path $Root 'setup.ps1') + '" -Action Uninstall')
        NoModify = 1
        NoRepair = 1
        TailscaleZHOwner = $AppId
    }
}
function Assert-OwnedDirectory([string]$Root) {
    Assert-NoLinks $Root
    if (-not (Test-Path -LiteralPath $Root -PathType Container)) { throw '安装目录不存在。' }
    $allowed = $PayloadNames + @($MarkerName)
    $items = @(Get-ChildItem -LiteralPath $Root -Force)
    if ($items.Count -ne $allowed.Count) { throw '安装目录包含意外文件或缺失文件；拒绝覆盖或删除。' }
    foreach ($item in $items) {
        if ($item.PSIsContainer -or $item.Name -cnotin $allowed -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw "拒绝意外文件、目录或链接：$($item.Name)"
        }
    }
    $owner = Get-Content -LiteralPath (Join-Path $Root $MarkerName) -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($owner.AppId -cne $AppId -or $owner.Root -ine $Root -or $owner.Version -cne $AppVersion) { throw '安装目录归属不匹配。' }
    $properties = @($owner.Hashes.PSObject.Properties)
    if ($properties.Count -ne $PayloadNames.Count) { throw '文件归属清单不完整。' }
    foreach ($name in $PayloadNames) {
        $expected = $owner.Hashes.$name
        if ($expected -notmatch '^[0-9A-Fa-f]{64}$' -or (Get-FileHash -LiteralPath (Join-Path $Root $name) -Algorithm SHA256).Hash -ine $expected) {
            throw "安装文件已被修改，拒绝覆盖或删除：$name"
        }
    }
}
function Assert-AppClosed([string]$Root) {
    $expected = Join-Path $Root 'TailscaleZH.exe'
    foreach ($process in @(Get-CimInstance Win32_Process -Filter "Name='TailscaleZH.exe'")) {
        if (-not $process.ExecutablePath) { throw '无法确认运行中的 TailscaleZH 路径，请先退出应用。' }
        if ($process.ExecutablePath -ieq $expected) { throw '请先退出本安装目录中的 TailscaleZH，再升级或卸载；不会终止任何进程。' }
    }
}
function Get-BackendNotice {
    $backend = Get-CimInstance Win32_Service -Filter "Name='Tailscale'"
    if (-not $backend) { return '未检测到官方 Tailscale 后台服务。本安装包仅含中文外壳，不含 VPN 服务/驱动。请先从 https://tailscale.com/download/windows 安装官方 Windows 客户端，然后运行 TailscaleZH。不会自动联网或安装。' }
    return '已检测到官方 Tailscale 后台服务，将复用现有服务；未更改服务、网络或登录状态。'
}
function Get-ShortcutPaths {
    $programs = [Environment]::GetFolderPath('Programs')
    $desktop = [Environment]::GetFolderPath('DesktopDirectory')
    if (-not $programs -or -not $desktop) { throw '无法确定当前用户的开始菜单或桌面目录。' }
    return @((Join-Path $programs 'TailscaleZH.lnk'), (Join-Path $desktop 'TailscaleZH.lnk'))
}
function Assert-Integrations([string]$Root, [string[]]$Shortcuts, [bool]$Existing) {
    $values = Get-Registration $Root
    if (Test-Path -LiteralPath $RegistryPath) {
        if (-not $Existing) { throw '添加/删除程序中已存在同名条目，拒绝接管。' }
        $key = Get-Item -LiteralPath $RegistryPath
        if ($key.SubKeyCount -ne 0 -or @($key.GetValueNames()).Count -ne $values.Count) { throw '卸载注册项包含未知内容。' }
        foreach ($name in $values.Keys) {
            if ($key.GetValue($name) -cne $values[$name]) { throw "卸载注册项归属不匹配：$name" }
        }
    }
    foreach ($path in $Shortcuts) {
        Assert-NoLinks $path
        if (Test-Path -LiteralPath $path) {
            if (-not $Existing -or -not (Test-Path -LiteralPath $path -PathType Leaf)) { throw "快捷方式已被占用：$path" }
            $shortcut = (New-Object -ComObject WScript.Shell).CreateShortcut($path)
            if ($shortcut.TargetPath -ine (Join-Path $Root 'TailscaleZH.exe') -or $shortcut.Arguments -ne '' -or $shortcut.WorkingDirectory -ine $Root) {
                throw "快捷方式归属不匹配：$path"
            }
        }
    }
}
function Register-Integrations([string]$Root, [string[]]$Shortcuts) {
    foreach ($path in $Shortcuts) {
        $shortcut = (New-Object -ComObject WScript.Shell).CreateShortcut($path)
        $shortcut.TargetPath = Join-Path $Root 'TailscaleZH.exe'
        $shortcut.WorkingDirectory = $Root
        $shortcut.Arguments = ''
        $shortcut.Description = 'Tailscale 中文外壳；复用官方后台服务'
        $shortcut.Save()
    }
    New-Item -Path $RegistryPath -Force | Out-Null
    $values = Get-Registration $Root
    foreach ($name in $values.Keys) {
        $type = if ($values[$name] -is [int]) { 'DWord' } else { 'String' }
        New-ItemProperty -LiteralPath $RegistryPath -Name $name -Value $values[$name] -PropertyType $type -Force | Out-Null
    }
}
function Invoke-Setup([string]$Mode, [string]$Root, [bool]$Isolated, [string]$Source) {
    $Root = Get-FullPath $Root
    Assert-NoLinks $Root
    $existing = Test-Path -LiteralPath $Root
    if ($existing) { Assert-OwnedDirectory $Root }
    if ($Mode -eq 'Uninstall' -and -not $existing) { throw '安装目录不存在；没有删除任何内容。' }
    Assert-AppClosed $Root
    $shortcuts = @()
    if (-not $Isolated) {
        $shortcuts = @(Get-ShortcutPaths)
        Assert-Integrations $Root $shortcuts $existing
    }
    if ($Mode -eq 'Uninstall') {
        if (-not $Isolated) {
            Remove-OwnedAutostart $Root
            foreach ($path in $shortcuts) { if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path -Force } }
            if (Test-Path -LiteralPath $RegistryPath) { Remove-Item -LiteralPath $RegistryPath }
        }
        # No recursive deletion: the complete fixed file set was checked above.
        foreach ($name in ($PayloadNames + @($MarkerName))) { Remove-Item -LiteralPath (Join-Path $Root $name) -Force }
        Remove-Item -LiteralPath $Root
        Write-Host 'TailscaleZH 中文外壳已卸载；官方 Tailscale 服务、数据和网络状态均未改动。'
        return
    }
    if ((Get-FullPath $Source) -ieq $Root) { throw '不能从安装目录覆盖自身。' }
    foreach ($name in $PayloadNames) {
        $path = Join-Path $Source $name
        Assert-NoLinks $path
        if (-not (Test-Path -LiteralPath $path -PathType Leaf) -or (Get-Item -LiteralPath $path).Length -eq 0) { throw "安装源缺失或为空：$name" }
    }
    # Query errors are fatal and occur before any file/registration change.
    $notice = Get-BackendNotice
    if (-not $existing) { New-Item -ItemType Directory -Path $Root | Out-Null }
    foreach ($name in $PayloadNames) { Copy-Item -LiteralPath (Join-Path $Source $name) -Destination (Join-Path $Root $name) -Force }
    $hashes = [ordered]@{}
    foreach ($name in $PayloadNames) { $hashes[$name] = (Get-FileHash -LiteralPath (Join-Path $Root $name) -Algorithm SHA256).Hash }
    [ordered]@{AppId=$AppId; Root=$Root; Version=$AppVersion; Hashes=$hashes} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $Root $MarkerName) -Encoding UTF8
    if (-not $Isolated) { Register-Integrations $Root $shortcuts }
    Write-Host "TailscaleZH $AppVersion 中文外壳已安装：$Root"
    Write-Host $notice
    Write-Host '不会自动启动应用。可从桌面或开始菜单手动启动。'
}

try {
    $isolated = $PSBoundParameters.ContainsKey('InstallRoot')
    if ($isolated) {
        $root = Get-FullPath $InstallRoot
        $temp = (Get-FullPath ([IO.Path]::GetTempPath())) + '\'
        if (-not $root.StartsWith($temp, [StringComparison]::OrdinalIgnoreCase)) { throw '-InstallRoot 仅供临时目录隔离测试，不会写入真实快捷方式或注册表。' }
    } else {
        $root = Join-Path ([Environment]::GetFolderPath('LocalApplicationData')) 'Programs\TailscaleZH'
    }
    Invoke-Setup $Action $root $isolated $PSScriptRoot
} catch {
    Write-Error -ErrorAction Continue ("TailscaleZH 安装/卸载失败：" + $_.Exception.Message + ' 未操作官方服务；如已有部分外壳文件，请保留并检查，不会强行清理。')
    exit 1
}
