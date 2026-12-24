// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.core

import com.tailscale.ipn.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildConfigTest {
  @Test
  fun applicationIdAndVersionAreBranded() {
    assertEquals("com.tailscalezh.android", BuildConfig.APPLICATION_ID)
    assertEquals("1.3.6", BuildConfig.VERSION_NAME)
    assertEquals(10306, BuildConfig.VERSION_CODE)
  }

  @Test
  fun versionCodeFollowsUnifiedVersionScheme() {
    // versionCode = X·10000 + Y·100 + Z，与 versionName 一一对应（两端共用版本号）。
    val (major, minor, patch) = BuildConfig.VERSION_NAME.split(".").map { it.toInt() }
    assertEquals(major * 10000 + minor * 100 + patch, BuildConfig.VERSION_CODE)
  }

  @Test
  fun defaultControlServerAndKernelVersionExposed() {
    assertEquals(
        "https://headscale.1taxchina.com:13590",
        BuildConfig.TSZH_DEFAULT_CONTROL_SERVER,
    )
    assertTrue(BuildConfig.TAILSCALE_KERNEL_VERSION.matches(Regex("^\\d+\\.\\d+(\\.\\d+)?.*$")))
  }
}
