// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.status

import kotlinx.serialization.Serializable

@Serializable
data class DerpLatency(
    val name: String = "",
    val latencyMs: Double = 0.0,
    val location: String = "",
)

@Serializable
data class NetcheckReport(
    val udp: Boolean? = null,
    val ipv4: Boolean? = null,
    val ipv6: Boolean? = null,
    val osHasIPv6: Boolean? = null,
    val ipv6CanSend: Boolean? = null,
    val portMapping: String? = null,
    val nearestDerp: String? = null,
    val derp: List<DerpLatency> = emptyList(),
    val error: String? = null,
)

enum class MetricLevel {
  Good,
  Warn,
  Bad,
  Neutral,
}

data class MetricUi(
    val text: String,
    val level: MetricLevel,
)

data class DerpRow(
    val name: String,
    val latencyText: String,
    val location: String,
    val level: MetricLevel,
)

/** netcheck 报告的界面映射（对齐 PC 版 friendlyNetcheck 语义：阈值 <=50 好 / <=150 中 / >150 差）。 */
object NetStatusMapper {
  fun udp(value: Boolean?): MetricUi =
      when (value) {
        true -> MetricUi("✔ 支持", MetricLevel.Good)
        false -> MetricUi("✘ 不支持", MetricLevel.Warn)
        null -> MetricUi("未知", MetricLevel.Neutral)
      }

  fun ipv4(value: Boolean?): MetricUi =
      when (value) {
        true -> MetricUi("✔ 可用", MetricLevel.Good)
        false -> MetricUi("⚠ 受限", MetricLevel.Warn)
        null -> MetricUi("未知", MetricLevel.Neutral)
      }

  fun ipv6(value: Boolean?, osHasIPv6: Boolean? = null): MetricUi =
      when (value) {
        true -> MetricUi("✔ 可用", MetricLevel.Good)
        false ->
            when (osHasIPv6) {
              true -> MetricUi("⚠ 当前网络无 IPv6", MetricLevel.Warn)
              false -> MetricUi("⚠ 系统不支持", MetricLevel.Warn)
              null -> MetricUi("⚠ 不可用", MetricLevel.Warn)
            }
        null -> MetricUi("未知", MetricLevel.Neutral)
      }

  fun derpLevel(latencyMs: Double): MetricLevel =
      when {
        latencyMs.isNaN() || latencyMs.isInfinite() || latencyMs < 0.0 -> MetricLevel.Neutral
        latencyMs <= 50.0 -> MetricLevel.Good
        latencyMs <= 150.0 -> MetricLevel.Warn
        else -> MetricLevel.Bad
      }

  fun formatDerpMs(latencyMs: Double): String =
      if (latencyMs.isNaN() || latencyMs.isInfinite() || latencyMs < 0.0) {
        "未知"
      } else {
        String.format(java.util.Locale.US, "%.1f ms", latencyMs)
      }

  fun derpRows(report: NetcheckReport?): List<DerpRow> =
      report?.derp.orEmpty().sortedWith(compareBy({ it.latencyMs }, { it.name })).map { derp ->
        DerpRow(
            name = derp.name.ifBlank { "?" },
            latencyText = formatDerpMs(derp.latencyMs),
            location = derp.location.ifBlank { "—" },
            level = derpLevel(derp.latencyMs),
        )
      }

  fun nearestText(report: NetcheckReport?): String =
      report?.nearestDerp?.takeIf { it.isNotBlank() } ?: "—"

  fun portMappingText(report: NetcheckReport?): String? =
      report?.portMapping?.takeIf { it.isNotBlank() }
}
