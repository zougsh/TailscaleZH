#requires -Version 5.1
<#
.SYNOPSIS
  TailscaleZH Android 构建入口（Windows）：gomobile bind -> 剥离/重打包 AAR -> Gradle 测试/打包。
.DESCRIPTION
  依赖（可用环境变量覆盖；公共工具链见 D:\pywin\shared\env\dev-environment.md §3）：
    TSZH_TOOLS      工具根目录，默认 D:\pywin\shared\tools\tszh-android（Tailscale 补丁版 Go + gobin）
    TSZH_JDK        JDK 21 目录（Gradle 守护进程要求 21）；未设则查 TSZH_TOOLS\jdk-21 → 公共
                    C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot
    TSZH_ANDROID_SDK Android SDK 根目录；未设则取 ANDROID_HOME / ANDROID_SDK_ROOT / TSZH_TOOLS\android-sdk
                    → 公共 D:\Android
    TSZH_GO         Tailscale 定制 Go 工具链 go.exe；未设则取 TSZH_TOOLS\tailscale-go\bin\go.exe
    TSZH_GOBIN      gomobile/gobind 输出目录；默认 TSZH_TOOLS\gobin
    GRADLE_USER_HOME 未设则用公共 D:\gradle（wrapper dists 含 9.8.2，离线可用）
  示例：
    .\build-android.ps1                      # 调试 APK（arm64-v8a，跑单测）
    .\build-android.ps1 -Abi x86_64          # 模拟器 x86_64 调试 APK
    .\build-android.ps1 -BuildType release   # 发行 APK（arm64-v8a）
    .\build-android.ps1 -SkipGo              # 复用现有 android\libs\libtailscale.aar
#>
[CmdletBinding()]
param(
    [string]$Abi = "arm64-v8a",
    [ValidateSet("debug", "release")]
    [string]$BuildType = "debug",
    [switch]$SkipGo,
    [switch]$SkipTests,
    [switch]$Clean
)

$ErrorActionPreference = "Stop"
$repo = Split-Path -Parent $MyInvocation.MyCommand.Path
$androidDir = Join-Path $repo "android"
$toolsRoot = if ($env:TSZH_TOOLS) { $env:TSZH_TOOLS } else { "D:\pywin\shared\tools\tszh-android" }

function Resolve-Jdk21 {
    $candidates = @()
    if ($env:TSZH_JDK) { $candidates += $env:TSZH_JDK }
    $jdkRoot = Join-Path $toolsRoot "jdk-21"
    if (Test-Path $jdkRoot) {
        $candidates += (Get-ChildItem $jdkRoot -Directory | Where-Object { Test-Path (Join-Path $_.FullName "bin\java.exe") } | ForEach-Object { $_.FullName })
    }
    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
    # 公共 JDK21（D:\pywin\shared\env\dev-environment.md §3）：所有项目统一用这枚
    $candidates += 'C:\Program Files\Microsoft\jdk-21.0.13.103-hotspot'
    foreach ($c in $candidates) {
        if ($c -and (Test-Path (Join-Path $c "bin\java.exe"))) {
            $major = 0
            $release = Join-Path $c "release"
            if (Test-Path $release) {
                $line = Get-Content $release -ErrorAction SilentlyContinue | Where-Object { $_ -match '^JAVA_VERSION="(\d+)' } | Select-Object -First 1
                if ($line -and ($line -match '^JAVA_VERSION="(\d+)')) { $major = [int]$Matches[1] }
            }
            if ($major -ge 21) { return $c }
        }
    }
    throw "未找到 JDK 21+。请设置 TSZH_JDK 或把 JDK 21 放到 $jdkRoot"
}

function Resolve-AndroidSdk {
    $candidates = @($env:TSZH_ANDROID_SDK, $env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $toolsRoot "android-sdk"))
    # 公共 Android SDK（D:\pywin\shared\env\dev-environment.md §3，platforms 34/37.0、build-tools 34/35/36）
    $candidates += 'D:\Android'
    foreach ($c in $candidates) {
        if ($c -and (Test-Path (Join-Path $c "platforms")) -and (Test-Path (Join-Path $c "build-tools"))) { return $c }
    }
    throw "未找到 Android SDK（需要 platforms 与 build-tools）。请设置 TSZH_ANDROID_SDK"
}

$jdk = Resolve-Jdk21
$sdk = Resolve-AndroidSdk
$ndkRoot = Join-Path $sdk "ndk"
$ndk = Get-ChildItem $ndkRoot -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -First 1
if (-not $ndk) { throw "未找到 NDK（$ndkRoot 为空）；需要 NDK 23.1.7779620" }
$ndk = $ndk.FullName

$goExe = if ($env:TSZH_GO) { $env:TSZH_GO } else { Join-Path $toolsRoot "tailscale-go\bin\go.exe" }
if (-not (Test-Path $goExe)) { throw "未找到 Go 工具链：$goExe（设置 TSZH_GO）" }
$goBin = if ($env:TSZH_GOBIN) { $env:TSZH_GOBIN } else { Join-Path $toolsRoot "gobin" }
New-Item -ItemType Directory -Force -Path $goBin | Out-Null

$env:JAVA_HOME = $jdk
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$env:ANDROID_NDK_HOME = $ndk
$env:GOTOOLCHAIN = "local"
$env:GOBIN = $goBin
$env:Path = "$goBin;$(Split-Path -Parent $goExe);$jdk\bin;$sdk\cmdline-tools\latest\bin;$sdk\platform-tools;$env:Path"
if (-not $env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME = 'D:\gradle' }  # 公共 Gradle 缓存（dev-environment.md §3；wrapper dists 含 9.8.2）

Write-Host "[tszh] repo=$repo"
Write-Host "[tszh] jdk=$jdk"
Write-Host "[tszh] sdk=$sdk"
Write-Host "[tszh] ndk=$ndk"
Write-Host "[tszh] go=$goExe"

function Invoke-Native {
    param([string]$Exe, [string[]]$Arguments, [string]$WorkDir = $repo)
    Push-Location $WorkDir
    try {
        & $Exe @Arguments
        $rc = $LASTEXITCODE
    } finally {
        Pop-Location
    }
    if ($rc -ne 0) { throw "命令失败（exit $rc）：$Exe $($Arguments -join ' ')" }
}

function Get-VersionMap {
    $verFile = Join-Path $repo "tailscale.version"
    Push-Location $repo
    try {
        $out = & $goExe run tailscale.com/cmd/mkversion
        $mkRc = $LASTEXITCODE
    } finally {
        Pop-Location
    }
    if ($mkRc -ne 0) { throw "生成 tailscale.version 失败" }
    $text = (($out | ForEach-Object { $_.ToString() }) -join "`n") + "`n"
    [IO.File]::WriteAllText($verFile, $text, [Text.Encoding]::ASCII)
    $map = @{}
    foreach ($line in ($out | ForEach-Object { $_.ToString() })) {
        if ($line -match '^([A-Z0-9_]+)=(.*)$') { $map[$Matches[1]] = $Matches[2].Trim('"') }
    }
    return $map
}

function New-LibtailscaleAar {
    Write-Host "[tszh] gomobile bind ($Abi) ..."
    $abiTargets = @{
        "arm64-v8a"   = "android/arm64"
        "x86_64"      = "android/amd64"
        "armeabi-v7a" = "android/arm"
        "x86"         = "android/386"
    }
    $targets = @()
    foreach ($a in $Abi.Split(",")) {
        $a = $a.Trim()
        if (-not $abiTargets.ContainsKey($a)) { throw "不支持的 ABI：$a" }
        $targets += $abiTargets[$a]
    }
    $gomobile = Join-Path $goBin "gomobile.exe"
    $gobind = Join-Path $goBin "gobind.exe"
    if (-not (Test-Path $gomobile) -or -not (Test-Path $gobind)) {
        Write-Host "[tszh] go install gomobile/gobind ..."
        Invoke-Native $goExe @("install", "golang.org/x/mobile/cmd/gomobile", "golang.org/x/mobile/cmd/gobind")
    }
    $ver = Get-VersionMap
    foreach ($k in @("VERSION_LONG", "VERSION_SHORT", "VERSION_GIT_HASH", "VERSION_EXTRA_HASH")) {
        if (-not $ver.ContainsKey($k)) { throw "tailscale.version 缺少 $k" }
    }
    $ldflags = "-linkmode=external -extldflags=-Wl,-z,max-page-size=16384 -X tailscale.com/version.longStamp=$($ver['VERSION_LONG']) -X tailscale.com/version.shortStamp=$($ver['VERSION_SHORT']) -X tailscale.com/version.gitCommitStamp=$($ver['VERSION_GIT_HASH']) -X tailscale.com/version.extraGitCommitStamp=$($ver['VERSION_EXTRA_HASH'])"
    $libs = Join-Path $androidDir "libs"
    New-Item -ItemType Directory -Force -Path $libs | Out-Null
    $unstripped = Join-Path $libs "libtailscale_unstripped.aar"
    if (Test-Path $unstripped) { Remove-Item $unstripped -Force }
    $goTags = if ($env:TSZH_GO_TAGS) { $env:TSZH_GO_TAGS } else { "tailscale_go ts_omit_cachenetmap" }
    Write-Host "[tszh] go tags: $goTags"
    Invoke-Native $gomobile @(
        "bind", "-target", ($targets -join ","), "-androidapi", "26",
        "-tags", $goTags,
        "-ldflags", $ldflags,
        "-o", $unstripped, "./libtailscale"
    )
    if (-not (Test-Path $unstripped)) { throw "gomobile bind 未生成 $unstripped" }

    Write-Host "[tszh] strip libgojni.so 并重打包 ..."
    $objcopy = Join-Path $ndk "toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-objcopy.exe"
    if (-not (Test-Path $objcopy)) { throw "未找到 llvm-objcopy：$objcopy" }
    $outAar = Join-Path $libs "libtailscale.aar"
    if (Test-Path $outAar) { Remove-Item $outAar -Force }
    $tmp = Join-Path ([IO.Path]::GetTempPath()) ("tszh-aar-" + [guid]::NewGuid().ToString("N"))
    New-Item -ItemType Directory -Path $tmp | Out-Null
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $srcZip = [IO.Compression.ZipFile]::OpenRead($unstripped)
    $dstZip = [IO.Compression.ZipFile]::Open($outAar, [IO.Compression.ZipArchiveMode]::Create)
    try {
        foreach ($e in $srcZip.Entries) {
            if ($e.FullName.EndsWith("/")) { continue }
            if ($e.FullName -match '(^|/)jni/[^/]+/libgojni\.so$') {
                $inSo = Join-Path $tmp ([guid]::NewGuid().ToString("N") + ".so")
                $outSo = $inSo + ".strip"
                $inStream = $e.Open()
                $fs = [IO.File]::Create($inSo)
                try { $inStream.CopyTo($fs) } finally { $fs.Dispose(); $inStream.Dispose() }
                Invoke-Native $objcopy @("--strip-debug", $inSo, $outSo)
                $ne = $dstZip.CreateEntry($e.FullName, [IO.Compression.CompressionLevel]::Optimal)
                $ne.LastWriteTime = [DateTimeOffset]::UtcNow
                $ns = $ne.Open()
                $rs = [IO.File]::OpenRead($outSo)
                try { $rs.CopyTo($ns) } finally { $ns.Dispose(); $rs.Dispose() }
                Remove-Item $inSo, $outSo -Force -ErrorAction SilentlyContinue
            } else {
                $ne = $dstZip.CreateEntry($e.FullName, [IO.Compression.CompressionLevel]::Optimal)
                $ne.LastWriteTime = [DateTimeOffset]::UtcNow
                $ns = $ne.Open()
                $rs = $e.Open()
                try { $rs.CopyTo($ns) } finally { $ns.Dispose(); $rs.Dispose() }
            }
        }
    } finally {
        $dstZip.Dispose()
        $srcZip.Dispose()
        Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
    }
    Write-Host "[tszh] AAR -> $outAar ($((Get-Item $outAar).Length) bytes)"
}

if (-not $SkipGo) {
    New-LibtailscaleAar
} else {
    $aar = Join-Path $androidDir "libs\libtailscale.aar"
    if (-not (Test-Path $aar)) { throw "缺少 $aar；去掉 -SkipGo 重新构建 Go 内核" }
    Write-Host "[tszh] 跳过 Go 构建，复用 $aar"
}

$tasks = @()
if ($Clean) { $tasks += "clean" }
if (-not $SkipTests) { $tasks += "testDebugUnitTest" }
$tasks += if ($BuildType -eq "debug") { "assembleDebug" } else { "assembleRelease" }

if ($BuildType -eq "release") {
    if ([string]::IsNullOrWhiteSpace($env:TSZH_KEYSTORE_PATH) -or [string]::IsNullOrWhiteSpace($env:TSZH_KEYSTORE_PASSWORD)) {
        throw "release 构建需设置环境变量 TSZH_KEYSTORE_PATH 与 TSZH_KEYSTORE_PASSWORD（可选 TSZH_KEY_ALIAS/TSZH_KEY_PASSWORD）"
    }
    if (-not (Test-Path $env:TSZH_KEYSTORE_PATH)) { throw "keystore 不存在：$($env:TSZH_KEYSTORE_PATH)" }
}

Write-Host "[tszh] Gradle: $($tasks -join ' ')"
Push-Location $androidDir
try {
    & (Join-Path $androidDir "gradlew.bat") @tasks "-PtszhAbis=$Abi" "--console=plain"
    $gradleRc = $LASTEXITCODE
} finally {
    Pop-Location
}
if ($gradleRc -ne 0) { throw "Gradle 构建失败（exit $gradleRc）" }

$apkDir = if ($BuildType -eq "debug") { Join-Path $androidDir "build\outputs\apk\debug" } else { Join-Path $androidDir "build\outputs\apk\release" }
if (Test-Path $apkDir) {
    Get-ChildItem $apkDir -Filter "*.apk" | ForEach-Object {
        Write-Host "[tszh] 产物: $($_.FullName) ($($_.Length) bytes)"
    }
}
if ($BuildType -eq "release") {
    $bt = Get-ChildItem (Join-Path $sdk "build-tools") -Directory | Sort-Object Name -Descending | Select-Object -First 1
    if (-not $bt) { throw "未找到 build-tools" }
    $apksigner = Join-Path $bt.FullName "apksigner.bat"
    $apk = Get-ChildItem $apkDir -Filter "*.apk" | Select-Object -First 1
    if (-not $apk) { throw "未找到 release APK" }
    Write-Host "[tszh] apksigner verify ..."
    & $apksigner verify --print-certs $apk.FullName
    if ($LASTEXITCODE -ne 0) { throw "apksigner 校验失败（exit $LASTEXITCODE）" }
}
Write-Host "[tszh] 完成"
