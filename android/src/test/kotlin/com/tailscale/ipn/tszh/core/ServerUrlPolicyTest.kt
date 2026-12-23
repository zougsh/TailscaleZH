// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerUrlPolicyTest {
  @Test
  fun validHttpsWithPortAndPathAccepted() {
    assertEquals(
        "https://headscale.example.com:13590",
        ServerUrlPolicy.normalizeAndValidate("https://headscale.example.com:13590"),
    )
    assertEquals(
        "https://headscale.example.com:13590/prefix",
        ServerUrlPolicy.normalizeAndValidate("https://headscale.example.com:13590/prefix"),
    )
    assertEquals(
        "https://controlplane.tailscale.com",
        ServerUrlPolicy.normalizeAndValidate("https://controlplane.tailscale.com"),
    )
  }

  @Test
  fun inputIsTrimmed() {
    assertEquals("https://h", ServerUrlPolicy.normalizeAndValidate("  https://h  "))
    assertEquals("https://h", ServerUrlPolicy.normalizeAndValidate("\thttps://h\n"))
  }

  @Test
  fun invalidValuesRejected() {
    val invalid =
        listOf(
            null,
            "",
            "   ",
            "http://h",
            "https://user:pass@h",
            "https://user@h",
            "https://h/?a=1",
            "https://h/#frag",
            "https://h\\evil",
            "https://h path",
            "https://",
            "https:///path",
            "ftp://h",
        )
    for (value in invalid) {
      assertNull("应被拒绝: $value", ServerUrlPolicy.normalizeAndValidate(value))
    }
  }

  @Test
  fun lengthBoundary() {
    val ok = "https://" + "a".repeat(ServerUrlPolicy.MAX_URL_CHARS - "https://".length)
    assertEquals(ServerUrlPolicy.MAX_URL_CHARS, ok.length)
    assertEquals(ok, ServerUrlPolicy.normalizeAndValidate(ok))

    val tooLong = "https://" + "a".repeat(ServerUrlPolicy.MAX_URL_CHARS - "https://".length + 1)
    assertNull(ServerUrlPolicy.normalizeAndValidate(tooLong))
  }

  @Test
  fun hostAndAuthorityExtraction() {
    assertEquals(
        "headscale.example.com",
        ServerUrlPolicy.hostOf("https://headscale.example.com:13590"),
    )
    assertEquals(
        "headscale.example.com:13590",
        ServerUrlPolicy.authorityOf("https://headscale.example.com:13590"),
    )
    assertEquals(
        "controlplane.tailscale.com",
        ServerUrlPolicy.authorityOf("https://controlplane.tailscale.com"),
    )
    assertEquals("mixed.example.com", ServerUrlPolicy.hostOf("https://MIXED.Example.COM/path"))
  }

  @Test
  fun officialTailscaleDetection() {
    assertTrue(ServerUrlPolicy.isOfficialTailscale("https://controlplane.tailscale.com"))
    assertTrue(ServerUrlPolicy.isOfficialTailscale("https://foo.tailscale.com"))
    assertFalse(ServerUrlPolicy.isOfficialTailscale("https://headscale.example.com"))
    assertFalse(ServerUrlPolicy.isOfficialTailscale("https://tailscale.com.evil.example"))
    assertFalse(ServerUrlPolicy.isOfficialTailscale("https://evil-tailscale.com"))
    assertFalse(ServerUrlPolicy.isOfficialTailscale("http://controlplane.tailscale.com"))
    assertFalse(ServerUrlPolicy.isOfficialTailscale(null))
  }
}
