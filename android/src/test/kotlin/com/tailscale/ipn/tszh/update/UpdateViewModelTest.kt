// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.update

import com.tailscale.ipn.tszh.testutil.FakeKeyValueStore
import com.tailscale.ipn.tszh.testutil.FakeUpdateInstaller
import com.tailscale.ipn.tszh.testutil.FakeUpdateSource
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateViewModelTest {
  @get:Rule val temp = TemporaryFolder()

  private val info =
      UpdateInfo(
          "9.9.9",
          90909L,
          "TailscaleZH-Android-9.9.9-arm64-v8a.apk",
          "ab".repeat(32),
          "修复问题",
      )

  private class Rig(
      val source: FakeUpdateSource,
      val installer: FakeUpdateInstaller,
      val store: FakeKeyValueStore,
      val apk: File,
  ) {
    var now = 100L * 24 * 60 * 60 * 1000
  }

  private fun rig(temp: TemporaryFolder, allowed: Boolean = true): Rig =
      Rig(
          FakeUpdateSource(),
          FakeUpdateInstaller(allowed),
          FakeKeyValueStore(),
          File(temp.newFolder(), "update.apk"),
      )

  private fun vm(r: Rig, scope: CoroutineScope) =
      UpdateViewModel(r.source, r.installer, r.store, r.apk, scope, clock = { r.now })

  @Test
  fun foregroundChecksAtMostOncePerDayAndManualCheckIgnoresThrottle() = runTest {
    val r = rig(temp)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    assertEquals(1, r.source.fetchCalls)
    r.now += UpdateViewModel.CHECK_INTERVAL_MS - 1
    vm.onAppForeground()
    runCurrent()
    assertEquals("24 小时内回前台不再联网", 1, r.source.fetchCalls)
    r.now += 1
    vm.onAppForeground()
    runCurrent()
    assertEquals(2, r.source.fetchCalls)
    vm.checkNow()
    runCurrent()
    assertEquals("手动检查不受节流", 3, r.source.fetchCalls)
    assertEquals(r.now, r.store.longs[UpdateViewModel.KEY_LAST_CHECK_MS])
  }

  @Test
  fun failedCheckStillThrottlesAndIsReportedInlineOnly() = runTest {
    val r = rig(temp)
    r.source.result = Result.failure(IOException("unreachable"))
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    assertEquals(UpdateUiState.CheckFailed("网络不可用或升级源无法访问"), vm.ui.value)
    assertFalse(vm.dialogVisible.value)
    vm.onAppForeground()
    runCurrent()
    assertEquals(1, r.source.fetchCalls)
  }

  @Test
  fun newVersionShowsDialogThenDownloadVerifiesAndInstalls() = runTest {
    val r = rig(temp)
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    assertEquals(UpdateUiState.Available(info), vm.ui.value)
    assertTrue(vm.dialogVisible.value)
    assertEquals(0, r.source.downloadCalls)

    r.source.onDownload = { dest, progress ->
      progress(10, 100)
      dest.writeBytes(byteArrayOf(1, 2, 3))
      progress(100, 100)
    }
    vm.startUpdate()
    runCurrent()
    assertEquals(UpdateUiState.Available(info), vm.ui.value)
    assertFalse("已交给系统确认后关闭自己的对话框", vm.dialogVisible.value)
    assertEquals(1, r.source.downloadCalls)
    assertEquals(1, r.installer.installs)
    assertEquals(r.apk, r.installer.lastFile)
    assertEquals(info, r.installer.lastInfo)
    assertTrue(r.apk.exists())
    // 再次点「更新」会重新下载安装（用户在系统界面取消后的重试路径）。
    vm.startUpdate()
    runCurrent()
    assertEquals(2, r.installer.installs)
  }

  @Test
  fun progressUpdatesTheDownloadingState() = runTest {
    val r = rig(temp)
    val gate = CompletableDeferred<Unit>()
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    r.source.onDownload = { _, progress ->
      progress(30, 120)
      gate.await()
      progress(120, 120)
    }
    vm.startUpdate()
    runCurrent()
    assertEquals(UpdateUiState.Downloading("9.9.9", 30, 120), vm.ui.value)
    assertTrue(vm.dialogVisible.value)
    gate.complete(Unit)
    runCurrent()
    assertEquals(1, r.installer.installs)
  }

  @Test
  fun installPermissionIsRequestedFirstAndFlowResumesOnReturn() = runTest {
    val r = rig(temp, allowed = false)
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    vm.startUpdate()
    runCurrent()
    assertEquals(UpdateUiState.NeedInstallPermission, vm.ui.value)
    assertEquals("未授权前不下载", 0, r.source.downloadCalls)
    vm.onInstallPermissionResult()
    runCurrent()
    assertEquals(UpdateUiState.Available(info), vm.ui.value)
    assertEquals(0, r.source.downloadCalls)
    // 用户回说明页再点「更新」：仍未授权，再次引导去设置。
    vm.startUpdate()
    runCurrent()
    assertEquals(UpdateUiState.NeedInstallPermission, vm.ui.value)
    assertEquals(0, r.source.downloadCalls)
    // 在系统设置里放行后回来：自动开始下载并安装。
    r.installer.allowed = true
    vm.onInstallPermissionResult()
    runCurrent()
    assertEquals(1, r.source.downloadCalls)
    assertEquals(1, r.installer.installs)
  }

  @Test
  fun downloadFailuresAreReportedAndCleanedUp() = runTest {
    val r = rig(temp)
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    r.source.onDownload = { dest, _ ->
      dest.writeBytes(byteArrayOf(1))
      throw UpdateException("校验失败（下载不完整或文件被改动）")
    }
    vm.startUpdate()
    runCurrent()
    assertEquals(UpdateUiState.DownloadFailed("校验失败（下载不完整或文件被改动）"), vm.ui.value)
    assertTrue(vm.dialogVisible.value)
    assertFalse("失败后不保留安装包", r.apk.exists())
    assertEquals(0, r.installer.installs)
    r.source.onDownload = { _, _ -> throw IOException("connection reset") }
    vm.startUpdate()
    runCurrent()
    assertEquals(UpdateUiState.DownloadFailed("网络不可用或升级源无法访问"), vm.ui.value)
    assertEquals(0, r.installer.installs)
  }

  @Test
  fun installerRejectionIsReportedAndFileRemoved() = runTest {
    val r = rig(temp)
    r.source.result = Result.success(info)
    r.installer.failure = SecurityException("安装包签名与本应用不一致")
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    vm.startUpdate()
    runCurrent()
    assertEquals(UpdateUiState.DownloadFailed("安装包签名与本应用不一致"), vm.ui.value)
    assertFalse(r.apk.exists())
  }

  @Test
  fun cancelReturnsToAvailableWithoutError() = runTest {
    val r = rig(temp)
    val gate = CompletableDeferred<Unit>()
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    r.source.onDownload = { _, progress ->
      progress(1, 100)
      gate.await()
      throw IOException("disconnected")
    }
    vm.startUpdate()
    runCurrent()
    vm.cancelDownload()
    assertEquals("取消立即生效：不必等下载协程收尾", UpdateUiState.Available(info), vm.ui.value)
    runCurrent()
    assertEquals(1, r.source.cancels)
    gate.complete(Unit)
    runCurrent()
    assertEquals(UpdateUiState.Available(info), vm.ui.value)
    assertFalse(r.apk.exists())
    assertEquals(0, r.installer.installs)
    vm.cancelDownload()
    runCurrent()
    assertEquals("没有下载在跑时取消不透传到源", 1, r.source.cancels)
  }

  @Test
  fun cancelThenImmediateRetryStartsAFreshDownload() = runTest {
    val r = rig(temp)
    val gate = CompletableDeferred<Unit>()
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    r.source.onDownload = { _, progress ->
      progress(1, 100)
      gate.await()
      throw IOException("disconnected")
    }
    vm.startUpdate()
    runCurrent()
    vm.cancelDownload()
    // 不等旧的下载协程收尾，立刻重试。
    r.source.onDownload = { dest, progress ->
      dest.writeBytes(byteArrayOf(1, 2, 3))
      progress(100, 100)
    }
    vm.startUpdate()
    runCurrent()
    assertEquals(2, r.source.downloadCalls)
    assertEquals(1, r.installer.installs)
    assertTrue(r.apk.exists())
    // 旧协程此时才收尾：不得把状态改回去，也不得删掉这次下载好的安装包。
    gate.complete(Unit)
    runCurrent()
    assertEquals(UpdateUiState.Available(info), vm.ui.value)
    assertTrue(r.apk.exists())
  }

  @Test
  fun cancelMissedBySourceStillDoesNotInstall() = runTest {
    // 下载过程中用户取消，但下载没被打断、正常返回：也不得调起系统安装，且不留安装包。
    val r = rig(temp)
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    r.source.onDownload = { dest, progress ->
      progress(50, 100)
      vm.cancelDownload()
      dest.writeBytes(byteArrayOf(1, 2, 3))
      progress(100, 100)
    }
    vm.startUpdate()
    runCurrent()
    assertEquals(0, r.installer.installs)
    assertFalse("取消后不保留安装包", r.apk.exists())
    assertEquals(UpdateUiState.Available(info), vm.ui.value)
    // 用户重试：照常下载并安装。
    r.source.onDownload = { dest, _ -> dest.writeBytes(byteArrayOf(4)) }
    vm.startUpdate()
    runCurrent()
    assertEquals(1, r.installer.installs)
  }

  @Test
  fun laterDismissesDialogButKeepsTheCardEntry() = runTest {
    val r = rig(temp)
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    vm.dismissDialog()
    assertFalse(vm.dialogVisible.value)
    assertEquals(UpdateUiState.Available(info), vm.ui.value)
    vm.checkNow()
    runCurrent()
    assertFalse("同一版本不再反复弹窗", vm.dialogVisible.value)
    r.source.result = Result.success(info.copy(version = "10.0.0", versionCode = 100000L))
    vm.checkNow()
    runCurrent()
    assertTrue("换了新版本再次提示", vm.dialogVisible.value)
    assertEquals("10.0.0", (vm.ui.value as UpdateUiState.Available).info.version)
    vm.dismissDialog()
    assertFalse(vm.dialogVisible.value)
    // 用户主动点「更新」时重新弹出（下载期间保持可见）。
    val gate = CompletableDeferred<Unit>()
    r.source.onDownload = { _, _ -> gate.await() }
    vm.startUpdate()
    runCurrent()
    assertTrue("用户主动点「更新」时重新弹出", vm.dialogVisible.value)
    assertEquals(UpdateUiState.Downloading("10.0.0", 0, -1), vm.ui.value)
    gate.complete(Unit)
    runCurrent()
    assertFalse("调起系统安装后关闭对话框", vm.dialogVisible.value)
  }

  @Test
  fun checkFailureKeepsKnownUpdateButUpToDateClearsIt() = runTest {
    val r = rig(temp)
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    r.apk.writeBytes(byteArrayOf(1))
    r.source.result = Result.failure(UpdateException("HTTP 503"))
    vm.checkNow()
    runCurrent()
    assertEquals(UpdateUiState.Available(info), vm.ui.value)
    assertTrue(r.apk.exists())
    r.source.result = Result.success(null)
    vm.checkNow()
    runCurrent()
    assertEquals(UpdateUiState.UpToDate, vm.ui.value)
    assertFalse("没有更新了就删掉旧安装包", r.apk.exists())
  }

  @Test
  fun noCheckOrDuplicateDownloadWhileBusy() = runTest {
    val r = rig(temp)
    val gate = CompletableDeferred<Unit>()
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    r.source.onDownload = { _, _ -> gate.await() }
    vm.startUpdate()
    runCurrent()
    vm.startUpdate()
    vm.onAppForeground()
    runCurrent()
    assertEquals(1, r.source.downloadCalls)
    assertEquals(1, r.source.fetchCalls)
    gate.complete(Unit)
    runCurrent()
  }

  @Test
  fun actionsWithoutAnUpdateAreNoOps() = runTest {
    val r = rig(temp)
    val vm = vm(r, backgroundScope)
    vm.startUpdate()
    vm.onInstallPermissionResult()
    vm.cancelDownload()
    vm.dismissDialog()
    runCurrent()
    assertEquals(UpdateUiState.Idle, vm.ui.value)
    assertEquals(0, r.source.fetchCalls)
    assertEquals(0, r.source.downloadCalls)
    assertFalse(vm.dialogVisible.value)
  }

  @Test
  fun throttledByClockGoingBackwardsTolerant() = runTest {
    val r = rig(temp)
    r.store.longs[UpdateViewModel.KEY_LAST_CHECK_MS] = Long.MAX_VALUE
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    assertEquals("上次检查时间在未来（时钟回拨）也只多查一次，不会溢出成永不再查或疯狂重查", 1, r.source.fetchCalls)
    advanceTimeBy(60_000)
    runCurrent()
    assertEquals(1, r.source.fetchCalls)
  }

  @Test
  fun lateStaleDownloadAfterRetryDoesNotClobberNewApkOrInstallAgain() = runTest {
    // 旧下载卡在不可打断的阻塞 I/O：取消并立刻重试、新下载装好后，旧下载才正常返回。
    val r = rig(temp)
    val gate = CompletableDeferred<Unit>()
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    var first = true
    r.source.onDownload = { dest, _ ->
      if (first) {
        first = false
        withContext(NonCancellable) { gate.await() }
      } else {
        dest.writeBytes(byteArrayOf(1, 2, 3))
      }
    }
    vm.startUpdate()
    runCurrent()
    vm.cancelDownload()
    vm.startUpdate()
    runCurrent()
    assertEquals(1, r.installer.installs)
    assertTrue(r.apk.exists())
    gate.complete(Unit)
    runCurrent()
    assertEquals("旧下载晚到不得再调起安装", 1, r.installer.installs)
    assertTrue("旧下载晚到不得删掉新下载的安装包", r.apk.exists())
    assertEquals(UpdateUiState.Available(info), vm.ui.value)
  }

  @Test
  fun lateStaleDownloadFailureDoesNotOverwriteRetriedState() = runTest {
    val r = rig(temp)
    val gate = CompletableDeferred<Unit>()
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    var first = true
    r.source.onDownload = { dest, progress ->
      if (first) {
        first = false
        withContext(NonCancellable) { gate.await() }
        throw IOException("stale connection reset")
      }
      dest.writeBytes(byteArrayOf(1, 2, 3))
      progress(3, 3)
    }
    vm.startUpdate()
    runCurrent()
    vm.cancelDownload()
    vm.startUpdate()
    runCurrent()
    assertEquals(1, r.installer.installs)
    assertTrue(r.apk.exists())
    gate.complete(Unit)
    runCurrent()
    assertEquals("旧下载的迟到失败不得覆盖新状态", UpdateUiState.Available(info), vm.ui.value)
    assertTrue(r.apk.exists())
    assertEquals(1, r.installer.installs)
  }

  @Test
  fun corruptedThrottleValueStillChecks() = runTest {
    for (bad in listOf(Long.MIN_VALUE, -1L, 0L)) {
      val r = rig(temp)
      r.store.longs[UpdateViewModel.KEY_LAST_CHECK_MS] = bad
      val vm = vm(r, backgroundScope)
      vm.onAppForeground()
      runCurrent()
      assertEquals("损坏值 $bad 应视为过期并查一次", 1, r.source.fetchCalls)
    }
  }

  @Test
  fun foregroundCheckDoesNotClobberInstallPermissionPrompt() = runTest {
    val r = rig(temp, allowed = false)
    r.source.result = Result.success(info)
    val vm = vm(r, backgroundScope)
    vm.onAppForeground()
    runCurrent()
    vm.startUpdate()
    runCurrent()
    assertEquals(UpdateUiState.NeedInstallPermission, vm.ui.value)
    r.now += 3 * UpdateViewModel.CHECK_INTERVAL_MS
    vm.onAppForeground()
    runCurrent()
    assertEquals("授权引导期间回前台不应触发检查覆盖状态", 1, r.source.fetchCalls)
    assertEquals(UpdateUiState.NeedInstallPermission, vm.ui.value)
  }
}
