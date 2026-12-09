# Tailscale中文版 / TailscaleZH

**版本 1.0.6 · Windows x64 · MIT**

[GitHub](https://github.com/zougsh/TailscaleZH) · [Gitea 镜像](https://git.1taxchina.com/zougsh/TailscaleZH)

第三方 Tailscale 中文托盘管理工具，使用官方 CLI 与后台服务，不修改官方二进制，**不是 Tailscale 官方客户端**。

## 功能

- 托盘左键打开面板，右键显示菜单；关闭窗口隐藏到托盘。
- 五个顶层页签：全网节点（节点状态/节点测速）、网络配置（本机状态/出口切换）、参数配置、注册配置（浏览器注册/接入码注册）、使用说明。
- “注册本机”支持浏览器认证和设备接入码；只操作当前电脑，不管理 Headscale 用户。
- 提供官方账号注册、官方 Windows 客户端下载链接，只打开网页，不自动安装。
- “使用说明”页签可查看安装依赖、日常操作与常见问题。
- Windows 无人值守模式：无需运行官方托盘 App，连接/断开仍然有效。
- 保留已有网络配置；无配置的新设备默认使用官方控制服务器，可选 Headscale。
- Windows 原生通知；窗口标题为 `tailscale中文版`，主界面内容首行采用“logo | Tailscale Ver 1.0.6”，下行显示 `依赖tailscale Ver <后台版本>`；关于和文件属性保留 TailscaleZH 1.0.6。

## 安装与运行

### 安装版

运行 `TailscaleZH-Setup-1.0.6.exe`，安装到当前用户目录，无需 Inno Setup，也不需要管理员权限安装本工具。开始菜单提供运行入口；卸载使用 Windows“应用和功能”。

**本安装包只包含中文管理工具，不包含官方 VPN 后台、CLI、驱动或 WebView2。** 目标电脑需要：

1. [官方 Tailscale Windows 安装程序](https://tailscale.com/download/windows)，用于安装 CLI、后台服务和驱动；**运行本工具需要这三项官方核心组件，但不需要运行官方 GUI/托盘界面**，安装完成后可退出官方界面。
2. [Microsoft Edge WebView2 Runtime](https://developer.microsoft.com/microsoft-edge/webview2/)，多数 Windows 10/11 已具备。

本工具不会替换或删除已有 Tailscale 服务。安装本工具不等于已装好 VPN 后台。

从 1.0.0–1.0.5 安装版升级时，请先退出中文工具，通过 Windows“应用和功能”中的旧版卸载入口卸载，再安装 1.0.6。安装目录采用严格版本归属校验，不支持跨版本直接覆盖；卸载中文工具不会删除官方后台服务、数据或更改网络状态。

### 便携版

解压 `TailscaleZH-Portable-1.0.6-windows-amd64.zip`，运行 `TailscaleZH.exe`。运行依赖与安装版相同。

CLI 查找顺序：本程序同目录 `tailscale.exe` → 官方默认安装目录 → PATH。

## 控制服务器配置

默认复用当前设备已有的控制服务器，不擅自切网。全新设备默认官方 Tailscale。

要使用自建 Headscale，可将 `config.example.json` 复制为 `config.json`，填写自己的 HTTPS 地址；不要在公开仓库提交实际配置、认证密钥或状态文件。

```json
{
  "loginServer": "https://headscale.example.com"
}
```

配置优先级：

1. `TAILSCALEZH_LOGIN_SERVER` 环境变量；
2. `TailscaleZH.exe` 同目录 `config.json`；
3. `%APPDATA%\TailscaleZH\config.json`；
4. 默认值（已有配置照旧，新设备使用官方服务器）。

上述配置仅作为全新设备的注册默认值；已有网络以后台实际控制服务器为准，连接不会因旧默认配置切回其他服务器。“注册本机”可填写本次目标，不写回环境变量或配置。更换已有网络须先明确退出，再单独发起注册。安装版建议把实际配置放在 `%APPDATA%\TailscaleZH\config.json`，安装目录存在额外文件时，卸载会拒绝删除以保护用户数据。

## 注册本机

1. 先安装官方 Tailscale 核心组件，并确认后台服务已启动。
2. 在“注册本机”页核对当前实际服务器，并填写本次注册目标；仅修改输入框不会改变网络。
3. 已有网络需更换服务器时，先点击“退出当前注册”并确认，再另行点击注册。退出会断开 Tailscale 并使登录失效，可能中断远程访问；官方 ephemeral 节点可能立即从 tailnet 移除。本工具不调用控制面删除设备接口。不要在依赖当前 Tailscale 连接的远程会话中退出。
4. 选择浏览器认证，点击返回的安全登录链接；或输入管理员提供的设备接入码注册。管理 API key 不能用作接入码。
5. 页面区分等待登录、等待管理员审批和已连接；网页打开或命令结束都不代表注册成功，最终以后台状态及实际服务器为准。失败、取消或超时不自动重试或继续注册，先刷新核实。

官方账号注册链接位于注册页，官方 Windows 下载位于“使用说明 → 安装依赖”；只打开网页，不自动注册设备、下载或安装。Headscale 用户由管理员在服务端网页创建；本客户端不接收管理员密钥，不管理其他设备。

接入码仅在本次请求中使用，通过受限临时文件交给 CLI，结束后删除，不保存在配置或浏览器存储。等待状态只在注册页可见时短时刷新；离页后可返回重新读取。

## 连接与偏好

首次注册或连接会启用官方 Windows 无人值守模式（`ForceDaemon`）；已有配置的注册保持原值，日常“连接网络”会按原连接流程启用无人值守。启用后退出官方 GUI 或注销 Windows 用户，后台仍可保持运行。手动断开仍会进入 `Stopped`，并不停止 Windows 服务。

连接/断开等待后台达到目标状态，不只检查 CLI 退出码。不会用 `up --reset` 清空 DNS、出口、LAN 偏好。

- **DNS 走 Tailscale**：设备级设置，不用出口也生效。主要影响域名解析，通常不改变下载带宽；错误或慢 DNS 会导致网站打开慢或失败。
- **允许访问本地网络**：仅使用出口节点时有效，允许直达当前局域网设备。
- **开机自启动**：同页位于本地网络开关下方，控制当前用户登录 Windows 后启动到托盘，不改变网络状态。默认不自动开启；只管理精确指向本副本的启动项。同名项指向其他路径或发现旧 `tszh-tray` 启动项时提示冲突，不接管或清除。
- Windows 可能延迟启动或在任务管理器中禁用启动应用；本开关不绕过系统禁用。便携版移动/删除前先关闭，在新位置重新开启；安装版卸载仅清理指向该安装目录的本工具启动项。
- 在线或归属 DERP 不代表已直连。缺少当前链路证据时显示“待检测”；连接测试区分直连与中继。

## 从源码构建

要求 Windows x64、Go 1.27、Node.js、PowerShell 5.1。版本资源生成器固定为 `goversioninfo v1.5.0`，构建时通过 Go 工具链获取。

```bat
build.bat
build.bat installer
```

构建门禁：Go 单元测试 → Node 前端测试 → 打包安全测试 → 编译。`installer` 使用系统自带的 .NET Framework 编译器生成自解压安装程序，不依赖 Inno Setup。

```bat
go test -count=1 ./...
go vet ./...
node --test tests/ui.test.cjs
powershell -NoProfile -File packaging\setup.tests.ps1
```

测试不代替干净 Windows 系统的安装验收。安装包和应用未进行商业代码签名，Windows 可能提示“未知发布者”；请核对随发行提供的 SHA256，不要把它理解为签名认证。

## 日志与隐私

运行日志位于 `%APPDATA%\TailscaleZH\app.log`。应用只在本机回环地址监听随机端口；网络变更要求同源 POST。该防护不用于抵御本机同权限恶意程序。

Windows 系统通知仅在点击面板右上角 ×（或 Alt+F4）收起时发送，启动到托盘和页面“收起”按钮不发送。未弹横幅时检查 Windows“设置 → 系统 → 通知和操作”的总开关、应用横幅及专注助手；工具不更改或绕过系统设置。便携/源码直接运行的通知还受 Windows 通知身份注册条件影响；发送请求无错误不代表横幅一定可见。

源码及发行包不包含个人控制服务器、账号、认证密钥和节点状态。反馈诊断输出前请脱敏 IP、节点名及登录链接。

## 许可与免责声明

Copyright © 2026 1TaxChina。项目原创代码使用 [MIT License](LICENSE)。依赖许可证见 `THIRD_PARTY_NOTICES.txt`；官方 Tailscale 和 Wintun 遵守各自许可，本项目 MIT 不替代它们的许可或商标规则。

Tailscale 为其权利人的商标。TailscaleZH 为独立第三方工具，无官方背书。
