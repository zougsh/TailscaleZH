// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthUrlPolicyTest {
  private val actual = "https://headscale.1taxchina.com:13590"
  private val target = "https://headscale.example.com"
  private val hosts = AuthUrlPolicy.allowedHosts(actual, target)

  @Test
  fun allowedHostsIncludesOfficialAndServerAuthorities() {
    assertEquals(
        setOf("login.tailscale.com", "headscale.1taxchina.com:13590", "headscale.example.com"),
        hosts,
    )
  }

  @Test
  fun allowedHostsSkipsInvalidServers() {
    assertEquals(setOf("login.tailscale.com"), AuthUrlPolicy.allowedHosts("http://bad", "nonsense"))
    assertEquals(setOf("login.tailscale.com"), AuthUrlPolicy.allowedHosts(null, null))
  }

  @Test
  fun validAuthUrlsAccepted() {
    val ok =
        listOf(
            "https://login.tailscale.com/a/abc123",
            "https://login.tailscale.com/start?foo=bar",
            "https://headscale.1taxchina.com:13590/register?auth=1",
            "https://headscale.example.com/a/xyz",
        )
    for (url in ok) {
      assertEquals("应接受: $url", url, AuthUrlPolicy.accepted(url, hosts))
    }
  }

  @Test
  fun adversarialAuthUrlsRejected() {
    val bad =
        listOf(
            null,
            "",
            "http://login.tailscale.com/a/abc",
            "https://evil.example.com/a/abc",
            "https://login.tailscale.com.evil.example/a/abc",
            "https://user@login.tailscale.com/a/abc",
            "https://login.tailscale.com@evil.example/a/abc",
            "https://login.tailscale.com:443/a/abc",
            "https://login.tailscale.com\\@evil.example/a",
            "https://login.tailscale.com%40evil.example/a",
            "https://headscale.1taxchina.com/a/abc",
            "https://headscale.1taxchina.com:13591/a/abc",
            "javascript:alert(1)",
            "https://login.tailscale.com/a b",
        )
    for (url in bad) {
      assertNull("应拒绝: $url", AuthUrlPolicy.accepted(url, hosts))
    }
  }

  @Test
  fun caseInsensitiveAuthorityMatches() {
    val url = "https://Headscale.Example.COM/register"
    assertTrue(AuthUrlPolicy.accepted(url, hosts) != null)
  }
}
