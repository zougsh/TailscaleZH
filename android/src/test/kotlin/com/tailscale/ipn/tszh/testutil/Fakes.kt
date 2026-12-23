// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.testutil

import com.tailscale.ipn.tszh.connect.VpnPort
import com.tailscale.ipn.tszh.data.KeyValueStore
import com.tailscale.ipn.tszh.data.LocalApiPort
import com.tailscale.ipn.tszh.data.StateSource
import com.tailscale.ipn.tszh.update.UpdateInfo
import com.tailscale.ipn.tszh.update.UpdateInstallerPort
import com.tailscale.ipn.tszh.update.UpdateSource
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnLocal
import com.tailscale.ipn.ui.model.IpnState
import com.tailscale.ipn.ui.model.Netmap
import com.tailscale.ipn.ui.model.Tailcfg
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

class FakeVpnPort(
    var prepared: Boolean = false,
    var active: Boolean = prepared,
    var throwOnStart: Exception? = null,
    var throwOnStop: Exception? = null,
) : VpnPort {
  var isPreparedCalls = 0
  var startCalls = 0
  var stopCalls = 0

  override fun isPrepared(): Boolean {
    isPreparedCalls++
    return prepared
  }

  override fun isActive(): Boolean = active

  override fun startVpn() {
    startCalls++
    throwOnStart?.let { throw it }
  }

  override fun stopVpn() {
    stopCalls++
    throwOnStop?.let { throw it }
  }
}

class FakeStateSource(initialState: Ipn.State = Ipn.State.NoState) : StateSource {
  override val state = MutableStateFlow(initialState)
  override val prefs = MutableStateFlow<Ipn.Prefs?>(null)
  override val netmap = MutableStateFlow<Netmap.NetworkMap?>(null)
  override val browseToUrl = MutableStateFlow<String?>(null)
  override val kernelVersion = MutableStateFlow<String?>(null)

  var refreshCalls = 0
  var refreshDelayMs = 0L
  var refreshResult: Result<IpnState.Status> = Result.success(IpnState.Status())

  override suspend fun refreshOnce(): Result<IpnState.Status> {
    refreshCalls++
    if (refreshDelayMs > 0) delay(refreshDelayMs)
    return refreshResult
  }

  var profileResult: Result<IpnLocal.LoginProfile>? = null
  var profileCalls = 0

  override suspend fun currentProfile(): Result<IpnLocal.LoginProfile> {
    profileCalls++
    return profileResult ?: Result.failure(UnsupportedOperationException("no profile configured"))
  }
}

class FakeLocalApi : LocalApiPort {
  val calls = mutableListOf<String>()
  val editPrefsRequests = mutableListOf<Ipn.MaskedPrefs>()
  val startRequests = mutableListOf<Ipn.Options>()
  val pingRequests = mutableListOf<Tailcfg.Node>()
  val setUseExitNodeRequests = mutableListOf<Boolean>()

  var statusResult: Result<IpnState.Status> = Result.success(IpnState.Status())
  var prefsResult: Result<Ipn.Prefs> = Result.success(Ipn.Prefs())
  var pingDelayMs = 0L
  var editPrefsResult: (Ipn.MaskedPrefs) -> Result<Ipn.Prefs> = { Result.success(Ipn.Prefs()) }
  var pingResult: (Tailcfg.Node) -> Result<IpnState.PingResult> = {
    Result.success(IpnState.PingResult(IP = "", Err = "", LatencySeconds = 0.0))
  }
  var currentProfileResult: () -> Result<IpnLocal.LoginProfile> = {
    Result.failure(IllegalStateException("no profile"))
  }
  var logoutResult: Result<Unit> = Result.success(Unit)
  var logoutDelayMs = 0L
  var startResult: (Ipn.Options) -> Result<Unit> = { Result.success(Unit) }
  var startLoginInteractiveResult: Result<Unit> = Result.success(Unit)
  var setUseExitNodeResult: (Boolean) -> Result<Ipn.Prefs> = { Result.success(Ipn.Prefs()) }
  var editPrefsDelayMs = 0L
  var setUseExitNodeDelayMs = 0L
  var netcheckDelayMs = 0L
  var netcheckResult: Result<com.tailscale.ipn.tszh.status.NetcheckReport> =
      Result.success(com.tailscale.ipn.tszh.status.NetcheckReport())

  override suspend fun status(): Result<IpnState.Status> {
    calls += "status"
    return statusResult
  }

  override suspend fun prefs(): Result<Ipn.Prefs> {
    calls += "prefs"
    return prefsResult
  }

  override suspend fun editPrefs(prefs: Ipn.MaskedPrefs): Result<Ipn.Prefs> {
    calls += "editPrefs"
    editPrefsRequests += prefs
    if (editPrefsDelayMs > 0) delay(editPrefsDelayMs)
    return editPrefsResult(prefs)
  }

  override suspend fun ping(node: Tailcfg.Node): Result<IpnState.PingResult> {
    calls += "ping"
    pingRequests += node
    if (pingDelayMs > 0) delay(pingDelayMs)
    return pingResult(node)
  }

  override suspend fun currentProfile(): Result<IpnLocal.LoginProfile> {
    calls += "currentProfile"
    return currentProfileResult()
  }

  override suspend fun logout(): Result<Unit> {
    calls += "logout"
    if (logoutDelayMs > 0) delay(logoutDelayMs)
    return logoutResult
  }

  override suspend fun start(options: Ipn.Options): Result<Unit> {
    calls += "start"
    startRequests += options
    return startResult(options)
  }

  override suspend fun startLoginInteractive(): Result<Unit> {
    calls += "startLoginInteractive"
    return startLoginInteractiveResult
  }

  override suspend fun setUseExitNode(use: Boolean): Result<Ipn.Prefs> {
    calls += "setUseExitNode"
    setUseExitNodeRequests += use
    if (setUseExitNodeDelayMs > 0) delay(setUseExitNodeDelayMs)
    return setUseExitNodeResult(use)
  }

  override suspend fun netcheck(): Result<com.tailscale.ipn.tszh.status.NetcheckReport> {
    calls += "netcheck"
    if (netcheckDelayMs > 0) delay(netcheckDelayMs)
    return netcheckResult
  }
}

class FakeUpdateSource : UpdateSource {
  var result: Result<UpdateInfo?> = Result.success(null)
  var fetchCalls = 0
  var downloadCalls = 0
  var cancels = 0
  /** 下载桩：默认写一点内容并报一次进度；测试可替换成阻塞/抛错。 */
  var onDownload: suspend (File, (Long, Long) -> Unit) -> Unit = { dest, progress ->
    dest.writeBytes(byteArrayOf(1, 2, 3))
    progress(3, 3)
  }

  override suspend fun fetchUpdate(): UpdateInfo? {
    fetchCalls++
    return result.getOrThrow()
  }

  override suspend fun download(info: UpdateInfo, dest: File, onProgress: (Long, Long) -> Unit) {
    downloadCalls++
    onDownload(dest, onProgress)
  }

  override fun cancelDownload() {
    cancels++
  }
}

class FakeUpdateInstaller(var allowed: Boolean = true) : UpdateInstallerPort {
  var installs = 0
  var lastFile: File? = null
  var lastInfo: UpdateInfo? = null
  var failure: Exception? = null

  override fun canRequestPackageInstalls(): Boolean = allowed

  override suspend fun install(file: File, info: UpdateInfo) {
    installs++
    lastFile = file
    lastInfo = info
    failure?.let { throw it }
  }
}

/** 内存键值仓：布尔与长整数各一张表。 */
class FakeKeyValueStore : KeyValueStore {
  val bools = mutableMapOf<String, Boolean>()
  val longs = mutableMapOf<String, Long>()
  var failWrites = false

  override fun getBoolean(key: String, def: Boolean): Boolean = bools[key] ?: def

  override fun putBoolean(key: String, value: Boolean): Boolean {
    if (failWrites) return false
    bools[key] = value
    return true
  }

  override fun getLong(key: String, def: Long): Long = longs[key] ?: def

  override fun putLong(key: String, value: Long): Boolean {
    if (failWrites) return false
    longs[key] = value
    return true
  }
}
