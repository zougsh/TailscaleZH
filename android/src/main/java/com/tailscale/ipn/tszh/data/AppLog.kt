// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.data

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

interface AppLogPort {
  fun write(tag: String, message: String)

  fun readTail(maxLines: Int = DEFAULT_TAIL_LINES): String

  fun clear()

  companion object {
    const val DEFAULT_TAIL_LINES = 500
  }
}

/** 日志脱敏：接入码/API key 形态的 token 一律替换，普通 URL（headscale.xxx）不受影响。 */
object Redactor {
  private val patterns =
      listOf(
          Regex("tskey-[A-Za-z0-9_-]+"),
          Regex("hskey-[A-Za-z0-9_-]+"),
          Regex("headscale-[A-Za-z0-9_-]+"),
      )

  fun redact(text: String): String {
    var out = text
    for (p in patterns) {
      out = p.replace(out, "<redacted>")
    }
    return out
  }
}

/** 应用私有日志文件（filesDir/tszh-app.log）：单文件上限 512KiB，超限保留后半（最旧丢弃）， 写入前脱敏并压平换行（防日志注入）。线程安全。 */
class AppLog(
    private val dir: File,
    private val maxBytes: Int = DEFAULT_MAX_BYTES,
    private val clock: () -> Long = { System.currentTimeMillis() },
) : AppLogPort {
  private val lock = Any()

  val file: File
    get() = File(dir, FILE_NAME)

  override fun write(tag: String, message: String) {
    val line = formatLine(tag, message)
    synchronized(lock) {
      if (!dir.exists()) dir.mkdirs()
      val incoming = line.toByteArray(Charsets.UTF_8).size
      rotateIfNeeded(incoming)
      file.appendText(line, Charsets.UTF_8)
    }
  }

  override fun readTail(maxLines: Int): String {
    synchronized(lock) {
      if (!file.exists()) return ""
      val lines = file.readLines(Charsets.UTF_8)
      if (maxLines <= 0) return ""
      return lines.takeLast(maxLines).joinToString("\n")
    }
  }

  override fun clear() {
    synchronized(lock) { if (file.exists()) file.delete() }
  }

  private fun formatLine(tag: String, message: String): String {
    val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(clock()))
    val safeTag = sanitize(tag)
    val redacted = sanitize(Redactor.redact(message))
    val safeMsg =
        if (redacted.length > MAX_MESSAGE_CHARS) {
          redacted.take(MAX_MESSAGE_CHARS) + "...(truncated)"
        } else {
          redacted
        }
    return "$ts $safeTag: $safeMsg\n"
  }

  private fun sanitize(text: String): String =
      text.replace('\r', ' ').replace('\n', ' ').replace('\u0000', ' ')

  private fun rotateIfNeeded(incoming: Int) {
    if (!file.exists()) return
    if (file.length() + incoming <= maxBytes) return
    val bytes = file.readBytes()
    val keep = maxBytes / 2
    if (bytes.size <= keep) return
    val tail = bytes.copyOfRange(bytes.size - keep, bytes.size)
    val firstNewline = tail.indexOf('\n'.code.toByte())
    val clean =
        if (firstNewline in 0 until tail.size - 1) tail.copyOfRange(firstNewline + 1, tail.size)
        else ByteArray(0)
    if (clean.isEmpty()) {
      file.delete()
    } else {
      file.writeBytes(clean)
    }
  }

  companion object {
    const val FILE_NAME = "tszh-app.log"
    const val DEFAULT_MAX_BYTES = 512 * 1024
    const val MAX_MESSAGE_CHARS = 4096
  }
}
