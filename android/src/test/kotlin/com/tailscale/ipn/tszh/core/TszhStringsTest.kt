// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.core

import com.tailscale.ipn.tszh.split.SplitMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TszhStringsTest {
  @Test
  fun splitNoAppsGuidanceNamesTheSystemPermissionAndRetry() {
    assertTrue(TszhStrings.SPLIT_NO_APPS_TEXT.contains("获取应用列表"))
    // 分屏等场景不会触发自动刷新，文案不能只承诺“会自动刷新”
    assertTrue(TszhStrings.SPLIT_NO_APPS_TEXT.contains("重试"))
    assertEquals("去授权", TszhStrings.SPLIT_OPEN_PERMISSIONS)
  }

  @Test
  fun appTitleIsChinese() {
    assertEquals("Tailscale中文版", TszhStrings.APP_TITLE)
  }

  @Test
  fun kernelVersionLineHandlesMissingValue() {
    assertEquals("依赖 tailscale：Ver 未知", TszhStrings.kernelVersionLine(null))
    assertEquals("依赖 tailscale：Ver 未知", TszhStrings.kernelVersionLine(""))
    assertEquals("依赖 tailscale：Ver 未知", TszhStrings.kernelVersionLine("   "))
    assertEquals("依赖 tailscale：Ver 1.107.261", TszhStrings.kernelVersionLine("1.107.261"))
  }

  @Test
  fun kernelVersionLineStripsBuildHash() {
    assertEquals(
        "依赖 tailscale：Ver 1.107.261",
        TszhStrings.kernelVersionLine("1.107.261-t584785ac1-gd76339341"),
    )
    assertEquals("1.107.261", TszhStrings.shortKernelVersion("1.107.261-t584785ac1-gd76339341"))
    assertEquals("未知", TszhStrings.shortKernelVersion(null))
  }

  @Test
  fun appVersionLine() {
    assertEquals("Tailscale中文版 Ver1.0.0", TszhStrings.appVersionLine("1.0.0"))
  }

  @Test
  fun splitSummaryCoversModesAndMdmLock() {
    assertEquals("全部应用走 Tailscale", TszhStrings.splitSummary(true, 0, false))
    assertEquals("仅 2 个应用走 Tailscale", TszhStrings.splitSummary(true, 2, false))
    assertEquals("全部应用走 Tailscale", TszhStrings.splitSummary(false, 0, false))
    assertEquals("排除 1 个应用", TszhStrings.splitSummary(false, 1, false))
    assertEquals("由管理员策略锁定", TszhStrings.splitSummary(true, 2, true))
  }

  @Test
  fun splitModeHintsCoverThreeModes() {
    assertEquals(TszhStrings.SPLIT_HINT_ALL, TszhStrings.splitModeHint(SplitMode.ALL, 0))
    assertEquals(
        TszhStrings.SPLIT_HINT_EXCLUDE,
        TszhStrings.splitModeHint(SplitMode.EXCLUDE, 2),
    )
    assertEquals(
        TszhStrings.SPLIT_HINT_INCLUDE,
        TszhStrings.splitModeHint(SplitMode.INCLUDE, 2),
    )
    assertEquals(
        TszhStrings.SPLIT_HINT_INCLUDE_EMPTY,
        TszhStrings.splitModeHint(SplitMode.INCLUDE, 0),
    )
    assertTrue(TszhStrings.SPLIT_HINT_INCLUDE.contains("100.64.x"))
  }

  @Test
  fun splitSelectedCountAndModeSwitched() {
    assertEquals("已选 3 个应用", TszhStrings.splitSelectedCount(true, 3))
    assertEquals("已排除 3 个应用", TszhStrings.splitSelectedCount(false, 3))
    assertEquals(
        "已切换为「仅所选应用」（已清空选择）",
        TszhStrings.splitModeSwitched(true),
    )
    assertEquals(
        "已切换为「排除所选应用」（已清空选择）",
        TszhStrings.splitModeSwitched(false),
    )
  }
}
