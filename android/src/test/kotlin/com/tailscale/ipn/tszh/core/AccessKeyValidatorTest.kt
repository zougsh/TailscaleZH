// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AccessKeyValidatorTest {
  private val server = "https://headscale.example.com:13590"

  @Test
  fun invalidServerReportedFirst() {
    assertEquals(AccessKeyCheck.InvalidServer, AccessKeyValidator.validate("http://h", "key"))
    assertEquals(AccessKeyCheck.InvalidServer, AccessKeyValidator.validate("https://u@h", ""))
  }

  @Test
  fun emptyKeyRejected() {
    assertEquals(AccessKeyCheck.EmptyKey, AccessKeyValidator.validate(server, ""))
    assertEquals(AccessKeyCheck.EmptyKey, AccessKeyValidator.validate(server, null))
  }

  @Test
  fun keyLengthBoundary() {
    val ok = "k".repeat(AccessKeyValidator.MAX_KEY_CHARS)
    assertEquals(AccessKeyCheck.Ok, AccessKeyValidator.validate(server, ok))

    val tooLong = "k".repeat(AccessKeyValidator.MAX_KEY_CHARS + 1)
    assertEquals(AccessKeyCheck.TooLong, AccessKeyValidator.validate(server, tooLong))
  }

  @Test
  fun whitespaceInKeyIsNotTrimmed() {
    assertEquals(AccessKeyCheck.Ok, AccessKeyValidator.validate(server, "  k  "))
    assertEquals(AccessKeyCheck.Ok, AccessKeyValidator.validate(server, "   "))
  }

  @Test
  fun requestBodySizeCounting() {
    // {"key":"k","server":"https://h"} = 8 + 1 + 12 + 9 + 2 = 32
    assertEquals(32, AccessKeyValidator.requestBodyUtf8Size("https://h", "k"))
  }

  @Test
  fun asciiRequestSizeBoundary() {
    // total = 22 + keyBytes + serverBytes; server = 8 + N; key = 2048
    val serverOk = "https://" + "a".repeat(2018) // 2026 chars
    assertEquals(
        4096,
        AccessKeyValidator.requestBodyUtf8Size(
            serverOk,
            "k".repeat(AccessKeyValidator.MAX_KEY_CHARS),
        ),
    )
    assertEquals(
        AccessKeyCheck.Ok,
        AccessKeyValidator.validate(serverOk, "k".repeat(AccessKeyValidator.MAX_KEY_CHARS)),
    )

    val serverTooBig = "https://" + "a".repeat(2019) // 2027 chars
    assertEquals(
        4097,
        AccessKeyValidator.requestBodyUtf8Size(
            serverTooBig,
            "k".repeat(AccessKeyValidator.MAX_KEY_CHARS),
        ),
    )
    assertEquals(
        AccessKeyCheck.RequestTooLarge,
        AccessKeyValidator.validate(serverTooBig, "k".repeat(AccessKeyValidator.MAX_KEY_CHARS)),
    )
  }

  @Test
  fun multibyteKeyCountedInUtf8Bytes() {
    val serverMin = "https://h" // 9 chars → budget for key bytes = 4096 - 22 - 9 = 4065
    val emoji = "\uD83D\uDE00" // U+1F600, 2 UTF-16 chars, 4 UTF-8 bytes
    val okKey = emoji.repeat(1016) // 4064 bytes, 2032 chars ≤ 2048
    assertEquals(4095, AccessKeyValidator.requestBodyUtf8Size(serverMin, okKey))
    assertEquals(AccessKeyCheck.Ok, AccessKeyValidator.validate(serverMin, okKey))

    val tooBigKey = emoji.repeat(1017) // 4068 bytes, 2034 chars
    assertEquals(4099, AccessKeyValidator.requestBodyUtf8Size(serverMin, tooBigKey))
    assertEquals(AccessKeyCheck.RequestTooLarge, AccessKeyValidator.validate(serverMin, tooBigKey))
  }

  @Test
  fun jsonStringEscapesSpecialCharacters() {
    assertEquals("\"a\\\"b\\\\c\\n\"", AccessKeyValidator.jsonString("a\"b\\c\n"))
    assertEquals("\"\\u0001\"", AccessKeyValidator.jsonString("\u0001"))
  }
}
