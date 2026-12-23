// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.core

sealed class AccessKeyCheck {
  object Ok : AccessKeyCheck()

  object InvalidServer : AccessKeyCheck()

  object EmptyKey : AccessKeyCheck()

  object TooLong : AccessKeyCheck()

  object RequestTooLarge : AccessKeyCheck()
}

/**
 * 接入码校验（对齐 PC 版 registerMachine 规则）：服务器合法 URL、key 非空（不 trim）、 字符数 ≤ 2048、JSON 请求体
 * {"key":…,"server":…} 的 UTF-8 字节数 ≤ 4096。
 */
object AccessKeyValidator {
  const val MAX_KEY_CHARS = 2048
  const val MAX_REQUEST_BYTES = 4096

  fun validate(serverRaw: String?, key: String?): AccessKeyCheck {
    val server =
        ServerUrlPolicy.normalizeAndValidate(serverRaw) ?: return AccessKeyCheck.InvalidServer
    if (key.isNullOrEmpty()) return AccessKeyCheck.EmptyKey
    if (key.length > MAX_KEY_CHARS) return AccessKeyCheck.TooLong
    if (requestBodyUtf8Size(server, key) > MAX_REQUEST_BYTES) return AccessKeyCheck.RequestTooLarge
    return AccessKeyCheck.Ok
  }

  fun requestBodyUtf8Size(server: String, key: String): Int = buildString {
    append("{\"key\":")
    append(jsonString(key))
    append(",\"server\":")
    append(jsonString(server))
    append("}")
  }
      .toByteArray(Charsets.UTF_8)
      .size

  internal fun jsonString(value: String): String {
    val sb = StringBuilder(value.length + 2)
    sb.append('"')
    for (ch in value) {
      when (ch) {
        '"' -> sb.append("\\\"")
        '\\' -> sb.append("\\\\")
        '\n' -> sb.append("\\n")
        '\r' -> sb.append("\\r")
        '\t' -> sb.append("\\t")
        '\b' -> sb.append("\\b")
        '\u000C' -> sb.append("\\f")
        else ->
            if (ch < ' ') {
              sb.append("\\u%04x".format(ch.code))
            } else {
              sb.append(ch)
            }
      }
    }
    sb.append('"')
    return sb.toString()
  }
}
