// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.status

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetcheckModelsTest {
  @Test
  fun reportJsonParsingToleratesExtraAndMissingFields() {
    val json = Json { ignoreUnknownKeys = true }
    val full =
        """
        {"udp":true,"ipv4":true,"ipv6":false,"osHasIPv6":true,"ipv6CanSend":false,
         "portMapping":"UPnP: 是，NAT-PMP: 否",
         "nearestDerp":"hkg","derp":[{"name":"hkg","latencyMs":83.8,"location":"Hong Kong"},
         {"name":"tok","latencyMs":150.0}],"futureField":123}
        """
            .trimIndent()
    val report = json.decodeFromString<NetcheckReport>(full)
    assertEquals(true, report.udp)
    assertEquals(true, report.ipv4)
    assertEquals(false, report.ipv6)
    assertEquals(true, report.osHasIPv6)
    assertEquals(false, report.ipv6CanSend)
    assertEquals("UPnP: 是，NAT-PMP: 否", report.portMapping)
    assertEquals("hkg", report.nearestDerp)
    assertEquals(2, report.derp.size)
    assertEquals("Hong Kong", report.derp[0].location)
    assertEquals("", report.derp[1].location)
    assertNull(report.error)

    val minimal = json.decodeFromString<NetcheckReport>("{}")
    assertNull(minimal.udp)
    assertNull(minimal.ipv4)
    assertNull(minimal.ipv6)
    assertNull(minimal.nearestDerp)
    assertTrue(minimal.derp.isEmpty())
    assertNull(minimal.error)

    val errored = json.decodeFromString<NetcheckReport>("{\"error\":\"DERP 地图不可用\",\"derp\":[]}")
    assertEquals("DERP 地图不可用", errored.error)
  }

  @Test
  fun metricTextMappings() {
    assertEquals(MetricUi("✔ 支持", MetricLevel.Good), NetStatusMapper.udp(true))
    assertEquals(MetricUi("✘ 不支持", MetricLevel.Warn), NetStatusMapper.udp(false))
    assertEquals(MetricUi("未知", MetricLevel.Neutral), NetStatusMapper.udp(null))

    assertEquals(MetricUi("✔ 可用", MetricLevel.Good), NetStatusMapper.ipv4(true))
    assertEquals(MetricUi("⚠ 受限", MetricLevel.Warn), NetStatusMapper.ipv4(false))
    assertEquals(MetricUi("未知", MetricLevel.Neutral), NetStatusMapper.ipv4(null))

    assertEquals(MetricUi("✔ 可用", MetricLevel.Good), NetStatusMapper.ipv6(true))
    assertEquals(MetricUi("⚠ 不可用", MetricLevel.Warn), NetStatusMapper.ipv6(false))
    assertEquals(
        MetricUi("⚠ 当前网络无 IPv6", MetricLevel.Warn),
        NetStatusMapper.ipv6(false, osHasIPv6 = true),
    )
    assertEquals(
        MetricUi("⚠ 系统不支持", MetricLevel.Warn),
        NetStatusMapper.ipv6(false, osHasIPv6 = false),
    )
    assertEquals(MetricUi("未知", MetricLevel.Neutral), NetStatusMapper.ipv6(null))
  }

  @Test
  fun derpLevelThresholds() {
    assertEquals(MetricLevel.Good, NetStatusMapper.derpLevel(0.0))
    assertEquals(MetricLevel.Good, NetStatusMapper.derpLevel(50.0))
    assertEquals(MetricLevel.Warn, NetStatusMapper.derpLevel(50.1))
    assertEquals(MetricLevel.Warn, NetStatusMapper.derpLevel(150.0))
    assertEquals(MetricLevel.Bad, NetStatusMapper.derpLevel(150.1))
    assertEquals(MetricLevel.Neutral, NetStatusMapper.derpLevel(-1.0))
    assertEquals(MetricLevel.Neutral, NetStatusMapper.derpLevel(Double.NaN))
    assertEquals(MetricLevel.Neutral, NetStatusMapper.derpLevel(Double.POSITIVE_INFINITY))
  }

  @Test
  fun derpLatencyFormatting() {
    assertEquals("83.8 ms", NetStatusMapper.formatDerpMs(83.8))
    assertEquals("0.0 ms", NetStatusMapper.formatDerpMs(0.0))
    assertEquals("未知", NetStatusMapper.formatDerpMs(-5.0))
    assertEquals("未知", NetStatusMapper.formatDerpMs(Double.NaN))
    assertEquals("未知", NetStatusMapper.formatDerpMs(Double.NEGATIVE_INFINITY))
  }

  @Test
  fun derpRowsSortedWithFallbacks() {
    val report =
        NetcheckReport(
            derp =
                listOf(
                    DerpLatency(name = "tok", latencyMs = 80.0, location = "Tokyo"),
                    DerpLatency(name = "", latencyMs = 20.0, location = ""),
                    DerpLatency(name = "hkg", latencyMs = 80.0, location = "Hong Kong"),
                )
        )
    val rows = NetStatusMapper.derpRows(report)
    assertEquals(listOf("?", "hkg", "tok"), rows.map { it.name })
    assertEquals("—", rows[0].location)
    assertEquals("20.0 ms", rows[0].latencyText)
    assertEquals(MetricLevel.Warn, rows[1].level)
    assertEquals("Tokyo", rows[2].location)
    assertTrue(NetStatusMapper.derpRows(null).isEmpty())
  }

  @Test
  fun nearestAndPortMappingFallbacks() {
    assertEquals("—", NetStatusMapper.nearestText(null))
    assertEquals("—", NetStatusMapper.nearestText(NetcheckReport()))
    assertEquals("—", NetStatusMapper.nearestText(NetcheckReport(nearestDerp = "  ")))
    assertEquals("hkg", NetStatusMapper.nearestText(NetcheckReport(nearestDerp = "hkg")))
    assertNull(NetStatusMapper.portMappingText(NetcheckReport()))
    assertNull(NetStatusMapper.portMappingText(NetcheckReport(portMapping = " ")))
    assertEquals("x", NetStatusMapper.portMappingText(NetcheckReport(portMapping = "x")))
  }
}
