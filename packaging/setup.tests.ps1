# Windows PowerShell 5.1; safe fixture tests only, no real integrations/service actions.
$ErrorActionPreference = 'Stop'
$tokens = $null
$parseErrors = $null
$setupPath = Join-Path $PSScriptRoot 'setup.ps1'
$ast = [Management.Automation.Language.Parser]::ParseFile($setupPath, [ref]$tokens, [ref]$parseErrors)
if ($parseErrors.Count) { throw $parseErrors[0] }
# Load constants and functions, deliberately excluding the entry-point try block.
foreach ($node in $ast.EndBlock.Statements) {
    if ($node -is [Management.Automation.Language.FunctionDefinitionAst] -or $node -is [Management.Automation.Language.AssignmentStatementAst]) {
        . ([scriptblock]::Create($node.Extent.Text))
    }
}
function Expect-NativeFailure([string]$ScriptPath, [string]$Arguments) {
    $info = New-Object Diagnostics.ProcessStartInfo
    $info.FileName = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
    $info.Arguments = '-NoProfile -NonInteractive -ExecutionPolicy Bypass -File "' + $ScriptPath + '" ' + $Arguments
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $child = [Diagnostics.Process]::Start($info)
    $null = $child.StandardOutput.ReadToEnd()
    $null = $child.StandardError.ReadToEnd()
    $child.WaitForExit()
    $result = $child.ExitCode
    $child.Dispose()
    return $result
}
# Compile the embedded helper without opening or querying any registry key.
$nativeSource = $ast.Find({ param($node) $node -is [Management.Automation.Language.StringConstantExpressionAst] -and $node.Value.StartsWith('using System;') }, $true)
Add-Type -TypeDefinition $nativeSource.Value
# Run cleanup is independent of uninstall registration and always mocked.
function Open-AutostartKey { throw 'Unsafe real Run registry access attempted by a fixture test.' }
$script:runValue = $null
$script:runKind = [Microsoft.Win32.RegistryValueKind]::String
$script:runReadFailure = $false
$script:runDeleteFailure = $false
$script:runReads = 0
$script:runDeletes = 0
$script:runRace = $false
$script:runRaw = $null
function Read-AutostartValue { throw 'Unsafe raw registry access attempted by a fixture test.' }
function Get-MockAutostartValue($Key, [int]$ExpectedLength) {
    if ($Key -ne $script:runMock) { throw 'unexpected Run key' }
    if ($script:runReadFailure) { throw 'mock Run read denied' }
    if ($null -eq $script:runValue) { return $null }
    $script:runReads++
    $value = $script:runValue
    if ($script:runRace -and $script:runReads -eq 2) { $value = '"C:\other\TailscaleZH.exe"' }
    $data = [Text.Encoding]::Unicode.GetBytes($value + [char]0)
    if ($null -ne $script:runRaw) { $data = $script:runRaw }
    return [pscustomobject]@{ Type=[uint32]$script:runKind; Length=$data.Length; Data=$data }
}
$script:runMock = New-Object PSObject
$script:runMock | Add-Member ScriptMethod GetValueNames { throw 'Decoded registry access forbidden: use raw bytes.' }
$script:runMock | Add-Member ScriptMethod GetValueKind { throw 'Decoded registry access forbidden: use raw bytes.' }
$script:runMock | Add-Member ScriptMethod GetValue { throw 'Decoded registry access forbidden: use raw bytes.' }
$script:runMock | Add-Member ScriptMethod DeleteValue { param($Name,$Missing) if ($Name -cne 'TailscaleZH') { throw 'unowned value deletion' }; if ($script:runDeleteFailure) { throw 'mock Run delete denied' }; $script:runDeletes++; $script:runValue=$null }
$script:runMock | Add-Member ScriptMethod Close { }
$count = 0
function Check([bool]$Condition, [string]$Message) {
    if (-not $Condition) { throw "FAILED: $Message" }
    $script:count++
}
function Reject([scriptblock]$Test, [string]$Message) {
    $failed = $false
    try { & $Test } catch { $failed = $true }
    Check $failed $Message
}
# These tripwires make fixture tests fail before touching the user's registry/shortcuts.
function Register-Integrations { throw 'Unsafe integration write attempted by a fixture test.' }
function Get-ShortcutPaths { throw 'Unsafe shortcut lookup attempted by a fixture test.' }
function New-ItemProperty { throw 'Unsafe registry write attempted by a fixture test.' }
function Remove-ItemProperty { throw 'Unsafe registry removal attempted by a fixture test.' }
$script:processes = @()
$script:backend = $null
$script:cimFailure = $false
function Get-CimInstance {
    param($ClassName, $Filter)
    if ($script:cimFailure) { throw 'simulated CIM access denied' }
    if ($ClassName -eq 'Win32_Process') { return $script:processes }
    if ($ClassName -eq 'Win32_Service' -and $Filter -eq "Name='Tailscale'") { return $script:backend }
    throw 'Unexpected CIM request.'
}
$fixture = Join-Path ([IO.Path]::GetTempPath()) ('TailscaleZH-tests-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $fixture | Out-Null
Write-Host "Fixture path=$fixture; no background processes, GUI, registry or service mutations."
try {
    Reject { Open-AutostartKey } 'registry tripwire defaults to rejecting real access'
    Reject { Read-AutostartValue } 'raw registry tripwire defaults to rejecting real access'
    function Open-AutostartKey { return $script:runMock }
    function Read-AutostartValue($Key, [int]$ExpectedLength) { return Get-MockAutostartValue $Key $ExpectedLength }
    $runRoot = Join-Path $fixture 'owned install'
    $ownedRun = '"' + (Join-Path $runRoot 'TailscaleZH.exe') + '"'
    foreach ($value in @($null, '"C:\other\TailscaleZH.exe"', ('"' + (Join-Path $runRoot 'tszh-tray.exe') + '"'), ($ownedRun + ' --hidden'), (Join-Path $runRoot 'TailscaleZH.exe'))) {
        $script:runValue = $value
        Remove-OwnedAutostart $runRoot
        Check ($script:runDeletes -eq 0) 'absent or non-owned Run value retained'
    }
    $script:runValue = $ownedRun
    foreach ($kind in @([Microsoft.Win32.RegistryValueKind]::ExpandString, [Microsoft.Win32.RegistryValueKind]::DWord, [Microsoft.Win32.RegistryValueKind]::Binary)) {
        $script:runKind = $kind
        Remove-OwnedAutostart $runRoot
        Check ($script:runDeletes -eq 0) 'non REG_SZ Run value retained'
    }
    $script:runKind = [Microsoft.Win32.RegistryValueKind]::String
    $validBytes = [Text.Encoding]::Unicode.GetBytes($ownedRun + [char]0)
    foreach ($malformed in @(
        [pscustomobject]@{Name='missing NUL'; Data=[Text.Encoding]::Unicode.GetBytes($ownedRun)},
        [pscustomobject]@{Name='odd byte count'; Data=[byte[]]($validBytes + [byte]1)},
        [pscustomobject]@{Name='extra NUL'; Data=[Text.Encoding]::Unicode.GetBytes($ownedRun + [char]0 + [char]0)},
        [pscustomobject]@{Name='trailing data'; Data=[Text.Encoding]::Unicode.GetBytes($ownedRun + [char]0 + 'other')}
    )) {
        $script:runRaw = $malformed.Data
        Remove-OwnedAutostart $runRoot
        Check ($script:runDeletes -eq 0) ("malformed REG_SZ retained: " + $malformed.Name)
    }
    $script:runRaw = $null
    $script:runReadFailure = $true
    Reject { Remove-OwnedAutostart $runRoot } 'Run read failure propagates'
    $script:runReadFailure = $false
    $script:runDeleteFailure = $true
    Reject { Remove-OwnedAutostart $runRoot } 'Run deletion failure propagates'
    $script:runDeleteFailure = $false
    $script:runRace = $true; $script:runReads = 0
    Remove-OwnedAutostart $runRoot
    Check ($script:runDeletes -eq 0) 'changed Run ownership is reread and retained'
    $script:runRace = $false
    Remove-OwnedAutostart $runRoot
    Check ($script:runDeletes -eq 1 -and $null -eq $script:runValue) 'only exact owned REG_SZ Run value deleted'
    Remove-OwnedAutostart $runRoot
    Check ($script:runDeletes -eq 1) 'Run cleanup is idempotent'
    function Open-AutostartKey { throw 'Unsafe real Run registry access attempted by a fixture test.' }
    $source = Join-Path $fixture 'source'
    $root = Join-Path $fixture '中文 app & quoted path'
    New-Item -ItemType Directory -Path $source | Out-Null
    foreach ($name in $PayloadNames) { Set-Content -LiteralPath (Join-Path $source $name) -Value "fixture-$name" -Encoding UTF8 }
    Reject { Get-FullPath 'relative\path' } 'relative paths rejected'
    Reject { Get-FullPath '\\server\share' } 'UNC paths rejected'
    Invoke-Setup 'Install' $root $true $source
    Assert-OwnedDirectory $root
    Check (Test-Path -LiteralPath (Join-Path $root $MarkerName)) 'isolated install creates owner marker'
    Check ((Get-BackendNotice) -match 'https://tailscale.com/download/windows') 'missing backend has official download guidance'
    $script:backend = [pscustomobject]@{State='Stopped'}
    Check ((Get-BackendNotice) -match '未更改') 'existing stopped backend is reused without starting it'
    $registration = Get-Registration $root
    $expected = '"' + $env:SystemRoot + '\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "' + (Join-Path $root 'setup.ps1') + '" -Action Uninstall'
    Check ($registration.UninstallString -ceq $expected) 'uninstall path fully quoted, with explicit PowerShell interpreter'
    Check ($registration.InstallLocation -ceq $root -and $registration.DisplayVersion -ceq '1.0.6') 'registration location/version'
    $before = (Get-FileHash -LiteralPath (Join-Path $root 'TailscaleZH.exe')).Hash
    $script:processes = @([pscustomobject]@{ExecutablePath=(Join-Path $root 'TailscaleZH.exe')})
    Reject { Invoke-Setup 'Install' $root $true $source } 'running owned app blocks upgrade'
    Reject { Invoke-Setup 'Uninstall' $root $true $source } 'running owned app blocks uninstall'
    Check ((Get-FileHash -LiteralPath (Join-Path $root 'TailscaleZH.exe')).Hash -eq $before) 'blocked upgrade preserves payload'
    $script:processes = @([pscustomobject]@{ExecutablePath=$null})
    Reject { Assert-AppClosed $root } 'unknown process path fails closed'
    $script:processes = @([pscustomobject]@{ExecutablePath='C:\other\TailscaleZH.exe'})
    Assert-AppClosed $root
    Check $true 'unrelated same-name process is not touched or blocked'
    $script:processes = @()
    $unknown = Join-Path $root 'unexpected.txt'
    Set-Content -LiteralPath $unknown -Value 'not owned'
    Reject { Invoke-Setup 'Install' $root $true $source } 'unexpected file blocks upgrade'
    Reject { Invoke-Setup 'Uninstall' $root $true $source } 'unexpected file blocks uninstall'
    Check (Test-Path -LiteralPath $unknown) 'unknown file retained'
    Remove-Item -LiteralPath $unknown
    $ownerPath = Join-Path $root $MarkerName
    $ownerText = Get-Content -LiteralPath $ownerPath -Raw -Encoding UTF8
    $owner = $ownerText | ConvertFrom-Json
    $owner.Root = Join-Path $fixture 'other'
    $owner | ConvertTo-Json | Set-Content -LiteralPath $ownerPath -Encoding UTF8
    Reject { Assert-OwnedDirectory $root } 'copied owner marker cannot adopt another path'
    $ownerText | Set-Content -LiteralPath $ownerPath -Encoding UTF8
    $exePath = Join-Path $root 'TailscaleZH.exe'
    Add-Content -LiteralPath $exePath -Value 'modified'
    Reject { Invoke-Setup 'Uninstall' $root $true $source } 'modified payload is not deleted'
    Copy-Item -LiteralPath (Join-Path $source 'TailscaleZH.exe') -Destination $exePath -Force
    Assert-OwnedDirectory $root
    $script:cimFailure = $true
    Reject { Invoke-Setup 'Install' $root $true $source } 'CIM read failure propagates'
    $script:cimFailure = $false
    # Actual NTFS junction fixture exercises ancestor and child reparse checks without elevation.
    $linkTarget = Join-Path $fixture 'link-target'
    $junction = Join-Path $fixture 'junction'
    New-Item -ItemType Directory -Path $linkTarget | Out-Null
    New-Item -ItemType Junction -Path $junction -Target $linkTarget | Out-Null
    try {
        Reject { Assert-NoLinks $junction } 'junction destination rejected'
        Reject { Assert-NoLinks (Join-Path $junction 'child') } 'linked ancestor rejected'
        Check (Test-Path -LiteralPath $linkTarget) 'junction target untouched'
    } finally {
        # Directory.Delete removes the junction itself, never traverses its target.
        [IO.Directory]::Delete($junction)
    }
    Invoke-Setup 'Install' $root $true $source
    Assert-OwnedDirectory $root
    Check $true 'owned closed-app fixture can upgrade'
    Invoke-Setup 'Uninstall' $root $true $source
    Check (-not (Test-Path -LiteralPath $root)) 'isolated uninstall removes only complete owned fixture'
    $occupied = Join-Path $fixture 'occupied'
    New-Item -ItemType Directory -Path $occupied | Out-Null
    Reject { Invoke-Setup 'Install' $occupied $true $source } 'pre-existing empty directory cannot be adopted'
    $missingSource = Join-Path $fixture 'missing-source'
    $failedRoot = Join-Path $fixture 'failure-root'
    Reject { Invoke-Setup 'Install' $failedRoot $true $missingSource } 'missing source fails'
    Check (-not (Test-Path -LiteralPath $failedRoot)) 'source preflight failure creates no destination'
    # Native exit propagation: execute only a known-failing isolated setup invocation.
    $result = Expect-NativeFailure $setupPath ('-InstallRoot "' + $occupied + '"')
    Check ($result -ne 0) 'setup entry point returns nonzero failure status'
    $buildPath = Join-Path $PSScriptRoot 'build-setup.ps1'
    $result = Expect-NativeFailure $buildPath ('-PayloadPath "' + (Join-Path $fixture 'absent.exe') + '" -OutputDirectory "' + (Join-Path $fixture 'build-failure') + '"')
    Check ($result -ne 0) 'build entry point returns nonzero for missing payload'
    Check (-not (Test-Path -LiteralPath (Join-Path $fixture 'build-failure'))) 'failed build preflight creates no output'
    Check ($registration.Publisher -ceq '1TaxChina' -and $registration.DisplayName -ceq 'Tailscale中文版 / TailscaleZH') 'release publisher and product name'
    # Compile hostile embedded ZIP fixtures and use the public non-installing /verify mode.
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $compiler = Join-Path $env:SystemRoot 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
    $bootstrap = Join-Path $PSScriptRoot 'SetupBootstrap.cs'
    $temporaryBefore = @(Get-ChildItem ([IO.Path]::GetTempPath()) -Directory -Filter 'TailscaleZH-setup-*').FullName
    foreach ($case in @('valid','duplicate','traversal','unknown','missing','oversize')) {
        $zipPath = Join-Path $fixture ($case + '.zip')
        $names = @($PayloadNames)
        if ($case -eq 'duplicate') { $names += 'TailscaleZH.exe' }
        if ($case -eq 'traversal') { $names += '../escape.txt' }
        if ($case -eq 'unknown') { $names += 'unrelated.dll' }
        if ($case -eq 'missing') { $names = @('setup.ps1') }
        $archive = [IO.Compression.ZipFile]::Open($zipPath, [IO.Compression.ZipArchiveMode]::Create)
        try {
            foreach ($name in $names) {
                $entry = $archive.CreateEntry($name)
                $stream = $entry.Open()
                try { $bytes = [Text.Encoding]::UTF8.GetBytes('harmless fixture; never executed'); $stream.Write($bytes,0,$bytes.Length) } finally { $stream.Dispose() }
            }
        } finally { $archive.Dispose() }
        if ($case -eq 'oversize') {
            # Set central-directory uncompressed length to 257 MiB without writing huge data.
            $bytes = [IO.File]::ReadAllBytes($zipPath)
            $patched = $false
            for ($i=0; $i -lt $bytes.Length-28; $i++) {
                if ($bytes[$i] -eq 0x50 -and $bytes[$i+1] -eq 0x4b -and $bytes[$i+2] -eq 1 -and $bytes[$i+3] -eq 2) {
                    [Array]::Copy([BitConverter]::GetBytes([uint32](257 * 1024 * 1024)),0,$bytes,$i+24,4)
                    $patched = $true
                    break
                }
            }
            Check $patched 'oversize central-directory fixture patched'
            [IO.File]::WriteAllBytes($zipPath,$bytes)
        }
        $exe = Join-Path $fixture ($case + '.exe')
        & $compiler /nologo /target:winexe /platform:x64 '/reference:System.Windows.Forms.dll' '/reference:System.IO.Compression.dll' '/reference:System.IO.Compression.FileSystem.dll' ('/resource:' + $zipPath + ',payload.zip') ('/out:' + $exe) $bootstrap
        if ($LASTEXITCODE -ne 0) { throw 'Bootstrap fixture compilation failed.' }
        $metadata = (Get-Item -LiteralPath $exe).VersionInfo
        Check ($metadata.FileVersion -ceq '1.0.6.0' -and $metadata.ProductVersion -ceq '1.0.6') 'bootstrap file/product version'
        $child = Start-Process -FilePath $exe -ArgumentList '/verify' -WindowStyle Hidden -PassThru
        if (-not $child.WaitForExit(30000)) { $child.Kill(); $child.WaitForExit(); throw 'Bootstrap /verify timeout.' }
        $child.Refresh()
        Check (($case -eq 'valid' -and $child.ExitCode -eq 0) -or ($case -ne 'valid' -and $child.ExitCode -ne 0)) ("Bootstrap /verify $case result")
        $child.Dispose()
    }
    Check (-not (Test-Path -LiteralPath (Join-Path ([IO.Path]::GetTempPath()) 'escape.txt'))) 'traversal never writes outside extraction directory'
    $temporaryAfter = @(Get-ChildItem ([IO.Path]::GetTempPath()) -Directory -Filter 'TailscaleZH-setup-*').FullName
    Check (@($temporaryAfter | Where-Object { $_ -notin $temporaryBefore }).Count -eq 0) 'all bootstrap fixtures clean their own temporary extraction directories'
    Write-Host "PASS: $count checks. Only disposable fixture files changed."
} finally {
    Remove-Item -LiteralPath $fixture -Recurse -Force
    if (Test-Path -LiteralPath $fixture) { throw "Fixture cleanup failed: $fixture" }
}
