// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.speedtest

import com.tailscale.ipn.ui.model.IpnState
import java.util.Locale

sealed class PathUi(val label: String) {
  object Direct : PathUi("直连")

  object PeerRelay : PathUi("经中继（peer relay）")

  data class Derp(val name: String) : PathUi("经中继（DERP $name）")

  object Pending : PathUi("待检测")
}

data class SpeedtestCandidate(
    val id: String,
    val host: String,
    val ip: String,
)

data class SpeedtestResult(
    val host: String,
    val latencyText: String,
    val path: PathUi,
)

object SpeedtestFormatter {
  /** 延迟秒 → "12.3 ms"；NaN/负数/Infinity 返回 null（UI 显示「未知」）。 */
  fun formatLatency(seconds: Double): String? {
    if (seconds.isNaN() || seconds.isInfinite() || seconds < 0.0) return null
    if (seconds == 0.0) return "0.0 ms"
    val ms = seconds * 1000.0
    if (!ms.isFinite()) return null
    return String.format(Locale.US, "%.1f ms", ms)
  }

  /** 连接路径：CurAddr→直连；PeerRelay→peer relay；Relay→DERP；其余待检测（对齐官方 PingViewModel 判定）。 */
  fun pathOf(peerStatus: IpnState.PeerStatus?): PathUi {
    val ps = peerStatus ?: return PathUi.Pending
    if (!ps.CurAddr.isNullOrEmpty()) return PathUi.Direct
    if (!ps.PeerRelay.isNullOrEmpty()) return PathUi.PeerRelay
    if (!ps.Relay.isNullOrEmpty()) return PathUi.Derp(ps.Relay)
    return PathUi.Pending
  }

  fun isTimeout(error: Throwable?): Boolean {
    val text = ((error?.message ?: "") + " " + (error?.cause?.message ?: "")).lowercase(Locale.US)
    return text.contains("timeout") ||
        text.contains("timed out") ||
        text.contains("deadline exceeded")
  }

  fun failureFromPingError(err: String?): String =
      if (err.isNullOrBlank()) "测试失败：未知原因" else "测试失败：$err"

  fun timeoutMessage(host: String): String = "请求超时（2 秒），请确认 $host 在线或稍后重试"

  fun unknownFailure(): String = "测试失败：未知错误"
}
