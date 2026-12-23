// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.speedtest

import com.tailscale.ipn.ui.model.IpnState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedtestModelsTest {
  @Test
  fun formatLatencyValues() {
    assertEquals("0.0 ms", SpeedtestFormatter.formatLatency(0.0))
    assertEquals("0.0 ms", SpeedtestFormatter.formatLatency(-0.0))
    assertEquals("12.3 ms", SpeedtestFormatter.formatLatency(0.0123))
    assertEquals("150.0 ms", SpeedtestFormatter.formatLatency(0.15))
    assertEquals("1234.5 ms", SpeedtestFormatter.formatLatency(1.2345))
  }

  @Test
  fun formatLatencyInvalidValuesReturnNull() {
    assertNull(SpeedtestFormatter.formatLatency(Double.NaN))
    assertNull(SpeedtestFormatter.formatLatency(-0.001))
    assertNull(SpeedtestFormatter.formatLatency(Double.POSITIVE_INFINITY))
    assertNull(SpeedtestFormatter.formatLatency(Double.NEGATIVE_INFINITY))
  }

  @Test
  fun pathOfMappings() {
    assertEquals(
        PathUi.Direct,
        SpeedtestFormatter.pathOf(IpnState.PeerStatus(CurAddr = "1.2.3.4:1")),
    )
    assertEquals(
        PathUi.Direct,
        SpeedtestFormatter.pathOf(
            IpnState.PeerStatus(CurAddr = "1.2.3.4:1", PeerRelay = "x", Relay = "hkg")
        ),
    )
    assertEquals(PathUi.PeerRelay, SpeedtestFormatter.pathOf(IpnState.PeerStatus(PeerRelay = "r1")))
    val derp = SpeedtestFormatter.pathOf(IpnState.PeerStatus(Relay = "hkg"))
    assertTrue(derp is PathUi.Derp)
    assertEquals("经中继（DERP hkg）", derp.label)
    assertEquals(PathUi.Pending, SpeedtestFormatter.pathOf(IpnState.PeerStatus()))
    assertEquals(PathUi.Pending, SpeedtestFormatter.pathOf(null))
  }

  @Test
  fun timeoutDetection() {
    assertTrue(SpeedtestFormatter.isTimeout(RuntimeException("request timeout")))
    assertTrue(SpeedtestFormatter.isTimeout(RuntimeException("context deadline exceeded")))
    assertTrue(SpeedtestFormatter.isTimeout(RuntimeException("operation timed out")))
    assertTrue(
        SpeedtestFormatter.isTimeout(RuntimeException("wrap", IllegalStateException("Timeout")))
    )
    assertFalse(SpeedtestFormatter.isTimeout(RuntimeException("boom")))
    assertFalse(SpeedtestFormatter.isTimeout(null))
  }

  @Test
  fun failureMessages() {
    assertEquals("测试失败：no route", SpeedtestFormatter.failureFromPingError("no route"))
    assertEquals("测试失败：未知原因", SpeedtestFormatter.failureFromPingError(""))
    assertEquals("测试失败：未知原因", SpeedtestFormatter.failureFromPingError(null))
    assertEquals("测试失败：未知错误", SpeedtestFormatter.unknownFailure())
    assertEquals(
        "请求超时（2 秒），请确认 alpha 在线或稍后重试",
        SpeedtestFormatter.timeoutMessage("alpha"),
    )
  }
}
