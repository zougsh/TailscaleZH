// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.help

data class HelpSection(
    val title: String,
    val lines: List<String>,
)

/** 使用说明页文案（纯 Kotlin 常量，便于 JVM 单测；Android 专属说明，不含 Windows 版用语）。 */
object HelpContent {
  const val DISCLAIMER = "本应用为独立第三方工具，非 Tailscale 官方客户端，未获 Tailscale 背书。"

  val sections: List<HelpSection> =
      listOf(
          HelpSection(
              title = "权限与授权",
              lines =
                  listOf(
                      "首次连接或注册后，允许系统 VPN 授权。",
                      "自启动：「应用设置 → 去系统设置」允许自启动并设「始终开启 VPN」；小米把电池设为无限制。",
                  ),
          ),
          HelpSection(
              title = "日常操作",
              lines =
                  listOf(
                      "「连接/断开」只切换隧道，不删数据。",
                      "注册：选浏览器或接入码；换服务器先退出登录。",
                      "出口：设置 → 出口，用完关闭（离线会断网）。",
                      "分流：网络 → 应用分流，改完点「应用」。",
                      "与官方 Tailscale 不能同时连接（系统只允许一个 VPN）。",
                      "自动升级：安装时 VPN 短暂断开，装完重开应用。",
                  ),
          ),
          HelpSection(
              title = "常见问题",
              lines =
                  listOf(
                      "等待审批：让管理员在服务端批准。",
                      "连不上：「本机状态」重新体检。",
                      "无 IPv6：当前网络未提供，不是故障。",
                      "浏览器没打开：点「打开登录页」。",
                      "查日志：设置 → 运行日志。",
                  ),
          ),
          HelpSection(
              title = "许可与声明",
              lines =
                  listOf(
                      "上游 tailscale-android 与 Tailscale 内核：BSD-3-Clause。",
                      "TailscaleZH 自有代码：MIT 许可（© 2026 1TaxChina）。",
                      "完整许可见发行包 THIRD_PARTY_NOTICES.txt。",
                  ),
          ),
      )

  val links: List<String> = listOf("https://github.com/zougsh/TailscaleZH")

  fun fullText(): String = buildString {
    append(DISCLAIMER)
    append('\n')
    for (section in sections) {
      append(section.title)
      append('\n')
      for (line in section.lines) {
        append(line)
        append('\n')
      }
    }
    for (link in links) {
      append(link)
      append('\n')
    }
  }
}
