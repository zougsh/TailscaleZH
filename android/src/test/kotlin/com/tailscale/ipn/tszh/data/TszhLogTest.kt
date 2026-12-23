// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.data

import com.tailscale.ipn.util.TSLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.doNothing

class TszhLogTest {
  private lateinit var originalWrapper: TSLog.LibtailscaleWrapper

  @Before
  fun setUp() {
    originalWrapper = TSLog.libtailscaleWrapper
    val logMock = mock(TSLog.LibtailscaleWrapper::class.java)
    doNothing().`when`(logMock).sendLog(any(), any())
    TSLog.libtailscaleWrapper = logMock
    TszhLog.uninstall()
  }

  @After
  fun tearDown() {
    TSLog.libtailscaleWrapper = originalWrapper
    TszhLog.uninstall()
  }

  @Test
  fun writeInvokesSink() {
    val lines = mutableListOf<Pair<String, String>>()
    TszhLog.sink = { tag, message -> lines += tag to message }
    TszhLog.write("TAG", "hello")
    TszhLog.write("", "blank tag")
    assertEquals(listOf("TAG" to "hello", "Tszh" to "blank tag"), lines)
  }

  @Test
  fun sinkFailureIsSwallowed() {
    TszhLog.sink = { _, _ -> throw RuntimeException("boom") }
    TszhLog.write("TAG", "hello")
    // no exception escapes
  }

  @Test
  fun tsLogMethodsForwardToSink() {
    val lines = mutableListOf<Pair<String, String>>()
    TszhLog.sink = { tag, message -> lines += tag to message }
    TSLog.d("TAG", "debug line")
    TSLog.w("TAG", "warn line")
    TSLog.e("TAG", "error line")
    TSLog.e("TAG", "error detail", RuntimeException("x"))
    assertTrue(lines.contains("TAG" to "debug line"))
    assertTrue(lines.contains("TAG" to "warn line"))
    assertTrue(lines.contains("TAG" to "error line"))
    assertTrue(lines.any { it.first == "TAG" && it.second == "error detail x" })
  }

  @Test
  fun installExposesSharedAppLogUntilUninstalled() {
    val dir = java.nio.file.Files.createTempDirectory("tszhlog").toFile()
    try {
      val appLog = AppLog(dir)
      TszhLog.install(appLog)
      assertEquals(appLog, TszhLog.appLog())
      TszhLog.uninstall()
      assertEquals(null, TszhLog.appLog())
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test
  fun installRoutesSinkToAppLog() {
    val dir = java.nio.file.Files.createTempDirectory("tszhlog").toFile()
    try {
      val appLog = AppLog(dir)
      TszhLog.install(appLog)
      TSLog.d("TAG", "secret tskey-auth-abc123 line")
      val content = appLog.readTail()
      assertTrue(content.contains("TAG: secret <redacted> line"))
      assertTrue(!content.contains("tskey-auth-abc123"))
    } finally {
      dir.deleteRecursively()
    }
  }
}
