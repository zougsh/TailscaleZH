// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.exit

import com.tailscale.ipn.tszh.testutil.NodeFixtures
import com.tailscale.ipn.ui.model.Ipn
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class ExitViewModelTest {
  private val selfNode =
      NodeFixtures.node(id = "self", computedName = "my-phone", ipv4 = "100.64.0.4")
  private val exitA =
      NodeFixtures.node(
          id = "a",
          computedName = "exit-a",
          ipv4 = "100.64.0.10",
          exitNode = true,
          online = true,
      )
  private val exitB =
      NodeFixtures.node(
          id = "b",
          computedName = "exit-b",
          ipv4 = "100.64.0.11",
          exitNode = true,
          online = true,
      )
  private val exitC =
      NodeFixtures.node(
          id = "c",
          computedName = "exit-c",
          ipv4 = "100.64.0.12",
          exitNode = true,
          online = false,
      )

  private class Harness(
      val source: com.tailscale.ipn.tszh.testutil.FakeStateSource,
      val api: com.tailscale.ipn.tszh.testutil.FakeLocalApi,
      val vm: ExitViewModel,
  )

  private fun kotlinx.coroutines.test.TestScope.create(
      activeId: String? = null,
      prefsNull: Boolean = false,
  ): Harness {
    val source =
        com.tailscale.ipn.tszh.testutil.FakeStateSource(
            com.tailscale.ipn.ui.model.Ipn.State.Running
        )
    source.netmap.value = NodeFixtures.netmap(selfNode, listOf(exitB, exitA, exitC))
    source.prefs.value = if (prefsNull) null else Ipn.Prefs(ExitNodeID = activeId)
    val api = com.tailscale.ipn.tszh.testutil.FakeLocalApi()
    val vm = ExitViewModel(source, api, backgroundScope)
    runCurrent()
    return Harness(source, api, vm)
  }

  @Test
  fun initialStateComesFromBus() = runTest {
    val h = create(activeId = "a")
    val ui = h.vm.ui.value
    assertEquals(listOf("a", "b", "c"), ui.items.map { it.id })
    assertNotNull(ui.current)
    assertEquals("a", ui.current!!.id)
    assertEquals("exit-a", ui.current!!.host)
    assertTrue(ui.prefsLoaded)
    assertTrue(ui.canApply)
    assertFalse(ui.items.first { it.id == "c" }.online)
  }

  @Test
  fun enableOnlineExitCallsEditPrefsOnce() = runTest {
    val h = create(activeId = null)
    h.vm.apply("b")
    assertTrue(h.vm.ui.value.applying)
    runCurrent()
    assertEquals(listOf("editPrefs"), h.api.calls)
    assertEquals(1, h.api.editPrefsRequests.size)
    assertEquals("b", h.api.editPrefsRequests[0].ExitNodeID)
    assertFalse(h.vm.ui.value.applying)
    assertEquals("已启用出口 exit-b", h.vm.ui.value.notice)
    assertNull(h.vm.ui.value.error)

    // 写成功后由 bus prefs 流刷新当前出口
    h.source.prefs.value = Ipn.Prefs(ExitNodeID = "b")
    runCurrent()
    assertEquals("b", h.vm.ui.value.current!!.id)
  }

  @Test
  fun closeCallsSetUseExitNodeFalseOnce() = runTest {
    val h = create(activeId = "a")
    h.vm.apply(null)
    runCurrent()
    assertEquals(listOf("setUseExitNode"), h.api.calls)
    assertEquals(listOf(false), h.api.setUseExitNodeRequests)
    assertEquals("已关闭出口节点", h.vm.ui.value.notice)
    assertNull(h.vm.ui.value.error)
    assertFalse(h.vm.ui.value.applying)
  }

  @Test
  fun applyEmptyStringMeansClose() = runTest {
    val h = create(activeId = "a")
    h.vm.apply("")
    runCurrent()
    assertEquals(listOf(false), h.api.setUseExitNodeRequests)
    assertEquals("已关闭出口节点", h.vm.ui.value.notice)
  }

  @Test
  fun offlineExitRejectedWithoutCall() = runTest {
    val h = create(activeId = null)
    h.vm.apply("c")
    runCurrent()
    assertTrue(h.api.calls.isEmpty())
    assertEquals(
        "出口 exit-c 当前离线，启用会断网。请选在线出口或关闭。",
        h.vm.ui.value.error,
    )
    assertNull(h.vm.ui.value.notice)
    assertFalse(h.vm.ui.value.applying)
  }

  @Test
  fun unknownIdRejectedWithoutCall() = runTest {
    val h = create(activeId = null)
    h.vm.apply("zzz")
    runCurrent()
    assertTrue(h.api.calls.isEmpty())
    assertEquals("出口已不存在或变更，请刷新后重试", h.vm.ui.value.error)
  }

  @Test
  fun selectingCurrentExitIsNoop() = runTest {
    val h = create(activeId = "a")
    h.vm.apply("a")
    runCurrent()
    assertTrue(h.api.calls.isEmpty())
    assertNull(h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)
    assertFalse(h.vm.ui.value.applying)
  }

  @Test
  fun repeatedApplyWhileApplyingIgnored() = runTest {
    val h = create(activeId = null)
    h.api.editPrefsDelayMs = 1_000
    h.vm.apply("b")
    h.vm.apply("b")
    h.vm.apply(null)
    runCurrent()
    assertTrue(h.vm.ui.value.applying)
    assertEquals(1, h.api.editPrefsRequests.size)
    assertTrue(h.api.setUseExitNodeRequests.isEmpty())
    advanceTimeBy(1_000)
    runCurrent()
    assertFalse(h.vm.ui.value.applying)
    assertEquals("已启用出口 exit-b", h.vm.ui.value.notice)
  }

  @Test
  fun failureReportsErrorAndDoesNotChangeCurrent() = runTest {
    val h = create(activeId = null)
    h.api.editPrefsResult = { Result.failure(RuntimeException("boom")) }
    h.vm.apply("b")
    runCurrent()
    assertEquals("切换出口失败：boom", h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)
    assertFalse(h.vm.ui.value.applying)
    assertNull(h.vm.ui.value.current)
    assertTrue(h.vm.ui.value.items.none { it.selected })
  }

  @Test
  fun prefsNullDisablesApplyAndGuardsCall() = runTest {
    val h = create(prefsNull = true)
    assertFalse(h.vm.ui.value.prefsLoaded)
    assertFalse(h.vm.ui.value.canApply)
    h.vm.apply("b")
    runCurrent()
    assertTrue(h.api.calls.isEmpty())
    assertEquals("状态尚未就绪，请稍后重试", h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)
  }

  @Test
  fun closeIsAllowedWhenCurrentExitOffline() = runTest {
    val h = create(activeId = "c")
    val current = h.vm.ui.value.current
    assertNotNull(current)
    assertFalse(current!!.online)
    h.vm.apply(null)
    runCurrent()
    assertEquals(listOf(false), h.api.setUseExitNodeRequests)
    assertEquals("已关闭出口节点", h.vm.ui.value.notice)
    assertNull(h.vm.ui.value.error)
  }

  @Test
  fun busPrefsChangeUpdatesCurrentAndSelection() = runTest {
    val h = create(activeId = null)
    assertNull(h.vm.ui.value.current)
    h.source.prefs.value = Ipn.Prefs(ExitNodeID = "b")
    runCurrent()
    assertEquals("b", h.vm.ui.value.current!!.id)
    assertTrue(h.vm.ui.value.items.first { it.id == "b" }.selected)
    assertTrue(h.vm.ui.value.items.filter { it.id != "b" }.none { it.selected })
  }

  @Test
  fun noPollingOverTime() = runTest {
    val h = create(activeId = "a")
    advanceTimeBy(60_000)
    runCurrent()
    assertTrue(h.api.calls.isEmpty())
    assertEquals("a", h.vm.ui.value.current!!.id)
  }

  @Test
  fun clearMessagesRemovesErrorAndNotice() = runTest {
    val h = create(activeId = null)
    h.vm.apply("c")
    assertNotNull(h.vm.ui.value.error)
    h.vm.clearMessages()
    assertNull(h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)
  }
}
