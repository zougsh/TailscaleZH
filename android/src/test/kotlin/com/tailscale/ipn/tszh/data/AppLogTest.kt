// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppLogTest {
  @get:Rule val tmp = TemporaryFolder()

  private fun newLog(maxBytes: Int = AppLog.DEFAULT_MAX_BYTES): AppLog {
    val dir = tmp.newFolder()
    return AppLog(dir, maxBytes = maxBytes, clock = { 1_800_000_000_000L })
  }

  @Test
  fun writeAndReadTail() {
    val log = newLog()
    log.write("TAG", "hello")
    log.write("TAG", "world")
    val lines = log.readTail().lines()
    assertEquals(2, lines.size)
    assertTrue(lines[0].matches(Regex("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2} TAG: hello$")))
    assertTrue(lines[1].endsWith(" TAG: world"))
    assertEquals(File(log.file.parentFile, "tszh-app.log"), log.file)
  }

  @Test
  fun readTailWhenMissingReturnsEmpty() {
    val log = newLog()
    assertEquals("", log.readTail())
  }

  @Test
  fun readTailReturnsLastLinesOnly() {
    val log = newLog()
    for (i in 1..10) log.write("T", "line$i")
    val tail = log.readTail(3).lines()
    assertEquals(listOf("line8", "line9", "line10"), tail.map { it.substringAfter(": ") })
  }

  @Test
  fun redactReplacesTokensAndKeepsUrls() {
    val raw =
        "key=tskey-auth-abc123_XYZ other=hskey-api-999 headscale-preauth-abc url=https://headscale.1taxchina.com:13590"
    val out = Redactor.redact(raw)
    assertFalse(out.contains("tskey-auth-abc123_XYZ"))
    assertFalse(out.contains("hskey-api-999"))
    assertFalse(out.contains("headscale-preauth-abc"))
    assertTrue(out.contains("<redacted>"))
    assertTrue(out.contains("https://headscale.1taxchina.com:13590"))
  }

  @Test
  fun writeRedactsSecrets() {
    val log = newLog()
    log.write("REG", "submit tskey-auth-secretvalue end")
    val content = log.readTail()
    assertFalse(content.contains("tskey-auth-secretvalue"))
    assertTrue(content.contains("<redacted>"))
  }

  @Test
  fun newlinesInTagAndMessageAreSanitized() {
    val log = newLog()
    log.write("TA\nG", "line1\nline2\r\nline3")
    val lines = log.readTail().lines()
    assertEquals(1, lines.size)
    assertTrue(lines[0].contains("TA G: line1 line2  line3"))
  }

  @Test
  fun rotationDropsOldestAndStaysUnderLimit() {
    val lines = 12
    val maxBytes = 220
    val log = newLog(maxBytes = maxBytes)
    for (i in 1..lines) log.write("T", "entry-$i-" + "x".repeat(20))
    assertTrue("file=${log.file.length()}", log.file.length() <= maxBytes)
    val content = log.readTail()
    assertTrue(content.contains("entry-12-"))
    assertFalse(content.contains("entry-1-"))
    val lastLine = content.lines().last()
    assertTrue(lastLine.endsWith("entry-12-" + "x".repeat(20)))
  }

  @Test
  fun clearRemovesFile() {
    val log = newLog()
    log.write("T", "hello")
    assertTrue(log.file.exists())
    log.clear()
    assertFalse(log.file.exists())
    assertEquals("", log.readTail())
  }

  @Test
  fun oversizedMessageIsTruncated() {
    val log = newLog()
    log.write("T", "x".repeat(10_000))
    val content = log.readTail()
    assertTrue(content.contains("...(truncated)"))
    assertTrue("len=${content.length}", content.length <= AppLog.MAX_MESSAGE_CHARS + 120)
    assertTrue(log.file.length() < 8192)
  }
}
