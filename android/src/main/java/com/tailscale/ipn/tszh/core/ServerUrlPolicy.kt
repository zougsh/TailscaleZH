// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.core

import java.net.URI

/**
 * 控制服务器 URL 校验（对齐 PC 版 verifiedServer 规则）： 仅 https，必须有 host，无 userinfo/query/fragment/反斜杠/空白，长度 ≤
 * 2048；输入先 trim。
 */
object ServerUrlPolicy {
  const val MAX_URL_CHARS = 2048
  private val SCHEME_RE = Regex("^https://[^\\s\\\\]+$")

  fun normalizeAndValidate(raw: String?): String? {
    if (raw == null) return null
    val s = raw.trim()
    if (s.isEmpty() || s.length > MAX_URL_CHARS) return null
    if (!SCHEME_RE.matches(s)) return null
    if (s.contains('?') || s.contains('#')) return null
    val uri =
        try {
          URI(s)
        } catch (e: Exception) {
          return null
        }
    if (uri.scheme != "https") return null
    if (uri.rawUserInfo != null) return null
    val authority = uri.rawAuthority ?: return null
    if (authority.contains('@')) return null
    if (uri.host.isNullOrEmpty()) return null
    return s
  }

  /** 小写 host（不含端口）；输入须是已通过 normalizeAndValidate 的 URL。 */
  fun hostOf(validUrl: String): String? =
      try {
        URI(validUrl).host?.lowercase()
      } catch (e: Exception) {
        null
      }

  /** 小写 authority（host[:port]）；输入须是已通过 normalizeAndValidate 的 URL。 */
  fun authorityOf(validUrl: String): String? =
      try {
        val uri = URI(validUrl)
        val host = uri.host?.lowercase() ?: return null
        if (uri.port == -1) host else "$host:${uri.port}"
      } catch (e: Exception) {
        null
      }

  /** 是否 Tailscale 官方控制面/子域（不依赖 includes 子串匹配，避免伪造域名误判）。 */
  fun isOfficialTailscale(raw: String?): Boolean {
    val valid = normalizeAndValidate(raw) ?: return false
    val host = hostOf(valid) ?: return false
    return host == "controlplane.tailscale.com" || host.endsWith(".tailscale.com")
  }
}
