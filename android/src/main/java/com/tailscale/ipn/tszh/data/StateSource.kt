// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.data

import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnLocal
import com.tailscale.ipn.ui.model.IpnState
import com.tailscale.ipn.ui.model.Netmap
import com.tailscale.ipn.ui.notifier.Notifier
import kotlinx.coroutines.flow.StateFlow

/** 状态来源端口：官方 IPN bus 的 StateFlow（实时推送）+ 一次性刷新。 */
interface StateSource {
  val state: StateFlow<Ipn.State>

  val prefs: StateFlow<Ipn.Prefs?>

  val netmap: StateFlow<Netmap.NetworkMap?>

  val browseToUrl: StateFlow<String?>

  val kernelVersion: StateFlow<String?>

  suspend fun refreshOnce(): Result<IpnState.Status>

  suspend fun currentProfile(): Result<IpnLocal.LoginProfile> =
      Result.failure(UnsupportedOperationException("currentProfile not implemented"))
}

/** 生产实现：直接暴露官方 Notifier 的流；currentProfile 走 localapi。 */
class TszhStateSource(private val api: LocalApiPort = TszhLocalApi()) : StateSource {
  override val state: StateFlow<Ipn.State> = Notifier.state

  override val prefs: StateFlow<Ipn.Prefs?> = Notifier.prefs

  override val netmap: StateFlow<Netmap.NetworkMap?> = Notifier.netmap

  override val browseToUrl: StateFlow<String?> = Notifier.browseToURL

  override val kernelVersion: StateFlow<String?> = Notifier.version

  override suspend fun refreshOnce(): Result<IpnState.Status> = api.status()

  override suspend fun currentProfile(): Result<IpnLocal.LoginProfile> = api.currentProfile()
}
