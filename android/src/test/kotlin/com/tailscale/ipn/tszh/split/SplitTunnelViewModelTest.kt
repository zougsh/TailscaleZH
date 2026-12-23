// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.split

import com.tailscale.ipn.tszh.testutil.FakeStateSource
import com.tailscale.ipn.tszh.testutil.FakeVpnPort
import com.tailscale.ipn.ui.model.Ipn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SplitTunnelViewModelTest {
  private class FakeSplitGateway(
      var config: SplitTunnelConfig =
          SplitTunnelConfig(
              allowSelected = false,
              selected = emptySet(),
              builtInDisallowed = setOf("com.builtin.drop"),
              mdmLocked = false,
          ),
      var throwOnSave: Boolean = false,
      var throwOnRestart: Boolean = false,
      var restartResult: Boolean = true,
  ) : SplitTunnelGateway {
    val saves = mutableListOf<Pair<Boolean, Set<String>>>()
    var restartCalls = 0

    override fun read(): SplitTunnelConfig = config

    override fun save(allowSelected: Boolean, selected: Set<String>) {
      if (throwOnSave) throw RuntimeException("save boom")
      saves += allowSelected to selected
      config = config.copy(allowSelected = allowSelected, selected = selected)
    }

    override fun restartVpn(): Boolean {
      restartCalls++
      if (throwOnRestart) throw RuntimeException("restart boom")
      return restartResult
    }
  }

  private class FakeAppsSource(
      var apps: List<InstalledAppItem> =
          listOf(
              InstalledAppItem("WeChat", "com.tencent.mm"),
              InstalledAppItem("Chrome", "com.android.chrome"),
              InstalledAppItem("Bilibili", "tv.danmaku.bili"),
          ),
      var fail: Boolean = false,
  ) : InstalledAppsSource {
    var loadCalls = 0

    override suspend fun load(): List<InstalledAppItem> {
      loadCalls++
      if (fail) throw RuntimeException("load boom")
      return apps
    }
  }

  private class Harness(
      val source: FakeStateSource,
      val vpn: FakeVpnPort,
      val gateway: FakeSplitGateway,
      val appsSource: FakeAppsSource,
      val vm: SplitTunnelViewModel,
  )

  private fun TestScope.create(
      state: Ipn.State = Ipn.State.Running,
      prepared: Boolean = true,
      active: Boolean = true,
      config: SplitTunnelConfig =
          SplitTunnelConfig(false, emptySet(), setOf("com.builtin.drop"), false),
      appsSource: FakeAppsSource = FakeAppsSource(),
  ): Harness {
    val source = FakeStateSource(state)
    val fakeVpn = FakeVpnPort(prepared = prepared, active = active)
    val gateway = FakeSplitGateway(config)
    val vm = SplitTunnelViewModel(source, fakeVpn, gateway, appsSource, backgroundScope)
    return Harness(source, fakeVpn, gateway, appsSource, vm)
  }

  @Test
  fun initReadsConfigAndDropsBuiltInFromUserSelection() = runTest {
    val config =
        SplitTunnelConfig(
            allowSelected = false,
            selected = setOf("com.tencent.mm", "com.builtin.drop"),
            builtInDisallowed = setOf("com.builtin.drop"),
            mdmLocked = false,
        )
    val h = create(config = config)
    val ui = h.vm.ui.value
    assertEquals(setOf("com.tencent.mm"), ui.selected)
    assertEquals(setOf("com.builtin.drop"), ui.builtInDisallowed)
    assertEquals(setOf("com.tencent.mm"), ui.savedSelected)
    assertEquals(listOf(false to setOf("com.tencent.mm")), h.gateway.saves)
    assertFalse(ui.dirty)
    assertEquals("排除 1 个应用", ui.summary)
    assertFalse(ui.mdmLocked)
    assertTrue(ui.loadingApps)
  }

  @Test
  fun mdmLockedSummaryAndIgnoresEdits() = runTest {
    val config =
        SplitTunnelConfig(
            allowSelected = false,
            selected = setOf("com.tencent.mm"),
            builtInDisallowed = emptySet(),
            mdmLocked = true,
        )
    val h = create(config = config)
    assertEquals("由管理员策略锁定", h.vm.ui.value.summary)
    assertFalse(h.vm.ui.value.canApply)

    h.vm.setSelected("com.android.chrome", true)
    h.vm.requestModeSwitch(true)
    runCurrent()

    assertTrue(h.gateway.saves.isEmpty())
    assertEquals(setOf("com.tencent.mm"), h.vm.ui.value.selected)
    assertFalse(h.vm.ui.value.allowSelected)
    assertFalse(h.vm.ui.value.showModeConfirm)
    assertTrue(h.vm.applyChanges())
    assertTrue(h.gateway.saves.isEmpty())
    assertEquals(0, h.gateway.restartCalls)
  }

  @Test
  fun ensureAppsLoadedLoadsOnlyOnce() = runTest {
    val h = create()
    h.vm.ensureAppsLoaded()
    h.vm.ensureAppsLoaded()
    runCurrent()
    assertEquals(1, h.appsSource.loadCalls)
    assertFalse(h.vm.ui.value.loadingApps)
    assertEquals(3, h.vm.ui.value.apps.size)

    h.vm.ensureAppsLoaded()
    runCurrent()
    assertEquals(1, h.appsSource.loadCalls)
  }

  @Test
  fun loadFailureShowsLoadErrorAndRetryRecovers() = runTest {
    val appsSource = FakeAppsSource(fail = true)
    val h = create(appsSource = appsSource)
    h.vm.ensureAppsLoaded()
    runCurrent()
    assertFalse(h.vm.ui.value.loadingApps)
    assertEquals("读取应用列表失败", h.vm.ui.value.loadError)
    assertNull(h.vm.ui.value.applyError)
    assertTrue(h.vm.ui.value.apps.isEmpty())
    assertEquals(AppListState.FAILED, h.vm.ui.value.appList)

    appsSource.fail = false
    h.vm.reloadApps()
    runCurrent()
    assertEquals(2, appsSource.loadCalls)
    assertNull(h.vm.ui.value.loadError)
    assertEquals(3, h.vm.ui.value.apps.size)
    assertEquals(AppListState.READY, h.vm.ui.value.appList)
  }

  @Test
  fun queryFiltersByNameOrPackageCaseInsensitive() = runTest {
    val h = create()
    h.vm.ensureAppsLoaded()
    runCurrent()

    h.vm.onQueryChanged("CHROME")
    assertEquals(listOf("com.android.chrome"), h.vm.ui.value.visibleApps.map { it.packageName })

    h.vm.onQueryChanged("tencent")
    assertEquals(listOf("com.tencent.mm"), h.vm.ui.value.visibleApps.map { it.packageName })

    h.vm.onQueryChanged("  ")
    assertEquals(3, h.vm.ui.value.visibleApps.size)

    h.vm.onQueryChanged("zzz")
    assertTrue(h.vm.ui.value.visibleApps.isEmpty())
  }

  @Test
  fun systemAppsAreHiddenByDefaultAndCanBeShown() = runTest {
    val appsSource =
        FakeAppsSource(
            apps =
                listOf(
                    InstalledAppItem("WeChat", "com.tencent.mm"),
                    InstalledAppItem("Settings", "com.android.settings", isSystem = true),
                )
        )
    val h = create(appsSource = appsSource)
    h.vm.ensureAppsLoaded()
    runCurrent()
    assertEquals(listOf("com.tencent.mm"), h.vm.ui.value.visibleApps.map { it.packageName })

    h.vm.setShowSystemApps(true)
    assertEquals(
        listOf("com.tencent.mm", "com.android.settings"),
        h.vm.ui.value.visibleApps.map { it.packageName },
    )
  }

  @Test
  fun selectedOnlyFilterShowsOnlyChosenApps() = runTest {
    val h = create()
    h.vm.ensureAppsLoaded()
    runCurrent()
    h.vm.setSelected("com.tencent.mm", true)
    h.vm.setSelected("com.android.chrome", true)
    h.vm.setSelectedOnly(true)
    assertEquals(
        setOf("com.tencent.mm", "com.android.chrome"),
        h.vm.ui.value.visibleApps.map { it.packageName }.toSet(),
    )
  }

  @Test
  fun selectedOnlyShowsSelectedSystemAndBuiltInApps() = runTest {
    val appsSource =
        FakeAppsSource(
            apps =
                listOf(
                    InstalledAppItem("WeChat", "com.tencent.mm"),
                    InstalledAppItem("Settings", "com.android.settings", isSystem = true),
                    InstalledAppItem("Builtin", "com.builtin.drop", isSystem = true),
                )
        )
    val config =
        SplitTunnelConfig(
            allowSelected = false,
            selected = setOf("com.android.settings"),
            builtInDisallowed = setOf("com.builtin.drop"),
            mdmLocked = false,
        )
    val h = create(config = config, appsSource = appsSource)
    h.vm.ensureAppsLoaded()
    runCurrent()
    // 默认隐藏系统应用，已选的系统应用在普通视图里也随系统应用隐藏
    assertEquals(listOf("com.tencent.mm"), h.vm.ui.value.visibleApps.map { it.packageName })

    // 「只看已选择」必须能看见并取消已选系统应用，以及排除模式下已勾选的内置锁定项
    h.vm.setSelectedOnly(true)
    assertEquals(
        setOf("com.android.settings", "com.builtin.drop"),
        h.vm.ui.value.visibleApps.map { it.packageName }.toSet(),
    )
    h.vm.setSelected("com.android.settings", false)
    assertEquals(listOf("com.builtin.drop"), h.vm.ui.value.visibleApps.map { it.packageName })
  }

  @Test
  fun selectionIsPendingUntilApplyAndDiscardedOnLeave() = runTest {
    val h = create()
    h.vm.setSelected("com.tencent.mm", true)
    h.vm.setSelected("com.android.chrome", true)
    assertTrue(h.vm.ui.value.dirty)
    assertTrue(h.vm.ui.value.canApply)
    assertEquals("排除 2 个应用", h.vm.ui.value.summary)
    assertTrue(h.gateway.saves.isEmpty())

    h.vm.onLeave()
    assertFalse(h.vm.ui.value.dirty)
    assertFalse(h.vm.ui.value.canApply)
    assertTrue(h.vm.ui.value.selected.isEmpty())
    assertTrue(h.gateway.saves.isEmpty())
    assertEquals(0, h.gateway.restartCalls)
  }

  @Test
  fun dirtyRecalculatesWhenSelectionIsReverted() = runTest {
    val h = create()
    h.vm.setSelected("com.tencent.mm", true)
    assertTrue(h.vm.ui.value.dirty)
    h.vm.setSelected("com.tencent.mm", false)
    assertFalse(h.vm.ui.value.dirty)
    assertFalse(h.vm.ui.value.canApply)
    assertTrue(h.vm.applyChanges())
    assertTrue(h.gateway.saves.isEmpty())
    assertEquals(0, h.gateway.restartCalls)
  }

  @Test
  fun applySelectionSavesAndRestartsOnce() = runTest {
    val h = create()
    h.vm.setSelected("com.tencent.mm", true)
    h.vm.setSelected("com.android.chrome", true)
    assertTrue(h.vm.applyChanges())
    assertEquals(listOf(false to setOf("com.tencent.mm", "com.android.chrome")), h.gateway.saves)
    assertEquals(1, h.gateway.restartCalls)
    assertFalse(h.vm.ui.value.dirty)
    assertFalse(h.vm.ui.value.restartPending)
    assertNull(h.vm.ui.value.applyError)

    assertTrue(h.vm.applyChanges())
    assertEquals(1, h.gateway.restartCalls)
    assertEquals(1, h.gateway.saves.size)
  }

  @Test
  fun applyWhenStoppedSavesWithoutRestart() = runTest {
    val h = create(state = Ipn.State.Stopped, active = false)
    h.vm.setSelected("com.tencent.mm", true)
    assertTrue(h.vm.applyChanges())
    assertEquals(listOf(false to setOf("com.tencent.mm")), h.gateway.saves)
    assertEquals(0, h.gateway.restartCalls)
    assertFalse(h.vm.ui.value.dirty)
    assertFalse(h.vm.ui.value.restartPending)
  }

  @Test
  fun applyWhenStartingSavesAndRestartsOnceRunning() = runTest {
    val h = create(state = Ipn.State.Starting, active = true)
    h.vm.setSelected("com.tencent.mm", true)
    assertTrue(h.vm.applyChanges())
    assertEquals(listOf(false to setOf("com.tencent.mm")), h.gateway.saves)
    assertEquals(0, h.gateway.restartCalls)
    assertFalse(h.vm.ui.value.dirty)
    assertTrue(h.vm.ui.value.restartPending)

    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertEquals(1, h.gateway.restartCalls)
    assertFalse(h.vm.ui.value.restartPending)
    assertNull(h.vm.ui.value.applyError)
  }

  @Test
  fun applyWhenRunningButVpnInactiveClearsRestartPendingWithoutRestart() = runTest {
    val h = create(state = Ipn.State.Running, active = false)
    h.vm.setSelected("com.tencent.mm", true)
    assertTrue(h.vm.applyChanges())
    assertEquals(listOf(false to setOf("com.tencent.mm")), h.gateway.saves)
    assertEquals(0, h.gateway.restartCalls)
    assertFalse(h.vm.ui.value.dirty)
    assertFalse(h.vm.ui.value.restartPending)
  }

  @Test
  fun applyRestartFailureKeepsPendingForRetry() = runTest {
    val h = create()
    h.gateway.restartResult = false
    h.vm.setSelected("com.tencent.mm", true)
    assertFalse(h.vm.applyChanges())
    assertEquals(1, h.gateway.saves.size)
    assertFalse(h.vm.ui.value.dirty)
    assertTrue(h.vm.ui.value.restartPending)
    assertTrue(h.vm.ui.value.canApply)
    assertEquals("已保存，但重启隧道失败，请重试", h.vm.ui.value.applyError)

    h.gateway.restartResult = true
    assertTrue(h.vm.applyChanges())
    assertEquals(2, h.gateway.restartCalls)
    assertFalse(h.vm.ui.value.restartPending)
    assertNull(h.vm.ui.value.applyError)
  }

  @Test
  fun restartExceptionKeepsPendingWithoutCrash() = runTest {
    val h = create()
    h.gateway.throwOnRestart = true
    h.vm.setSelected("com.tencent.mm", true)
    assertFalse(h.vm.applyChanges())
    assertTrue(h.vm.ui.value.restartPending)
    assertEquals("已保存，但重启隧道失败，请重试", h.vm.ui.value.applyError)

    h.gateway.throwOnRestart = false
    assertTrue(h.vm.applyChanges())
    assertFalse(h.vm.ui.value.restartPending)
    assertNull(h.vm.ui.value.applyError)
  }

  @Test
  fun restartFailureRetriesWhenStateReturnsToRunning() = runTest {
    val h = create()
    h.gateway.restartResult = false
    h.vm.setSelected("com.tencent.mm", true)
    assertFalse(h.vm.applyChanges())
    assertEquals(1, h.gateway.restartCalls)
    assertTrue(h.vm.ui.value.restartPending)

    h.gateway.restartResult = true
    h.source.state.value = Ipn.State.Stopping
    runCurrent()
    assertTrue(h.vm.ui.value.restartPending)
    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertEquals(2, h.gateway.restartCalls)
    assertFalse(h.vm.ui.value.restartPending)
    assertNull(h.vm.ui.value.applyError)
  }

  @Test
  fun pendingRestartClearedWhenTunnelStopsBeforeRunning() = runTest {
    val h = create(state = Ipn.State.Starting, active = true)
    h.vm.setSelected("com.tencent.mm", true)
    assertTrue(h.vm.applyChanges())
    assertTrue(h.vm.ui.value.restartPending)

    h.source.state.value = Ipn.State.Stopped
    runCurrent()
    assertFalse(h.vm.ui.value.restartPending)
    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertEquals(0, h.gateway.restartCalls)
  }

  @Test
  fun onLeaveKeepsPendingRestartAndReenterRetries() = runTest {
    val h = create()
    h.gateway.restartResult = false
    h.vm.setSelected("com.tencent.mm", true)
    assertFalse(h.vm.applyChanges())
    assertTrue(h.vm.ui.value.restartPending)

    h.vm.onLeave()
    assertFalse(h.vm.ui.value.dirty)
    assertNull(h.vm.ui.value.applyError)
    assertTrue(h.vm.ui.value.restartPending)

    h.gateway.restartResult = true
    h.vm.onEnter()
    runCurrent()
    assertEquals(2, h.gateway.restartCalls)
    assertFalse(h.vm.ui.value.restartPending)
    assertNull(h.vm.ui.value.applyError)
  }

  @Test
  fun applySaveFailureKeepsListAndDraftForRetry() = runTest {
    val h = create()
    h.vm.ensureAppsLoaded()
    runCurrent()
    assertEquals(AppListState.READY, h.vm.ui.value.appList)

    h.gateway.throwOnSave = true
    h.vm.setSelected("com.tencent.mm", true)
    assertFalse(h.vm.applyChanges())
    assertEquals("保存设置失败，请重试", h.vm.ui.value.applyError)
    assertNull(h.vm.ui.value.loadError)
    assertEquals(AppListState.READY, h.vm.ui.value.appList)
    assertEquals(3, h.vm.ui.value.apps.size)
    assertEquals(3, h.vm.ui.value.visibleApps.size)
    assertTrue(h.vm.ui.value.dirty)
    assertFalse(h.vm.ui.value.restartPending)
    assertTrue(h.gateway.saves.isEmpty())
    assertEquals(0, h.gateway.restartCalls)

    // onResume 不因动作错误重读列表，也不清除动作错误
    h.vm.onResume()
    runCurrent()
    assertEquals(1, h.appsSource.loadCalls)
    assertEquals("保存设置失败，请重试", h.vm.ui.value.applyError)

    h.gateway.throwOnSave = false
    assertTrue(h.vm.applyChanges())
    assertEquals(listOf(false to setOf("com.tencent.mm")), h.gateway.saves)
    assertEquals(1, h.gateway.restartCalls)
    assertFalse(h.vm.ui.value.dirty)
    assertNull(h.vm.ui.value.applyError)
  }

  @Test
  fun includeModeDeselectSavesEmptyAfterApply() = runTest {
    val config =
        SplitTunnelConfig(
            allowSelected = true,
            selected = setOf("com.tencent.mm"),
            builtInDisallowed = setOf("com.builtin.drop"),
            mdmLocked = false,
        )
    val h = create(config = config)
    assertEquals("仅 1 个应用走 Tailscale", h.vm.ui.value.summary)

    h.vm.setSelected("com.tencent.mm", false)
    assertTrue(h.vm.ui.value.dirty)
    assertEquals("全部应用走 Tailscale", h.vm.ui.value.summary)
    assertTrue(h.vm.applyChanges())
    assertEquals(listOf(true to emptySet<String>()), h.gateway.saves)
    assertEquals(1, h.gateway.restartCalls)
  }

  @Test
  fun builtInAppCannotBeSelectedOrDeselected() = runTest {
    val h = create()
    h.vm.setSelected("com.builtin.drop", true)
    h.vm.setSelected("com.builtin.drop", false)
    assertFalse(h.vm.ui.value.dirty)
    assertTrue(h.gateway.saves.isEmpty())

    val includeConfig =
        SplitTunnelConfig(
            allowSelected = true,
            selected = emptySet(),
            builtInDisallowed = setOf("com.builtin.drop"),
            mdmLocked = false,
        )
    val h2 = create(config = includeConfig)
    h2.vm.setSelected("com.builtin.drop", true)
    assertFalse(h2.vm.ui.value.dirty)
    assertTrue(h2.gateway.saves.isEmpty())
  }

  @Test
  fun modeSwitchWithoutSelectionIsPending() = runTest {
    val h = create()
    h.vm.requestModeSwitch(true)
    assertTrue(h.vm.ui.value.allowSelected)
    assertFalse(h.vm.ui.value.showModeConfirm)
    assertTrue(h.vm.ui.value.dirty)
    assertTrue(h.gateway.saves.isEmpty())

    assertTrue(h.vm.applyChanges())
    assertEquals(listOf(true to emptySet<String>()), h.gateway.saves)
    assertEquals(1, h.gateway.restartCalls)
  }

  @Test
  fun modeSwitchWithSelectionRequiresConfirmAndAppliesLater() = runTest {
    val h = create()
    h.vm.setSelected("com.tencent.mm", true)
    h.vm.requestModeSwitch(true)
    assertTrue(h.vm.ui.value.showModeConfirm)
    assertFalse(h.vm.ui.value.allowSelected)
    assertTrue(h.gateway.saves.isEmpty())

    h.vm.cancelModeSwitch()
    assertFalse(h.vm.ui.value.showModeConfirm)
    assertFalse(h.vm.ui.value.allowSelected)
    assertTrue(h.vm.ui.value.selected.contains("com.tencent.mm"))

    h.vm.requestModeSwitch(true)
    h.vm.confirmModeSwitch()
    assertTrue(h.vm.ui.value.allowSelected)
    assertTrue(h.vm.ui.value.selected.isEmpty())
    assertTrue(h.vm.ui.value.dirty)
    assertTrue(h.gateway.saves.isEmpty())

    assertTrue(h.vm.applyChanges())
    assertEquals(listOf(true to emptySet<String>()), h.gateway.saves)
  }

  @Test
  fun allAppsOptionNeedsConfirmWhenSelectedAndSavesEmpty() = runTest {
    val config =
        SplitTunnelConfig(
            allowSelected = true,
            selected = setOf("com.tencent.mm", "com.android.chrome"),
            builtInDisallowed = setOf("com.builtin.drop"),
            mdmLocked = false,
        )
    val h = create(config = config)
    assertEquals(SplitMode.INCLUDE, h.vm.ui.value.mode)

    h.vm.requestAllApps()
    assertTrue(h.vm.ui.value.showModeConfirm)
    assertEquals(SplitMode.INCLUDE, h.vm.ui.value.mode)

    h.vm.confirmModeSwitch()
    assertEquals(SplitMode.ALL, h.vm.ui.value.mode)
    assertFalse(h.vm.ui.value.allowSelected)
    assertTrue(h.vm.ui.value.selected.isEmpty())
    assertTrue(h.vm.ui.value.dirty)
    assertEquals("全部应用走 Tailscale", h.vm.ui.value.summary)

    assertTrue(h.vm.applyChanges())
    assertEquals(listOf(false to emptySet<String>()), h.gateway.saves)
    assertEquals(SplitMode.ALL, h.vm.ui.value.mode)
    assertFalse(h.vm.ui.value.dirty)
  }

  @Test
  fun excludeModeStaysExcludeWhenLastSelectionCleared() = runTest {
    val h = create()
    h.vm.requestModeSwitch(false)
    assertEquals(SplitMode.EXCLUDE, h.vm.ui.value.mode)
    assertFalse(h.vm.ui.value.dirty)

    h.vm.setSelected("com.tencent.mm", true)
    h.vm.setSelected("com.tencent.mm", false)
    assertEquals(SplitMode.EXCLUDE, h.vm.ui.value.mode)

    h.vm.requestAllApps()
    assertFalse(h.vm.ui.value.showModeConfirm)
    assertEquals(SplitMode.ALL, h.vm.ui.value.mode)
  }

  @Test
  fun switchingFromAllToIncludeOrExcludeWithoutSelectionIsImmediate() = runTest {
    val h = create()
    assertEquals(SplitMode.ALL, h.vm.ui.value.mode)

    h.vm.requestModeSwitch(false)
    assertEquals(SplitMode.EXCLUDE, h.vm.ui.value.mode)
    assertFalse(h.vm.ui.value.showModeConfirm)

    h.vm.requestAllApps()
    assertEquals(SplitMode.ALL, h.vm.ui.value.mode)
    assertFalse(h.vm.ui.value.showModeConfirm)

    h.vm.requestModeSwitch(true)
    assertEquals(SplitMode.INCLUDE, h.vm.ui.value.mode)
    assertTrue(h.vm.ui.value.allowSelected)
    assertFalse(h.vm.ui.value.showModeConfirm)
  }

  @Test
  fun loadPrunesUninstalledSelectionAsMigrationWithoutDirty() = runTest {
    val config =
        SplitTunnelConfig(
            allowSelected = false,
            selected = setOf("com.ghost.app", "com.tencent.mm"),
            builtInDisallowed = setOf("com.builtin.drop"),
            mdmLocked = false,
        )
    val h = create(config = config)
    h.vm.ensureAppsLoaded()
    runCurrent()
    assertEquals(setOf("com.tencent.mm"), h.vm.ui.value.selected)
    assertEquals(setOf("com.tencent.mm"), h.vm.ui.value.savedSelected)
    assertEquals(listOf(false to setOf("com.tencent.mm")), h.gateway.saves)
    assertFalse(h.vm.ui.value.dirty)
    assertEquals("排除 1 个应用", h.vm.ui.value.summary)

    // 离开后不会把已清理的卸载项恢复回来，再次加载也不重复保存
    h.vm.onLeave()
    assertEquals(setOf("com.tencent.mm"), h.vm.ui.value.selected)
    h.vm.ensureAppsLoaded(force = true)
    runCurrent()
    assertEquals(1, h.gateway.saves.size)
    assertFalse(h.vm.ui.value.dirty)
  }

  @Test
  fun loadPruneDropsUninstalledDraftSelection() = runTest {
    val h = create()
    h.vm.ensureAppsLoaded()
    runCurrent()
    h.vm.setSelected("com.third.party", true)
    assertTrue(h.vm.ui.value.dirty)
    h.vm.ensureAppsLoaded(force = true)
    runCurrent()
    assertTrue(h.vm.ui.value.selected.isEmpty())
    assertFalse(h.vm.ui.value.dirty)
    assertTrue(h.gateway.saves.isEmpty())
  }

  @Test
  fun emptyAppsLoadKeepsSelectionAndFlagsUnavailable() = runTest {
    val config =
        SplitTunnelConfig(
            allowSelected = true,
            selected = setOf("com.tencent.mm"),
            builtInDisallowed = setOf("com.builtin.drop"),
            mdmLocked = false,
        )
    val appsSource = FakeAppsSource(apps = emptyList())
    val h = create(config = config, appsSource = appsSource)
    assertEquals(AppListState.LOADING, h.vm.ui.value.appList)
    h.vm.ensureAppsLoaded()
    runCurrent()
    assertEquals(setOf("com.tencent.mm"), h.vm.ui.value.selected)
    assertEquals(setOf("com.tencent.mm"), h.vm.ui.value.savedSelected)
    assertTrue(h.gateway.saves.isEmpty())
    assertEquals("仅 1 个应用走 Tailscale", h.vm.ui.value.summary)
    assertEquals(AppListState.UNAVAILABLE, h.vm.ui.value.appList)
    assertNull(h.vm.ui.value.loadError)
  }

  @Test
  fun onResumeReloadsWhileListEmptyAndStopsOnceLoaded() = runTest {
    val appsSource = FakeAppsSource(apps = emptyList())
    val h = create(appsSource = appsSource)
    h.vm.ensureAppsLoaded()
    runCurrent()
    assertEquals(AppListState.UNAVAILABLE, h.vm.ui.value.appList)
    assertEquals(1, appsSource.loadCalls)

    appsSource.apps = listOf(InstalledAppItem("WeChat", "com.tencent.mm"))
    h.vm.onResume()
    assertEquals(AppListState.LOADING, h.vm.ui.value.appList)
    runCurrent()
    assertEquals(2, appsSource.loadCalls)
    assertEquals(AppListState.READY, h.vm.ui.value.appList)
    assertEquals(1, h.vm.ui.value.apps.size)

    h.vm.onResume()
    runCurrent()
    assertEquals(2, appsSource.loadCalls)
  }

  @Test
  fun onResumeRetriesAfterFirstLoadFailure() = runTest {
    val appsSource = FakeAppsSource(fail = true)
    val h = create(appsSource = appsSource)
    h.vm.ensureAppsLoaded()
    runCurrent()
    assertEquals(AppListState.FAILED, h.vm.ui.value.appList)
    assertEquals("读取应用列表失败", h.vm.ui.value.loadError)

    appsSource.fail = false
    h.vm.onResume()
    runCurrent()
    assertEquals(2, appsSource.loadCalls)
    assertNull(h.vm.ui.value.loadError)
    assertEquals(AppListState.READY, h.vm.ui.value.appList)
    assertEquals(3, h.vm.ui.value.apps.size)
  }

  @Test
  fun onResumeRightAfterEnterDoesNotDoubleLoad() = runTest {
    val h = create()
    h.vm.onEnter()
    h.vm.onResume()
    assertEquals(AppListState.LOADING, h.vm.ui.value.appList)
    runCurrent()
    assertEquals(1, h.appsSource.loadCalls)
    assertEquals(AppListState.READY, h.vm.ui.value.appList)
  }

  @Test
  fun onEnterRefreshesAppListAndMdmLock() = runTest {
    val h = create()
    h.vm.ensureAppsLoaded()
    runCurrent()
    assertEquals(3, h.vm.ui.value.apps.size)
    assertEquals(1, h.appsSource.loadCalls)

    h.appsSource.apps = h.appsSource.apps + InstalledAppItem("NewApp", "com.new.app")
    h.vm.onEnter()
    runCurrent()
    assertEquals(2, h.appsSource.loadCalls)
    assertEquals(4, h.vm.ui.value.apps.size)

    h.gateway.config = h.gateway.config.copy(mdmLocked = true)
    h.vm.setSelected("com.tencent.mm", true)
    assertTrue(h.vm.ui.value.mdmLocked)
    assertTrue(h.vm.ui.value.selected.isEmpty())
    h.vm.requestModeSwitch(true)
    assertFalse(h.vm.ui.value.showModeConfirm)
  }

  @Test
  fun parseMdmPackageListHandlesBlankAndSeparators() {
    assertEquals(emptyList<String>(), parseMdmPackageList(null))
    assertEquals(emptyList<String>(), parseMdmPackageList(""))
    assertEquals(emptyList<String>(), parseMdmPackageList("   "))
    assertEquals(listOf("com.a", "com.b"), parseMdmPackageList(" com.a , , com.b , "))
  }

  @Test
  fun onLeaveClearsSearchFiltersAndDiscardsPendingChanges() = runTest {
    val h = create()
    h.vm.setSelected("com.tencent.mm", true)
    h.vm.requestModeSwitch(true)
    h.vm.onQueryChanged("chrome")
    h.vm.setShowSystemApps(true)
    h.vm.setSelectedOnly(true)
    h.vm.onLeave()
    assertEquals("", h.vm.ui.value.query)
    assertFalse(h.vm.ui.value.showSystemApps)
    assertFalse(h.vm.ui.value.selectedOnly)
    assertFalse(h.vm.ui.value.showModeConfirm)
    assertFalse(h.vm.ui.value.dirty)
    assertTrue(h.vm.ui.value.selected.isEmpty())
    assertTrue(h.gateway.saves.isEmpty())
  }
}
