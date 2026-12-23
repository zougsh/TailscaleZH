// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.status

import com.tailscale.ipn.tszh.testutil.FakeLocalApi
import com.tailscale.ipn.tszh.testutil.FakeStateSource
import com.tailscale.ipn.tszh.testutil.NodeFixtures
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnLocal
import com.tailscale.ipn.ui.model.IpnState
import com.tailscale.ipn.ui.model.Tailcfg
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
class NetStatusViewModelTest {
  private val selfNode =
      NodeFixtures.node(
          id = "self",
          computedName = "my-phone",
          ipv4 = "100.64.0.4",
          ipv6 = "fd7a:115c:a1e0::4",
          os = "android",
      )
  private val sampleReport =
      NetcheckReport(
          udp = true,
          ipv4 = true,
          ipv6 = false,
          portMapping = "UPnP: 是",
          nearestDerp = "hkg",
          derp = listOf(DerpLatency(name = "hkg", latencyMs = 83.8, location = "Hong Kong")),
      )

  private class Harness(
      val source: FakeStateSource,
      val api: FakeLocalApi,
      val vm: NetStatusViewModel,
  )

  private fun TestScope.create(
      withNetmap: Boolean = true,
      kernel: String? = "1.107.261",
      status: Result<IpnState.Status> =
          Result.success(NodeFixtures.status(self = IpnState.PeerStatus(Relay = "hkg"))),
  ): Harness {
    val source = FakeStateSource(Ipn.State.Running)
    if (withNetmap) source.netmap.value = NodeFixtures.netmap(selfNode)
    source.kernelVersion.value = kernel
    source.refreshResult = status
    val api = FakeLocalApi()
    api.netcheckResult = Result.success(sampleReport)
    val vm = NetStatusViewModel(source, api, backgroundScope)
    runCurrent()
    return Harness(source, api, vm)
  }

  private fun profile(controlUrl: String?): IpnLocal.LoginProfile =
      IpnLocal.LoginProfile(
          ID = "p1",
          Name = "profile",
          Key = "key",
          UserProfile = Tailcfg.UserProfile(),
          LocalUserID = "u1",
          ControlURL = controlUrl,
      )

  @Test
  fun onEnterRunsProfileStatusAndNetcheckOnce() = runTest {
    val h = create()
    h.vm.onEnter()
    assertTrue(h.vm.ui.value.loading)
    runCurrent()
    assertEquals(1, h.source.profileCalls)
    assertEquals(1, h.source.refreshCalls)
    assertEquals(1, h.api.calls.count { it == "netcheck" })
    val ui = h.vm.ui.value
    assertFalse(ui.loading)
    assertTrue(ui.loaded)
    assertNull(ui.error)
    assertEquals(sampleReport, ui.report)
    assertEquals("my-phone", ui.hostName)
    assertEquals("100.64.0.4, fd7a:115c:a1e0::4", ui.tailscaleIps)
    assertEquals("1.107.261", ui.kernelVersion)
    assertEquals("hkg", ui.relay)
  }

  @Test
  fun noPollingOccursOverTime() = runTest {
    val h = create()
    h.vm.onEnter()
    runCurrent()
    advanceTimeBy(60_000)
    runCurrent()
    assertEquals(1, h.source.refreshCalls)
    assertEquals(1, h.api.calls.count { it == "netcheck" })
  }

  @Test
  fun concurrentLoadsAreCoalesced() = runTest {
    val h = create()
    h.api.netcheckDelayMs = 1_000
    h.vm.onEnter()
    h.vm.load()
    h.vm.load()
    runCurrent()
    advanceTimeBy(1_000)
    runCurrent()
    assertEquals(1, h.api.calls.count { it == "netcheck" })
    assertEquals(1, h.source.refreshCalls)
    assertEquals(1, h.source.profileCalls)
  }

  @Test
  fun failureThenRetrySuccessClearsError() = runTest {
    val h = create()
    h.api.netcheckResult = Result.failure(RuntimeException("boom"))
    h.vm.onEnter()
    runCurrent()
    val err = h.vm.ui.value.error
    assertNotNull(err)
    assertTrue(err!!.startsWith("体检失败"))
    assertTrue(err.contains("boom"))
    assertFalse(h.vm.ui.value.loading)
    assertTrue(h.vm.ui.value.loaded)
    assertNull(h.vm.ui.value.report)

    h.api.netcheckResult = Result.success(sampleReport)
    h.vm.load()
    runCurrent()
    assertNull(h.vm.ui.value.error)
    assertEquals(sampleReport, h.vm.ui.value.report)
  }

  @Test
  fun reportErrorFieldBecomesFailureMessage() = runTest {
    val h = create()
    h.api.netcheckResult = Result.success(NetcheckReport(error = "DERP 地图不可用"))
    h.vm.onEnter()
    runCurrent()
    assertEquals("体检失败：DERP 地图不可用", h.vm.ui.value.error)
    assertNull(h.vm.ui.value.report)
    assertFalse(h.vm.ui.value.loading)
    assertTrue(h.vm.ui.value.loaded)
  }

  @Test
  fun blankErrorFieldIsTreatedAsSuccessfulReport() = runTest {
    val h = create()
    h.api.netcheckResult = Result.success(NetcheckReport(error = "  "))
    h.vm.onEnter()
    runCurrent()
    assertNull(h.vm.ui.value.error)
    assertNotNull(h.vm.ui.value.report)
    assertFalse(h.vm.ui.value.loading)
  }

  @Test
  fun retryFailureKeepsPreviousReport() = runTest {
    val h = create()
    h.vm.onEnter()
    runCurrent()
    assertEquals(sampleReport, h.vm.ui.value.report)

    h.api.netcheckResult = Result.failure(RuntimeException("again"))
    h.vm.load()
    runCurrent()
    assertEquals(sampleReport, h.vm.ui.value.report)
    assertNotNull(h.vm.ui.value.error)
  }

  @Test
  fun leaveDiscardsStaleResultAndAllowsFreshLoad() = runTest {
    val h = create()
    h.api.netcheckDelayMs = 1_000
    h.vm.onEnter()
    runCurrent()
    h.vm.onLeave()
    assertFalse(h.vm.ui.value.loading)
    advanceTimeBy(2_000)
    runCurrent()
    assertNull(h.vm.ui.value.report)
    assertNull(h.vm.ui.value.error)

    h.api.netcheckDelayMs = 0
    h.vm.load()
    runCurrent()
    assertEquals(sampleReport, h.vm.ui.value.report)
  }

  @Test
  fun controlServerDisplayUsesValidatedProfileThenPrefsThenUnknown() = runTest {
    val h = create()
    assertEquals("未知（未核实）", h.vm.ui.value.controlServer)

    h.source.prefs.value = Ipn.Prefs(ControlURL = "https://prefs.example.com:13590")
    runCurrent()
    assertEquals("https://prefs.example.com:13590", h.vm.ui.value.controlServer)

    h.source.prefs.value = Ipn.Prefs(ControlURL = "http://bad.example.com")
    runCurrent()
    assertEquals("未知（未核实）", h.vm.ui.value.controlServer)

    h.source.profileResult = Result.success(profile("https://headscale.1taxchina.com:13590"))
    h.vm.load()
    runCurrent()
    assertEquals("https://headscale.1taxchina.com:13590", h.vm.ui.value.controlServer)

    h.source.profileResult = Result.success(profile("http://invalid-profile"))
    h.vm.load()
    runCurrent()
    assertEquals("未知（未核实）", h.vm.ui.value.controlServer)
  }

  @Test
  fun missingBaseInfoFallsBackToDashAndUnknown() = runTest {
    val h =
        create(withNetmap = false, kernel = null, status = Result.failure(RuntimeException("x")))
    h.vm.onEnter()
    runCurrent()
    val ui = h.vm.ui.value
    assertEquals("—", ui.hostName)
    assertEquals("—", ui.tailscaleIps)
    assertEquals("未知", ui.kernelVersion)
    assertEquals("—", ui.relay)
    assertEquals(sampleReport, ui.report)
    assertNull(ui.error)
  }

  @Test
  fun statusFailureDoesNotBlockNetcheck() = runTest {
    val h = create(status = Result.failure(RuntimeException("status boom")))
    h.vm.onEnter()
    runCurrent()
    assertEquals(sampleReport, h.vm.ui.value.report)
    assertEquals("—", h.vm.ui.value.relay)
    assertNull(h.vm.ui.value.error)
  }

  @Test
  fun prefsWithoutProfileShowsPrefsUrlAndProfileTakesPrecedence() = runTest {
    val h = create()
    h.source.prefs.value = Ipn.Prefs(ControlURL = "https://prefs.example.com")
    runCurrent()
    assertEquals("https://prefs.example.com", h.vm.ui.value.controlServer)

    h.source.profileResult = Result.success(profile("https://profile.example.com"))
    h.vm.load()
    runCurrent()
    assertEquals("https://profile.example.com", h.vm.ui.value.controlServer)
  }
}
