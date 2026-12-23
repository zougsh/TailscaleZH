// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.connect

import com.tailscale.ipn.tszh.core.BackendUiState
import com.tailscale.ipn.tszh.testutil.FakeStateSource
import com.tailscale.ipn.tszh.testutil.FakeVpnPort
import com.tailscale.ipn.ui.model.Ipn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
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
class ConnectCoordinatorTest {
  private class Harness(
      val source: FakeStateSource,
      val vpn: FakeVpnPort,
      val coordinator: ConnectCoordinator,
      val events: MutableList<ConnectEvent>,
  )

  private fun TestScope.create(
      initial: Ipn.State = Ipn.State.Stopped,
      prepared: Boolean = false,
      autoConnect: Boolean = false,
      active: Boolean = prepared,
  ): Harness {
    val source = FakeStateSource(initial)
    val vpn = FakeVpnPort(prepared = prepared, active = active)
    val coordinator = ConnectCoordinator(source, vpn, { autoConnect }, backgroundScope)
    val events = mutableListOf<ConnectEvent>()
    backgroundScope.launch { coordinator.events.collect { events += it } }
    runCurrent()
    return Harness(source, vpn, coordinator, events)
  }

  @Test
  fun connectWithoutPermission_requestsPermissionOnly() = runTest {
    val h = create(Ipn.State.Stopped, prepared = false)
    h.coordinator.onConnectClicked()
    runCurrent()
    assertTrue(h.coordinator.ui.value.pendingPermission)
    assertTrue(h.coordinator.ui.value.busy)
    assertEquals(1, h.vpn.isPreparedCalls)
    assertEquals(0, h.vpn.startCalls)
  }

  @Test
  fun permissionGranted_startsVpnAndWaitsForState() = runTest {
    val h = create(Ipn.State.Stopped, prepared = false)
    h.coordinator.onConnectClicked()
    runCurrent()
    h.coordinator.onPermissionResult(true)
    runCurrent()
    assertFalse(h.coordinator.ui.value.pendingPermission)
    assertEquals(1, h.vpn.startCalls)
    assertTrue(h.coordinator.ui.value.busy)

    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertFalse(h.coordinator.ui.value.busy)
    assertNull(h.coordinator.ui.value.error)
    assertTrue(h.coordinator.ui.value.connected)
  }

  @Test
  fun loginToRunningWithoutPermission_requestsPermissionThenStartsVpn() = runTest {
    // 注册（浏览器/接入码）成功后后端从 NeedsLogin 直接进入 Running，此时未授权/未启动 VpnService
    val h = create(Ipn.State.NeedsLogin, prepared = false)
    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertTrue(h.coordinator.ui.value.pendingPermission)
    assertEquals(0, h.vpn.startCalls)

    h.coordinator.onPermissionResult(true)
    runCurrent()
    assertFalse(h.coordinator.ui.value.pendingPermission)
    assertEquals(1, h.vpn.startCalls)
    assertFalse(h.coordinator.ui.value.busy)
    assertNull(h.coordinator.ui.value.error)
  }

  @Test
  fun loginToRunningPrepared_startsVpnImmediately() = runTest {
    val h = create(Ipn.State.NeedsLogin, prepared = true, active = false)
    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertFalse(h.coordinator.ui.value.pendingPermission)
    assertEquals(1, h.vpn.startCalls)
    assertTrue(h.coordinator.ui.value.connected)
  }

  @Test
  fun loginToRunning_startsVpnOnlyOnceAcrossRepeatedStates() = runTest {
    val h = create(Ipn.State.NeedsLogin, prepared = true, active = false)
    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertEquals(1, h.vpn.startCalls)
    // 同一 Running 状态重复到达不重复 startVpn
    h.source.state.value = Ipn.State.Starting
    runCurrent()
    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertEquals(1, h.vpn.startCalls)
  }

  @Test
  fun permissionDenied_reportsErrorWithoutStartingVpn() = runTest {
    val h = create(Ipn.State.Stopped, prepared = false)
    h.coordinator.onConnectClicked()
    runCurrent()
    h.coordinator.onPermissionResult(false)
    runCurrent()
    assertFalse(h.coordinator.ui.value.pendingPermission)
    assertFalse(h.coordinator.ui.value.busy)
    assertEquals("需要授予 VPN 权限才能连接", h.coordinator.ui.value.error)
    assertEquals(0, h.vpn.startCalls)
  }

  @Test
  fun permissionResultWithoutPending_isIgnored() = runTest {
    val h = create(Ipn.State.Stopped, prepared = false)
    h.coordinator.onPermissionResult(true)
    runCurrent()
    assertEquals(0, h.vpn.startCalls)
    assertFalse(h.coordinator.ui.value.busy)
  }

  @Test
  fun prepared_clickStartsVpnDirectly() = runTest {
    val h = create(Ipn.State.Stopped, prepared = true)
    h.coordinator.onConnectClicked()
    runCurrent()
    assertEquals(1, h.vpn.startCalls)
    assertFalse(h.coordinator.ui.value.pendingPermission)
    assertTrue(h.coordinator.ui.value.busy)
    assertEquals("正在连接…", h.coordinator.ui.value.buttonLabel())
  }

  @Test
  fun clickWhileRunning_stopsVpnAndWaitsStopped() = runTest {
    val h = create(Ipn.State.Running, prepared = true)
    h.coordinator.onConnectClicked()
    runCurrent()
    assertEquals(1, h.vpn.stopCalls)
    assertEquals(0, h.vpn.startCalls)
    assertTrue(h.coordinator.ui.value.busy)
    assertEquals("正在断开…", h.coordinator.ui.value.buttonLabel())

    h.source.state.value = Ipn.State.Stopped
    runCurrent()
    assertFalse(h.coordinator.ui.value.busy)
    assertNull(h.coordinator.ui.value.error)
  }

  @Test
  fun needsLoginOrMachineAuth_clickOpensRegisterWithoutVpnCalls() = runTest {
    for (state in listOf(Ipn.State.NeedsLogin, Ipn.State.NeedsMachineAuth)) {
      val h = create(state, prepared = true)
      h.coordinator.onConnectClicked()
      runCurrent()
      assertEquals("state=$state", listOf(ConnectEvent.OpenRegister), h.events)
      assertEquals(0, h.vpn.startCalls)
      assertEquals(0, h.vpn.stopCalls)
      assertFalse(h.coordinator.ui.value.busy)
    }
  }

  @Test
  fun repeatedClicksWhileBusy_areIgnored() = runTest {
    val h = create(Ipn.State.Stopped, prepared = true)
    h.coordinator.onConnectClicked()
    runCurrent()
    h.coordinator.onConnectClicked()
    h.coordinator.onConnectClicked()
    h.coordinator.onConnectClicked()
    runCurrent()
    assertEquals(1, h.vpn.startCalls)
  }

  @Test
  fun runningStateResetsBusyAndUpdatesButton() = runTest {
    val h = create(Ipn.State.Stopped, prepared = true)
    h.coordinator.onConnectClicked()
    runCurrent()
    h.source.state.value = Ipn.State.Running
    runCurrent()
    val ui = h.coordinator.ui.value
    assertFalse(ui.busy)
    assertEquals("断开", ui.buttonLabel())
    assertTrue(ui.buttonEnabled)
    assertTrue(ui.connected)
  }

  @Test
  fun connectTimeoutAfter10s_clearsBusyAndReportsErrorNoRetry() = runTest {
    val h = create(Ipn.State.Stopped, prepared = true)
    h.coordinator.onConnectClicked()
    runCurrent()
    advanceTimeBy(9_999)
    runCurrent()
    assertTrue(h.coordinator.ui.value.busy)
    assertNull(h.coordinator.ui.value.error)

    advanceTimeBy(1)
    runCurrent()
    assertFalse(h.coordinator.ui.value.busy)
    assertEquals("连接超时，请检查状态后重试", h.coordinator.ui.value.error)
    assertEquals(1, h.vpn.startCalls)
    advanceTimeBy(30_000)
    runCurrent()
    assertEquals(1, h.vpn.startCalls)
  }

  @Test
  fun timeoutIsCancelledWhenStateArrives() = runTest {
    val h = create(Ipn.State.Stopped, prepared = true)
    h.coordinator.onConnectClicked()
    runCurrent()
    advanceTimeBy(5_000)
    runCurrent()
    h.source.state.value = Ipn.State.Running
    runCurrent()
    advanceTimeBy(20_000)
    runCurrent()
    assertNull(h.coordinator.ui.value.error)
    assertFalse(h.coordinator.ui.value.busy)
  }

  @Test
  fun disconnectTimeoutAfter10s_reportsErrorNoRetry() = runTest {
    val h = create(Ipn.State.Running, prepared = true)
    h.coordinator.onConnectClicked()
    runCurrent()
    advanceTimeBy(10_000)
    runCurrent()
    assertFalse(h.coordinator.ui.value.busy)
    assertEquals("断开超时，请检查状态后重试", h.coordinator.ui.value.error)
    assertEquals(1, h.vpn.stopCalls)
  }

  @Test
  fun startVpnThrows_reportsErrorAndDoesNotRetry() = runTest {
    val source = FakeStateSource(Ipn.State.Stopped)
    val vpn = FakeVpnPort(prepared = true, throwOnStart = RuntimeException("boom"))
    val coordinator = ConnectCoordinator(source, vpn, { false }, backgroundScope)
    runCurrent()
    coordinator.onConnectClicked()
    runCurrent()
    assertFalse(coordinator.ui.value.busy)
    assertTrue(coordinator.ui.value.error!!.contains("连接失败"))
    assertEquals(1, vpn.startCalls)
    advanceTimeBy(30_000)
    runCurrent()
    assertEquals(1, vpn.startCalls)
  }

  @Test
  fun permissionGrantedAfterStateBecameNeedsLogin_doesNotStartVpn() = runTest {
    val h = create(Ipn.State.Stopped, prepared = false)
    h.coordinator.onConnectClicked()
    runCurrent()
    h.source.state.value = Ipn.State.NeedsLogin
    runCurrent()
    h.coordinator.onPermissionResult(true)
    runCurrent()
    assertEquals(0, h.vpn.startCalls)
    assertFalse(h.coordinator.ui.value.busy)
    assertEquals(listOf(ConnectEvent.OpenRegister), h.events)
  }

  @Test
  fun nonActionableStates_ignoreClicks() = runTest {
    for (state in
        listOf(
            Ipn.State.NoState,
            Ipn.State.Starting,
            Ipn.State.Stopping,
            Ipn.State.InUseOtherUser,
        )) {
      val h = create(state, prepared = true)
      assertFalse("state=$state", h.coordinator.ui.value.buttonEnabled)
      h.coordinator.onConnectClicked()
      runCurrent()
      assertEquals("state=$state", 0, h.vpn.startCalls)
      assertEquals("state=$state", 0, h.vpn.stopCalls)
      assertTrue("state=$state", h.events.isEmpty())
    }
  }

  @Test
  fun permissionGrantedFromNoState_isIgnoredAndDoesNotStartVpn() = runTest {
    val h = create(Ipn.State.NoState, prepared = false)
    h.coordinator.onConnectClicked()
    runCurrent()
    assertFalse(h.coordinator.ui.value.pendingPermission)
    assertFalse(h.coordinator.ui.value.busy)
    h.coordinator.onPermissionResult(true)
    runCurrent()
    assertEquals(0, h.vpn.startCalls)
    assertTrue(h.events.isEmpty())
  }

  @Test
  fun buttonEnabledMatrix() {
    val enabledStates =
        setOf(
            BackendUiState.Running,
            BackendUiState.Stopped,
            BackendUiState.NeedsLogin,
            BackendUiState.NeedsMachineAuth,
        )
    for (s in BackendUiState.values()) {
      val ui = ConnectUiState(backend = s, busy = false)
      assertEquals("state=$s", s in enabledStates, ui.buttonEnabled)
      assertFalse("state=$s busy", ui.copy(busy = true).buttonEnabled)
    }
  }

  @Test
  fun autoConnect_stopped_connectsOncePerProcess() = runTest {
    val h = create(Ipn.State.Stopped, prepared = true, autoConnect = true)
    h.coordinator.onAppForeground()
    runCurrent()
    assertEquals(1, h.vpn.startCalls)
    assertTrue(h.coordinator.ui.value.busy)

    // 再次前台（模拟旋转/重建）不重复触发
    h.coordinator.onAppForeground()
    runCurrent()
    assertEquals(1, h.vpn.startCalls)
  }

  @Test
  fun autoConnect_disabled_isNoopEvenAfterStateChanges() = runTest {
    val h = create(Ipn.State.Stopped, prepared = true, autoConnect = false)
    h.coordinator.onAppForeground()
    runCurrent()
    assertEquals(0, h.vpn.startCalls)
    h.source.state.value = Ipn.State.Stopped
    runCurrent()
    assertEquals(0, h.vpn.startCalls)
    assertTrue(h.events.isEmpty())
  }

  @Test
  fun autoConnect_waitsForInitialBusStateBeforeSettling() = runTest {
    val h = create(Ipn.State.NoState, prepared = true, autoConnect = true)
    h.coordinator.onAppForeground()
    runCurrent()
    assertEquals(0, h.vpn.startCalls)

    h.source.state.value = Ipn.State.Stopped
    runCurrent()
    assertEquals(1, h.vpn.startCalls)
  }

  @Test
  fun autoConnect_needsLogin_opensRegisterWithoutError() = runTest {
    val h = create(Ipn.State.NeedsLogin, prepared = true, autoConnect = true)
    h.coordinator.onAppForeground()
    runCurrent()
    assertEquals(0, h.vpn.startCalls)
    assertEquals(listOf(ConnectEvent.OpenRegister), h.events)
    assertNull(h.coordinator.ui.value.error)
  }

  @Test
  fun autoConnect_running_isNoop() = runTest {
    val h = create(Ipn.State.Running, prepared = true, autoConnect = true)
    h.coordinator.onAppForeground()
    runCurrent()
    assertEquals(0, h.vpn.startCalls)
    assertEquals(0, h.vpn.stopCalls)
    assertTrue(h.events.isEmpty())
  }

  @Test
  fun clearError_removesError() = runTest {
    val h = create(Ipn.State.Stopped, prepared = false)
    h.coordinator.onConnectClicked()
    runCurrent()
    h.coordinator.onPermissionResult(false)
    runCurrent()
    assertTrue(h.coordinator.ui.value.error != null)
    h.coordinator.clearError()
    assertNull(h.coordinator.ui.value.error)
  }

  @Test
  fun staleTimeoutErrorIsClearedWhenTerminalStateArrives() = runTest {
    val h = create(Ipn.State.Stopped, prepared = true)
    h.coordinator.onConnectClicked()
    runCurrent()
    advanceTimeBy(10_000)
    runCurrent()
    assertTrue(h.coordinator.ui.value.error != null)

    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertNull(h.coordinator.ui.value.error)
    assertTrue(h.coordinator.ui.value.connected)
  }

  @Test
  fun initialRunningButVpnInactive_requestsOrStartsVpn() = runTest {
    // Activity/ViewModel 重建时后端已 Running 但系统 VPN 尚未建立
    val h = create(Ipn.State.Running, prepared = true, active = false)
    runCurrent()
    assertEquals(1, h.vpn.startCalls)
  }

  @Test
  fun initialRunningButNotPrepared_requestsPermission() = runTest {
    val h = create(Ipn.State.Running, prepared = false, active = false)
    runCurrent()
    assertTrue(h.coordinator.ui.value.pendingPermission)
    assertEquals(0, h.vpn.startCalls)
  }

  @Test
  fun permissionDeniedWhileRunning_stopsBackendToAvoidFalseConnected() = runTest {
    val h = create(Ipn.State.NeedsLogin, prepared = false, active = false)
    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertTrue(h.coordinator.ui.value.pendingPermission)
    h.coordinator.onPermissionResult(false)
    runCurrent()
    assertFalse(h.coordinator.ui.value.pendingPermission)
    assertEquals("需要授予 VPN 权限才能连接", h.coordinator.ui.value.error)
    assertEquals(1, h.vpn.stopCalls)

    // 停止完成后回落到 Stopped，错误提示仍需保留，避免用户不知道为何回到已停止。
    h.source.state.value = Ipn.State.Stopped
    runCurrent()
    assertFalse(h.coordinator.ui.value.connected)
    assertEquals("需要授予 VPN 权限才能连接", h.coordinator.ui.value.error)
  }

  @Test
  fun startVpnFailureWhileRunning_keepsErrorAfterStopped() = runTest {
    val source = FakeStateSource(Ipn.State.Running)
    val vpn = FakeVpnPort(prepared = true, active = false, throwOnStart = RuntimeException("boom"))
    val coordinator = ConnectCoordinator(source, vpn, { false }, backgroundScope)
    runCurrent()
    assertEquals(1, vpn.startCalls)
    assertEquals(1, vpn.stopCalls)
    assertTrue(coordinator.ui.value.error!!.contains("连接失败"))

    source.state.value = Ipn.State.Stopped
    runCurrent()
    assertFalse(coordinator.ui.value.connected)
    assertTrue(coordinator.ui.value.error!!.contains("连接失败"))
  }

  @Test
  fun permissionGrantedWhileStopping_doesNotAutoConnect() = runTest {
    val h = create(Ipn.State.Stopped, prepared = false, active = false)
    h.coordinator.onConnectClicked()
    runCurrent()
    h.source.state.value = Ipn.State.Stopping
    runCurrent()
    h.coordinator.onPermissionResult(true)
    runCurrent()
    assertEquals(0, h.vpn.startCalls)
    assertFalse(h.coordinator.ui.value.busy)
  }

  // 连接落到未登录/待审批时不得停 VPN：stopVpn 会置 WantRunning=false，后端随即转到 Stopped，
  // 注册页会变成「已注册，需先退出登录」而无法直接用新接入码重新注册（1.2.6 审计回归）。
  @Test
  fun connectEndingInNeedsLogin_opensRegisterWithoutStoppingVpn() = runTest {
    val h = create(Ipn.State.Stopped, prepared = true)
    h.coordinator.onConnectClicked()
    runCurrent()
    assertEquals(1, h.vpn.startCalls)
    h.source.state.value = Ipn.State.NeedsLogin
    runCurrent()
    assertFalse(h.coordinator.ui.value.busy)
    assertEquals(0, h.vpn.stopCalls)
    assertEquals(listOf(ConnectEvent.OpenRegister), h.events)
    assertNull(h.coordinator.ui.value.error)
  }

  @Test
  fun connectEndingInNeedsMachineAuth_opensRegisterWithoutStoppingVpn() = runTest {
    val h = create(Ipn.State.Stopped, prepared = true)
    h.coordinator.onConnectClicked()
    runCurrent()
    h.source.state.value = Ipn.State.NeedsMachineAuth
    runCurrent()
    assertFalse(h.coordinator.ui.value.busy)
    assertEquals(0, h.vpn.stopCalls)
    assertEquals(listOf(ConnectEvent.OpenRegister), h.events)
  }
}
