// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.prefs

import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.data.AppPrefsPort
import com.tailscale.ipn.tszh.testutil.FakeLocalApi
import com.tailscale.ipn.tszh.testutil.FakeStateSource
import com.tailscale.ipn.ui.model.Ipn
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
class PrefsViewModelTest {
  private class FakeAppPrefs(
      var autoConnectValue: Boolean = false,
      var failSet: Boolean = false,
      var throwOnGet: Boolean = false,
  ) : AppPrefsPort {
    var setCalls = 0
    var lastSet: Boolean? = null

    override fun getAutoConnect(): Boolean {
      if (throwOnGet) throw RuntimeException("get boom")
      return autoConnectValue
    }

    override fun setAutoConnect(value: Boolean): Boolean {
      setCalls++
      lastSet = value
      if (failSet) return false
      autoConnectValue = value
      return true
    }
  }

  private class FakeAlwaysOnGateway(
      var openResult: Boolean = true,
  ) : AlwaysOnVpnGateway {
    var openCalls = 0

    override fun openSettings(): Boolean {
      openCalls++
      return openResult
    }
  }

  private class FakeAutoStartGateway(
      var openResult: AutoStartOpenResult = AutoStartOpenResult.OPENED,
  ) : AutoStartGateway {
    var openCalls = 0

    override fun openSettings(): AutoStartOpenResult {
      openCalls++
      return openResult
    }
  }

  private class Harness(
      val source: FakeStateSource,
      val api: FakeLocalApi,
      val appPrefs: FakeAppPrefs,
      val gateway: FakeAlwaysOnGateway,
      val autoStart: FakeAutoStartGateway,
      val vm: PrefsViewModel,
  )

  private fun TestScope.create(
      prefs: Ipn.Prefs? = Ipn.Prefs(),
      appPrefs: FakeAppPrefs = FakeAppPrefs(),
      gateway: FakeAlwaysOnGateway = FakeAlwaysOnGateway(),
      autoStart: FakeAutoStartGateway = FakeAutoStartGateway(),
  ): Harness {
    val source = FakeStateSource(Ipn.State.Running)
    source.prefs.value = prefs
    val api = FakeLocalApi()
    val vm = PrefsViewModel(source, api, appPrefs, gateway, autoStart, backgroundScope)
    runCurrent()
    return Harness(source, api, appPrefs, gateway, autoStart, vm)
  }

  @Test
  fun initStateFromBusPrefsAppPrefs() = runTest {
    val h =
        create(
            prefs = Ipn.Prefs(CorpDNS = true, ExitNodeAllowLANAccess = true),
            appPrefs = FakeAppPrefs(autoConnectValue = true),
        )
    val ui = h.vm.ui.value
    assertTrue(ui.prefsLoaded)
    assertTrue(ui.dns)
    assertTrue(ui.lan)
    assertTrue(ui.autoConnect)
    assertFalse(ui.dnsBusy)
    assertFalse(ui.lanBusy)
  }

  @Test
  fun dnsToggleSuccessSendsEditPrefsAndShowsNoticeThenBusUpdatesSwitch() = runTest {
    val h = create(prefs = Ipn.Prefs(CorpDNS = false))
    h.vm.setDns(true)
    assertTrue(h.vm.ui.value.dnsBusy)
    runCurrent()
    assertEquals(1, h.api.editPrefsRequests.size)
    assertEquals(true, h.api.editPrefsRequests[0].CorpDNS)
    assertEquals(true, h.api.editPrefsRequests[0].CorpDNSSet)
    assertFalse(h.vm.ui.value.dnsBusy)
    assertEquals("DNS 走 Tailscale：已开启", h.vm.ui.value.notice)
    assertNull(h.vm.ui.value.error)

    h.source.prefs.value = Ipn.Prefs(CorpDNS = true)
    runCurrent()
    assertTrue(h.vm.ui.value.dns)

    h.vm.setDns(false)
    runCurrent()
    assertEquals(2, h.api.editPrefsRequests.size)
    assertEquals(false, h.api.editPrefsRequests[1].CorpDNS)
    assertEquals("DNS 走 Tailscale：已关闭", h.vm.ui.value.notice)
  }

  @Test
  fun dnsFailureShowsErrorAndKeepsActualState() = runTest {
    val h = create(prefs = Ipn.Prefs(CorpDNS = false))
    h.api.editPrefsResult = { Result.failure(RuntimeException("boom")) }
    h.vm.setDns(true)
    runCurrent()
    assertFalse(h.vm.ui.value.dnsBusy)
    assertEquals("设置失败：boom", h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)
    assertFalse(h.vm.ui.value.dns)
  }

  @Test
  fun dnsBusyIgnoresRepeatedToggles() = runTest {
    val h = create(prefs = Ipn.Prefs(CorpDNS = false))
    h.api.editPrefsDelayMs = 1_000
    h.vm.setDns(true)
    h.vm.setDns(true)
    h.vm.setDns(false)
    runCurrent()
    assertEquals(1, h.api.editPrefsRequests.size)
    assertTrue(h.vm.ui.value.dnsBusy)
    advanceTimeBy(1_000)
    runCurrent()
    assertFalse(h.vm.ui.value.dnsBusy)
    assertEquals("DNS 走 Tailscale：已开启", h.vm.ui.value.notice)
  }

  @Test
  fun noopWhenRequestedValueEqualsCurrent() = runTest {
    val h = create(prefs = Ipn.Prefs(CorpDNS = true))
    h.vm.setDns(true)
    runCurrent()
    assertTrue(h.api.editPrefsRequests.isEmpty())
  }

  @Test
  fun lanToggleSuccessAndFailure() = runTest {
    val h = create(prefs = Ipn.Prefs(ExitNodeAllowLANAccess = false))
    h.vm.setLan(true)
    assertTrue(h.vm.ui.value.lanBusy)
    runCurrent()
    assertEquals(1, h.api.editPrefsRequests.size)
    assertEquals(true, h.api.editPrefsRequests[0].ExitNodeAllowLANAccess)
    assertEquals(true, h.api.editPrefsRequests[0].ExitNodeAllowLANAccessSet)
    assertEquals("允许访问本地网络：已开启", h.vm.ui.value.notice)
    assertFalse(h.vm.ui.value.lanBusy)

    // 真实环境由 bus prefs 流更新开关状态
    h.source.prefs.value = Ipn.Prefs(ExitNodeAllowLANAccess = true)
    runCurrent()
    assertTrue(h.vm.ui.value.lan)

    h.api.editPrefsResult = { Result.failure(RuntimeException("lan boom")) }
    h.vm.setLan(false)
    runCurrent()
    assertEquals("设置失败：lan boom", h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)
    assertFalse(h.vm.ui.value.lanBusy)
  }

  @Test
  fun prefsNullDisablesTogglesWithoutCalls() = runTest {
    val h = create(prefs = null)
    assertFalse(h.vm.ui.value.prefsLoaded)
    h.vm.setDns(true)
    h.vm.setLan(true)
    runCurrent()
    assertTrue(h.api.editPrefsRequests.isEmpty())
    assertNull(h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)
  }

  @Test
  fun openAlwaysOnSettingsReportsFailure() = runTest {
    val gateway = FakeAlwaysOnGateway(openResult = true)
    val h = create(gateway = gateway)
    h.vm.openAlwaysOnSettings()
    assertEquals(1, gateway.openCalls)
    assertNull(h.vm.ui.value.error)

    gateway.openResult = false
    h.vm.openAlwaysOnSettings()
    assertEquals(2, gateway.openCalls)
    assertEquals("无法打开 VPN 设置", h.vm.ui.value.error)

    gateway.openResult = true
    h.vm.openAlwaysOnSettings()
    assertNull(h.vm.ui.value.error)
  }

  @Test
  fun autoConnectTogglePersistsAndNotifies() = runTest {
    val appPrefs = FakeAppPrefs(autoConnectValue = false)
    val h = create(appPrefs = appPrefs)
    h.vm.setAutoConnect(true)
    assertEquals(1, appPrefs.setCalls)
    assertEquals(true, appPrefs.autoConnectValue)
    assertTrue(h.vm.ui.value.autoConnect)
    assertEquals("启动自动连接已开启", h.vm.ui.value.notice)
    assertNull(h.vm.ui.value.error)

    h.vm.setAutoConnect(false)
    assertFalse(appPrefs.autoConnectValue)
    assertFalse(h.vm.ui.value.autoConnect)
    assertEquals("启动自动连接已关闭", h.vm.ui.value.notice)
  }

  @Test
  fun autoConnectWriteFailureRevertsAndShowsError() = runTest {
    val appPrefs = FakeAppPrefs(autoConnectValue = false, failSet = true)
    val h = create(appPrefs = appPrefs)
    h.vm.setAutoConnect(true)
    assertFalse(h.vm.ui.value.autoConnect)
    assertEquals("保存设置失败，请重试", h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)
  }

  @Test
  fun openAutoStartSettingsReportsResult() = runTest {
    val autoStart = FakeAutoStartGateway(openResult = AutoStartOpenResult.OPENED)
    val h = create(autoStart = autoStart)
    h.vm.openAutoStartSettings()
    assertEquals(1, autoStart.openCalls)
    assertNull(h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)

    autoStart.openResult = AutoStartOpenResult.OPENED_APP_DETAILS
    h.vm.openAutoStartSettings()
    assertEquals(2, autoStart.openCalls)
    assertNull(h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)

    autoStart.openResult = AutoStartOpenResult.FAILED
    h.vm.openAutoStartSettings()
    assertEquals(3, autoStart.openCalls)
    assertEquals(TszhStrings.AUTO_START_SETTINGS_FAILED, h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)

    autoStart.openResult = AutoStartOpenResult.OPENED
    h.vm.openAutoStartSettings()
    assertEquals(4, autoStart.openCalls)
    assertNull(h.vm.ui.value.error)
  }

  @Test
  fun autoConnectReadFailureDefaultsFalse() = runTest {
    val appPrefs = FakeAppPrefs(throwOnGet = true)
    val h = create(appPrefs = appPrefs)
    assertFalse(h.vm.ui.value.autoConnect)
  }

  @Test
  fun clearMessagesRemovesBoth() = runTest {
    val h = create(prefs = Ipn.Prefs(CorpDNS = false))
    h.api.editPrefsResult = { Result.failure(RuntimeException("x")) }
    h.vm.setDns(true)
    runCurrent()
    assertTrue(h.vm.ui.value.error != null)
    h.vm.clearMessages()
    assertNull(h.vm.ui.value.error)
    assertNull(h.vm.ui.value.notice)
  }

  @Test
  fun noPollingOverTime() = runTest {
    val h = create(prefs = Ipn.Prefs(CorpDNS = false))
    advanceTimeBy(60_000)
    runCurrent()
    assertTrue(h.api.calls.isEmpty())
  }
}
