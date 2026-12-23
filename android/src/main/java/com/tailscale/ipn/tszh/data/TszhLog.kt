// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.data

/** 应用日志落盘桥：把 Go 内核日志（App.log）与界面 TSLog 统一写入 AppLog；不抛异常、不递归。 */
object TszhLog {
  @Volatile var sink: ((tag: String, message: String) -> Unit)? = null

  @Volatile private var installed: AppLogPort? = null

  fun write(tag: String, message: String) {
    try {
      sink?.invoke(tag.ifBlank { "Tszh" }, message)
    } catch (_: Exception) {
      // 日志失败不能影响主流程
    }
  }

  fun install(appLog: AppLogPort) {
    installed = appLog
    sink = { tag, message -> appLog.write(tag, message) }
  }

  fun uninstall() {
    sink = null
    installed = null
  }

  /** 与 Go 内核日志共享的同一 AppLog 实例（未安装时为 null）。 */
  fun appLog(): AppLogPort? = installed
}
