// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.core

import java.net.URI

/**
 * 登录链接 URL 校验（对齐 PC 版 allowedAuthURL 规则）： 仅 https，无 userinfo，raw authority 与解析后的 host[:port] 完全一致（防
 * user@host 混淆）， host[:port] 属于允许集合（登录官网 + 实际/目标控制服务器 authority）。
 */
object AuthUrlPolicy {
  const val OFFICIAL_LOGIN_HOST = "login.tailscale.com"
  private const val MAX_URL_CHARS = 4096
  private val SCHEME_RE = Regex("^https://[^\\s\\\\]+$")

  fun allowedHosts(actualServer: String?, targetServer: String?): Set<String> {
    val out = linkedSetOf(OFFICIAL_LOGIN_HOST)
    for (raw in listOf(actualServer, targetServer)) {
      val valid = ServerUrlPolicy.normalizeAndValidate(raw) ?: continue
      ServerUrlPolicy.authorityOf(valid)?.let { out.add(it) }
    }
    return out
  }

  fun accepted(raw: String?, allowedHosts: Set<String>): String? {
    val s = raw?.trim() ?: return null
    if (s.isEmpty() || s.length > MAX_URL_CHARS) return null
    if (!SCHEME_RE.matches(s)) return null
    val authorityRaw = s.removePrefix("https://").takeWhile { it != '/' && it != '?' && it != '#' }
    if (authorityRaw.isEmpty() || authorityRaw.contains('@')) return null
    val uri =
        try {
          URI(s)
        } catch (e: Exception) {
          return null
        }
    if (uri.scheme != "https") return null
    if (uri.rawUserInfo != null) return null
    val host = uri.host ?: return null
    val normalizedAuthority = (if (uri.port == -1) host else "$host:${uri.port}").lowercase()
    if (authorityRaw.lowercase() != normalizedAuthority) return null
    if (allowedHosts.none { it.lowercase() == normalizedAuthority }) return null
    return s
  }
}
