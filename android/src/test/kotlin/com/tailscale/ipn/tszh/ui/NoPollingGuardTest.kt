// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import com.tailscale.ipn.tszh.connect.ConnectCoordinator
import com.tailscale.ipn.tszh.testutil.FakeKeyValueStore
import com.tailscale.ipn.tszh.testutil.FakeStateSource
import com.tailscale.ipn.tszh.testutil.FakeUpdateInstaller
import com.tailscale.ipn.tszh.testutil.FakeUpdateSource
import com.tailscale.ipn.tszh.testutil.FakeVpnPort
import com.tailscale.ipn.tszh.update.UpdateUiState
import com.tailscale.ipn.tszh.update.UpdateViewModel
import com.tailscale.ipn.ui.model.Ipn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoPollingGuardTest {
  @Test
  fun connectCoordinatorDoesNotPollOverTime() = runTest {
    val source = FakeStateSource(Ipn.State.Stopped)
    val vpn = FakeVpnPort(prepared = true)
    val coordinator = ConnectCoordinator(source, vpn, { false }, backgroundScope)
    runCurrent()
    advanceTimeBy(60_000)
    runCurrent()
    assertEquals(0, vpn.startCalls)
    assertEquals(0, vpn.stopCalls)
    assertEquals(0, vpn.isPreparedCalls)
    assertEquals(0, source.refreshCalls)
    assertEquals(Ipn.State.Stopped, source.state.value)
  }

  @Test
  fun tabStateDoesNotChangeByItself() = runTest {
    val holder = TabStateHolder()
    advanceTimeBy(60_000)
    runCurrent()
    assertEquals(TabState(), holder.state.value)
  }

  @Test
  fun updateCheckIsForegroundTriggeredOnly() = runTest {
    val source = FakeUpdateSource()
    val store = FakeKeyValueStore()
    val apk =
        java.io.File(System.getProperty("java.io.tmpdir"), "tszh-nopoll-${System.nanoTime()}.apk")
    val vm =
        UpdateViewModel(
            source,
            FakeUpdateInstaller(),
            store,
            apk,
            backgroundScope,
            clock = { 100L * 24 * 60 * 60 * 1000 },
        )
    // 不回前台：推进再久也不联网。
    advanceTimeBy(24 * 60 * 60_000L)
    runCurrent()
    assertEquals(0, source.fetchCalls)
    assertEquals(0, source.downloadCalls)
    // 回前台查一次之后，时间继续走也不再自动联网。
    vm.onAppForeground()
    runCurrent()
    assertEquals(1, source.fetchCalls)
    advanceTimeBy(24 * 60 * 60_000L)
    runCurrent()
    assertEquals(1, source.fetchCalls)
    assertEquals(UpdateUiState.UpToDate, vm.ui.value)
  }
}
