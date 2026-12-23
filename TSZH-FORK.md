# TailscaleZH Android（Tailscale中文版 Android）

本目录是 **TailscaleZH** 项目的 Android 客户端源码，fork 自开源项目
[`tailscale/tailscale-android`](https://github.com/tailscale/tailscale-android)（BSD-3-Clause）。

- fork 基线：`48022456f128d55e7b7cd4a06c081913bb58c9b1`（2026-12-17，`android: bump OSS (#999)`）
- 上游许可：见 `LICENSE` / `PATENTS`；上游版权声明保留。
- 本项目自有改动：Copyright © 2026 1TaxChina，MIT License（见源代码文件头 `SPDX-License-Identifier: MIT`）。
- 本项目为**独立第三方工具**，非 Tailscale 官方客户端，未获 Tailscale 背书。

## 与上游的主要差异

- 应用标识：`applicationId = com.tailscalezh.android`（`namespace` 保留上游 `com.tailscale.ipn`），
  应用名「Tailscale中文版」，图标沿用 TailscaleZH 品牌，版本 1.3.5（自 1.2.5 起与 Windows 版共用版本号；
  `versionCode = X·10000 + Y·100 + Z`）。
- 自动升级（`tszh/update/`）：回到应用时每天最多查一次自建 Gitea 的公开分发仓
  `https://git.1taxchina.com/zougsh/tailscalezh-public`（只放安装包与 `version.json` 清单），有新版本弹窗提示；
  下载后校验 SHA-256，并核对包名/版本号/签名证书后经 `PackageInstaller` 调起系统安装。不设定时器、不轮询。
- 应用分流（`tszh/split/`）：复用官方 Split tunneling 底层偏好，默认隐藏系统应用，支持搜索、「显示系统应用」「只看已选择」；
  选择/切模式只改本地草稿，点「应用」后同步落盘，VPN 运行中重启一次隧道生效（返回前若有未应用草稿会确认放弃）。
- 注册与连接（`tszh/register/`、`tszh/connect/`）：接入码注册提交后保持忙碌直到后端进入已注册状态（Running / NeedsMachineAuth / Stopped）或明确失败/超时；
  冷启动状态未知时不放行连接/注册，等 IPN 总线给出真实状态。
- 开机自启动（`tszh/boot/`、`tszh/prefs/AutoStartGateway.kt`）：应用内开关 + `BootReceiver` 监听 `BOOT_COMPLETED`
  （清单声明 `RECEIVE_BOOT_COMPLETED`），仅在开关开启、VPN 已授权且 `isAbleToStartVPN()` 为真时拉起 VPN，否则发通知引导打开应用；
  小米/红米/POCO 上只读检测 MIUI 自启动白名单（AppOps 10021），并支持跳转系统自启动管理页。有锁屏的设备按 Android 标准在首次解锁后触发。
- 默认控制服务器常量 `BuildConfig.TSZH_DEFAULT_CONTROL_SERVER =
  https://headscale.1taxchina.com:13590`（仅作注册页默认输入值，不写入已有网络）。
- 新界面代码集中在 `android/src/main/java/com/tailscale/ipn/tszh/`，对应单测在
  `android/src/test/kotlin/com/tailscale/ipn/tszh/`。
- 复用官方组件可见的少量字符串（VPN 通知/快捷开关/通用按钮）直接在 `values/strings.xml` 中改为中文；
  其余官方额外功能（Taildrop、Run exit node、Mullvad、Tailnet Lock、MDM 等）不进入
  五页签、不汉化（保留英文）；官方 Split tunneling 的底层偏好已被复用，中文入口在「网络 → 出口切换 → 应用分流」。

详细设计与单元测试方案、对抗审计记录见工作区 `docs/`：
- `docs/TailscaleZH-Android-详细设计与单元测试方案.md`
- `docs/TailscaleZH-Android-1.0.4-对抗审计记录.md`
- `docs/TailscaleZH-Android-1.0.5-对抗审计记录.md`
- `docs/TailscaleZH-1.2.5-对抗审计记录.md`（自动升级，两端统一版本号）

## 构建（Windows）

前置：JDK 21、Android SDK（`platforms;android-37.0`、`platforms;android-36`、`build-tools;36.0.0`、
`platform-tools`、`ndk;23.1.7779620`）、Tailscale 定制 Go 工具链（`go.toolchain.rev` 对应版本）。
本工作区默认放在 `D:\_devcaches\tszh-android\`，可用环境变量 `TSZH_TOOLS` / `TSZH_JDK` /
`TSZH_ANDROID_SDK` / `TSZH_GO` / `TSZH_GOBIN` 覆盖。

```powershell
# 调试 APK（arm64-v8a，跑单测）
.\build-android.ps1
# 模拟器 x86_64 调试 APK
.\build-android.ps1 -Abi x86_64
# 发行 APK（arm64-v8a）
.\build-android.ps1 -BuildType release
# 复用已构建的 libtailscale.aar
.\build-android.ps1 -SkipGo
```

产物：`android\build\outputs\apk\<debug|release>\*.apk`。
`android\libs\`、`tailscale.version`、`android\build\`、`.gradle\` 等为构建中间物（上游 `.gitignore`
已忽略），不提交。
