// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.speedtest

import com.tailscale.ipn.tszh.core.BackendUiState
import com.tailscale.ipn.tszh.nodes.NodeRowMapper
import com.tailscale.ipn.tszh.testutil.FakeLocalApi
import com.tailscale.ipn.tszh.testutil.FakeStateSource
import com.tailscale.ipn.tszh.testutil.NodeFixtures
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnState
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeedtestViewModelTest {
  private val selfNode =
      NodeFixtures.node(id = "self", computedName = "my-phone", ipv4 = "100.64.0.4")
  private val alpha =
      NodeFixtures.node(id = "a", key = "key-a", computedName = "alpha", ipv4 = "100.64.0.5")
  private val beta =
      NodeFixtures.node(id = "b", key = "key-b", computedName = "beta", ipv4 = "100.64.0.6")

  private class Harness(
      val source: FakeStateSource,
      val api: FakeLocalApi,
      val vm: SpeedtestViewModel,
  )

  private fun TestScope.create(
      peers: List<com.tailscale.ipn.ui.model.Tailcfg.Node> = listOf(alpha, beta),
      status: Result<IpnState.Status> =
          Result.success(
              NodeFixtures.status(
                  peers = mapOf("key-a" to IpnState.PeerStatus(CurAddr = "2.2.2.2:41641"))
              )
          ),
  ): Harness {
    val source = FakeStateSource(Ipn.State.Running)
    source.netmap.value = NodeFixtures.netmap(selfNode, peers)
    source.refreshResult = status
    val api = FakeLocalApi()
    val vm = SpeedtestViewModel(source, api, backgroundScope)
    runCurrent()
    return Harness(source, api, vm)
  }

  @Test
  fun candidatesSortedAndExcludeSelfNoIpAndMullvad() = runTest {
    val noIp = NodeFixtures.node(id = "noip", computedName = "no-ip")
    val mullvad =
        NodeFixtures.node(
            id = "m",
            computedName = "x.mullvad.ts.net",
            ipv4 = "100.64.0.50",
        )
    val h = create(peers = listOf(beta, noIp, mullvad, selfNode, alpha))
    assertEquals(listOf("alpha", "beta"), h.vm.ui.value.candidates.map { it.host })
    assertEquals("a", h.vm.ui.value.selectedId)
    assertEquals(0, h.source.refreshCalls)
    assertEquals(0, h.api.pingRequests.size)
  }

  @Test
  fun offlinePeersAreExcludedFromCandidates() = runTest {
    val offline =
        NodeFixtures.node(
            id = "off",
            computedName = "old-phone",
            ipv4 = "100.64.0.8",
            online = false,
        )
    val online = NodeFixtures.node(id = "on", computedName = "online-peer", ipv4 = "100.64.0.9")
    val h = create(peers = listOf(offline, online))
    assertEquals(listOf("online-peer"), h.vm.ui.value.candidates.map { it.host })
  }

  @Test
  fun successFlowRunsStatusOnceAndPingOnce() = runTest {
    val h = create()
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "100.64.0.5", Err = "", LatencySeconds = 0.0123))
    }
    h.vm.startTest()
    assertTrue(h.vm.ui.value.testing)
    runCurrent()
    assertEquals(1, h.source.refreshCalls)
    assertEquals(1, h.api.pingRequests.size)
    assertEquals("key-a", h.api.pingRequests[0].Key)
    val ui = h.vm.ui.value
    assertFalse(ui.testing)
    assertNull(ui.error)
    assertEquals(
        SpeedtestResult(host = "alpha", latencyText = "12.3 ms", path = PathUi.Direct),
        ui.result,
    )
  }

  @Test
  fun pingErrFieldBecomesFailureWithRawText() = runTest {
    val h = create()
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "", Err = "no route to host", LatencySeconds = 0.0))
    }
    h.vm.startTest()
    runCurrent()
    val ui = h.vm.ui.value
    assertFalse(ui.testing)
    assertNull(ui.result)
    assertEquals("测试失败：no route to host", ui.error)
  }

  @Test
  fun genericPingExceptionBecomesUnknownFailure() = runTest {
    val h = create()
    h.api.pingResult = { Result.failure(IOException("boom")) }
    h.vm.startTest()
    runCurrent()
    assertEquals("测试失败：未知错误", h.vm.ui.value.error)
    assertNull(h.vm.ui.value.result)
  }

  @Test
  fun timeoutExceptionBecomesFriendlyTimeoutMessage() = runTest {
    val h = create()
    h.api.pingResult = { Result.failure(RuntimeException("request timeout")) }
    h.vm.startTest()
    runCurrent()
    val error = h.vm.ui.value.error
    assertNotNull(error)
    assertTrue(error!!.contains("请求超时"))
    assertTrue(error.contains("alpha"))
  }

  @Test
  fun testNowSelectsNodeRowAndStartsTest() = runTest {
    val h = create()
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "100.64.0.6", Err = "", LatencySeconds = 0.012))
    }
    val rowId =
        NodeRowMapper.rows(h.source.netmap.value, null, null, BackendUiState.Running)
            .first { it.host == "beta" }
            .id
    assertTrue(h.vm.testNow(rowId))
    assertTrue(h.vm.ui.value.testing)
    runCurrent()
    assertEquals("b", h.vm.ui.value.selectedId)
    assertEquals(1, h.api.pingRequests.size)
    assertEquals("key-b", h.api.pingRequests[0].Key)
    assertEquals("beta", h.vm.ui.value.result!!.host)
    assertEquals("12.0 ms", h.vm.ui.value.result!!.latencyText)
  }

  @Test
  fun testNowIgnoresSelfOfflineAndUnknownNodes() = runTest {
    val offline =
        NodeFixtures.node(
            id = "off",
            computedName = "old-phone",
            ipv4 = "100.64.0.8",
            online = false,
        )
    val h = create(peers = listOf(alpha, beta, offline, selfNode))
    assertFalse(h.vm.testNow("self"))
    assertFalse(h.vm.testNow("off"))
    assertFalse(h.vm.testNow("no-such-id"))
    runCurrent()
    assertEquals("a", h.vm.ui.value.selectedId)
    assertFalse(h.vm.ui.value.testing)
    assertTrue(h.api.pingRequests.isEmpty())
    assertEquals(0, h.source.refreshCalls)
  }

  @Test
  fun switchingSelectionDuringTestDropsOldResultAndStartsFresh() = runTest {
    val h = create()
    h.api.pingDelayMs = 1_000
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "", Err = "", LatencySeconds = 0.5))
    }
    h.vm.startTest()
    runCurrent()
    assertEquals(1, h.api.pingRequests.size)

    h.vm.select("b")
    runCurrent()
    assertFalse(h.vm.ui.value.testing)
    assertEquals("b", h.vm.ui.value.selectedId)
    assertNull(h.vm.ui.value.result)
    advanceTimeBy(2_000)
    runCurrent()
    assertNull(h.vm.ui.value.result)
    assertEquals(1, h.api.pingRequests.size)

    h.api.pingDelayMs = 0
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "", Err = "", LatencySeconds = 0.01))
    }
    h.vm.startTest()
    runCurrent()
    assertEquals("beta", h.vm.ui.value.result!!.host)
    assertEquals("10.0 ms", h.vm.ui.value.result!!.latencyText)
    assertEquals(2, h.api.pingRequests.size)
  }

  @Test
  fun duplicateStartWhileTestingIgnored() = runTest {
    val h = create()
    h.api.pingDelayMs = 2_000
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "", Err = "", LatencySeconds = 0.02))
    }
    h.vm.startTest()
    h.vm.startTest()
    h.vm.startTest()
    runCurrent()
    assertEquals(1, h.api.pingRequests.size)
    assertTrue(h.vm.ui.value.testing)
    advanceTimeBy(2_000)
    runCurrent()
    assertFalse(h.vm.ui.value.testing)
    assertEquals("20.0 ms", h.vm.ui.value.result!!.latencyText)
  }

  @Test
  fun cancelTestResetsAndAllowsRetry() = runTest {
    val h = create()
    h.api.pingDelayMs = 2_000
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "", Err = "", LatencySeconds = 0.03))
    }
    h.vm.startTest()
    runCurrent()
    h.vm.cancelTest()
    assertFalse(h.vm.ui.value.testing)
    advanceTimeBy(5_000)
    runCurrent()
    assertNull(h.vm.ui.value.result)
    assertEquals(1, h.api.pingRequests.size)

    h.api.pingDelayMs = 0
    h.vm.startTest()
    runCurrent()
    assertEquals("30.0 ms", h.vm.ui.value.result!!.latencyText)
  }

  @Test
  fun onLeaveCancelsInFlightTest() = runTest {
    val h = create()
    h.api.pingDelayMs = 2_000
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "", Err = "", LatencySeconds = 0.03))
    }
    h.vm.startTest()
    runCurrent()
    h.vm.onLeave()
    assertFalse(h.vm.ui.value.testing)
    advanceTimeBy(5_000)
    runCurrent()
    assertNull(h.vm.ui.value.result)
  }

  @Test
  fun statusFailureStillReportsLatencyWithPendingPath() = runTest {
    val h = create(status = Result.failure(RuntimeException("status boom")))
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "", Err = "", LatencySeconds = 0.05))
    }
    h.vm.startTest()
    runCurrent()
    val result = h.vm.ui.value.result
    assertNotNull(result)
    assertEquals("50.0 ms", result!!.latencyText)
    assertEquals(PathUi.Pending, result.path)
    assertNull(h.vm.ui.value.error)
  }

  @Test
  fun invalidLatencyShowsUnknownWithoutCrash() = runTest {
    val h = create()
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "", Err = "", LatencySeconds = -1.0))
    }
    h.vm.startTest()
    runCurrent()
    val result = h.vm.ui.value.result
    assertNotNull(result)
    assertEquals("未知", result!!.latencyText)
    assertNull(h.vm.ui.value.error)
  }

  @Test
  fun selectionChangeClearsPreviousResultAndUnknownSelectionIgnored() = runTest {
    val h = create()
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "", Err = "", LatencySeconds = 0.01))
    }
    h.vm.startTest()
    runCurrent()
    assertNotNull(h.vm.ui.value.result)

    h.vm.select("a")
    assertNotNull(h.vm.ui.value.result)

    h.vm.select("b")
    assertNull(h.vm.ui.value.result)
    assertNull(h.vm.ui.value.error)

    h.vm.select("no-such-id")
    assertEquals("b", h.vm.ui.value.selectedId)
  }

  @Test
  fun emptyCandidatesCannotStart() = runTest {
    val noIp = NodeFixtures.node(id = "noip", computedName = "no-ip")
    val h = create(peers = listOf(noIp))
    assertTrue(h.vm.ui.value.candidates.isEmpty())
    assertNull(h.vm.ui.value.selectedId)
    h.vm.startTest()
    runCurrent()
    assertTrue(h.api.pingRequests.isEmpty())
    assertFalse(h.vm.ui.value.testing)
  }

  @Test
  fun netmapRemovingSelectedNodeCancelsInFlightTest() = runTest {
    val h = create()
    h.api.pingDelayMs = 1_000
    h.api.pingResult = {
      Result.success(IpnState.PingResult(IP = "", Err = "", LatencySeconds = 0.02))
    }
    h.vm.startTest()
    runCurrent()

    h.source.netmap.value = NodeFixtures.netmap(selfNode, listOf(beta))
    runCurrent()
    assertEquals("b", h.vm.ui.value.selectedId)
    assertFalse(h.vm.ui.value.testing)
    assertNull(h.vm.ui.value.result)
    advanceTimeBy(5_000)
    runCurrent()
    assertNull(h.vm.ui.value.result)
  }

  @Test
  fun noPollingOverTime() = runTest {
    val h = create()
    advanceTimeBy(60_000)
    runCurrent()
    assertEquals(0, h.source.refreshCalls)
    assertEquals(0, h.api.pingRequests.size)
    assertFalse(h.vm.ui.value.testing)
  }
}
