// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.help

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HelpContentTest {
  @Test
  fun requiredKeywordsPresent() {
    val text = HelpContent.fullText()
    val required =
        listOf(
            "非 Tailscale 官方客户端",
            "VPN 授权",
            "始终开启",
            "许可",
            "THIRD_PARTY_NOTICES",
            "退出登录",
            "不能同时连接",
            "1TaxChina",
            "BSD-3-Clause",
            "MIT",
        )
    for (keyword in required) {
      assertTrue("缺少必需内容: $keyword", text.contains(keyword))
    }
  }

  @Test
  fun forbiddenWindowsTermsAbsent() {
    val text = HelpContent.fullText()
    val forbidden = listOf("托盘", "WebView2", "管理员运行", "Windows", "%APPDATA%")
    for (word in forbidden) {
      assertFalse("不应出现: $word", text.contains(word))
    }
  }

  @Test
  fun linksAreHttpsAndSafe() {
    assertTrue(HelpContent.links.isNotEmpty())
    for (link in HelpContent.links) {
      assertTrue("仅允许 https 链接: $link", link.startsWith("https://"))
      assertFalse(link.contains("javascript:", ignoreCase = true))
      assertFalse(link.contains(" "))
    }
  }

  @Test
  fun sectionsAreWellFormed() {
    assertTrue(HelpContent.sections.size >= 4)
    val titles = HelpContent.sections.map { it.title }
    assertEquals("section 标题不能重复", titles.size, titles.toSet().size)
    for (section in HelpContent.sections) {
      assertTrue(section.title.isNotBlank())
      assertTrue("section=${section.title}", section.lines.isNotEmpty())
      section.lines.forEach { line ->
        assertTrue("空行 in ${section.title}", line.isNotBlank())
        assertTrue("重复行 in ${section.title}: $line", section.lines.count { it == line } == 1)
      }
    }
  }

  @Test
  fun disclaimerPresent() {
    assertTrue(HelpContent.DISCLAIMER.contains("非 Tailscale 官方客户端"))
    assertTrue(HelpContent.fullText().contains(HelpContent.DISCLAIMER))
  }
}
