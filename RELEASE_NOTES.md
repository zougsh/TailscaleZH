# TailscaleZH 1.0.0

首个公开版本：Tailscale中文版 / TailscaleZH。

## 功能

- Windows 中文托盘与固定尺寸 WebView2 管理面板。
- 节点状态、网络体检、直连/中继连接测试。
- 连接/断开、出口节点、DNS 与本地网络偏好。
- Windows 无人值守支持，不依赖官方托盘 App 保持用户后台配置。
- 通用控制服务器配置，保留已有网络，不内置个人服务器。
- 当前用户安装、快捷方式、卸载与便携运行。

## 发行文件

- `TailscaleZH-Setup-1.0.0.exe`：安装版（系统 .NET Framework 构建的自解压安装程序，不依赖 Inno Setup）。
- `TailscaleZH-Portable-1.0.0-windows-amd64.zip`：便携版。
- `SHA256SUMS.txt`：发行文件校验值。

本次公开包仅含中文管理工具，需要官方 Tailscale CLI/后台服务及 WebView2。
不捆绑官方 VPN 服务、驱动或运行库，不删除已有官方服务。
应用和安装包未商业代码签名；请核对校验和。

## 已知限制

- 来源栏通知图标及跨 Windows 版本通知外观尚未全部完成视觉验收。
- information/警告类型图标尚未实现。
- 未完成干净 Windows 系统的官方后台冷安装验收；本安装包不负责安装该后台。
- 部分浏览器自动化点击不稳定，已有隔离前端回归，但不等于所有交互的黑盒验收。

原创代码使用 MIT；依赖许可见 THIRD_PARTY_NOTICES.txt。
TailscaleZH 是独立第三方工具，不是 Tailscale 官方中文客户端。
