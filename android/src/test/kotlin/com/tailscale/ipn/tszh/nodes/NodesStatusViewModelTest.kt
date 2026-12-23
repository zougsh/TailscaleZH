// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.nodes

import com.tailscale.ipn.tszh.testutil.FakeStateSource
import com.tailscale.ipn.tszh.testutil.NodeFixtures
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NodesStatusViewModelTest {
  private val selfNode =
      NodeFixtures.node(
          id = "self",
          computedName = "my-phone",
          ipv4 = "100.64.0.4",
          os = "android",
      )
  private val peerNode =
      NodeFixtures.node(
          id = "p1",
          key = "key-p1",
          computedName = "peer-a",
          ipv4 = "100.64.0.5",
          os = "windows",
          online = true,
      )

  private fun TestScope.setup(
      refreshResult: Result<IpnState.Status> =
          Result.success(
              NodeFixtures.status(
                  peers = mapOf("key-p1" to IpnState.PeerStatus(CurAddr = "2.2.2.2:41641"))
              )
          )
  ): Pair<FakeStateSource, NodesStatusViewModel> {
    val source = FakeStateSource(Ipn.State.Running)
    source.netmap.value = NodeFixtures.netmap(selfNode, listOf(peerNode))
    source.refreshResult = refreshResult
    val vm = NodesStatusViewModel(source, backgroundScope)
    runCurrent()
    return source to vm
  }

  @Test
  fun rowsFromBusOnInitWithoutRefresh() = runTest {
    val (source, vm) = setup()
    val rows = vm.ui.value.rows
    assertEquals(2, rows.size)
    assertEquals("my-phone", rows[0].host)
    assertTrue(rows[0].online)
    assertEquals("peer-a", rows[1].host)
    assertEquals(0, source.refreshCalls)
  }

  @Test
  fun onEnterTriggersSingleRefreshAndAppliesStatus() = runTest {
    val (source, vm) = setup()
    vm.onEnter()
    assertTrue(vm.ui.value.loading)
    runCurrent()
    assertEquals(1, source.refreshCalls)
    assertFalse(vm.ui.value.loading)
    assertTrue(vm.ui.value.loaded)
    assertNull(vm.ui.value.error)
    assertEquals(ConnUi.Direct, vm.ui.value.rows[1].conn)
  }

  @Test
  fun refreshButtonRunsSecondRefresh() = runTest {
    val (source, vm) = setup()
    vm.onEnter()
    runCurrent()
    vm.refresh()
    runCurrent()
    assertEquals(2, source.refreshCalls)
  }

  @Test
  fun noPollingOccursOverTime() = runTest {
    val (source, vm) = setup()
    vm.onEnter()
    runCurrent()
    advanceTimeBy(60_000)
    runCurrent()
    assertEquals(1, source.refreshCalls)
  }

  @Test
  fun concurrentRefreshCallsAreCoalesced() = runTest {
    val (source, vm) = setup()
    vm.onEnter()
    vm.refresh()
    vm.refresh()
    runCurrent()
    assertEquals(1, source.refreshCalls)
  }

  @Test
  fun refreshFailureKeepsOldRowsAndShowsError() = runTest {
    val (source, vm) = setup()
    vm.onEnter()
    runCurrent()
    val rowsBefore = vm.ui.value.rows
    assertEquals(2, rowsBefore.size)

    source.refreshResult = Result.failure(RuntimeException("boom"))
    vm.onEnter()
    runCurrent()
    assertEquals(2, source.refreshCalls)
    assertEquals(rowsBefore, vm.ui.value.rows)
    assertTrue(vm.ui.value.error!!.startsWith("刷新失败"))
    assertTrue(vm.ui.value.error!!.contains("boom"))
    assertFalse(vm.ui.value.loading)
    assertTrue(vm.ui.value.loaded)

    source.refreshResult =
        Result.success(NodeFixtures.status(self = IpnState.PeerStatus(CurAddr = "1.1.1.1:1")))
    vm.refresh()
    runCurrent()
    assertNull(vm.ui.value.error)
    assertEquals(ConnUi.Direct, vm.ui.value.rows[0].conn)
  }

  @Test
  fun busUpdatesRemapRowsWithoutRefreshCall() = runTest {
    val (source, vm) = setup()
    vm.onEnter()
    runCurrent()
    source.prefs.value = Ipn.Prefs(ExitNodeID = "p1")
    runCurrent()
    assertTrue(vm.ui.value.rows.first { it.id == "p1" }.isExitActive)
    assertEquals(1, source.refreshCalls)

    source.state.value = Ipn.State.Stopped
    runCurrent()
    assertFalse(vm.ui.value.rows[0].online)
    assertEquals(1, source.refreshCalls)
  }

  @Test
  fun emptyNetmapShowsEmptyRowsButStillLoads() = runTest {
    val source = FakeStateSource(Ipn.State.Running)
    val vm = NodesStatusViewModel(source, backgroundScope)
    runCurrent()
    vm.onEnter()
    runCurrent()
    assertTrue(vm.ui.value.rows.isEmpty())
    assertTrue(vm.ui.value.loaded)
    assertNull(vm.ui.value.error)
    assertEquals(1, source.refreshCalls)
  }
}
