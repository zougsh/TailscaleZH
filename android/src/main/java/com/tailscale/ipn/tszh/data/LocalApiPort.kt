// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.data

import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnLocal
import com.tailscale.ipn.ui.model.IpnState
import com.tailscale.ipn.ui.model.Tailcfg

/** localapi 端口（可 Fake 注入单测；生产实现见 [TszhLocalApi]）。 */
interface LocalApiPort {
  suspend fun status(): Result<IpnState.Status>

  suspend fun prefs(): Result<Ipn.Prefs>

  suspend fun editPrefs(prefs: Ipn.MaskedPrefs): Result<Ipn.Prefs>

  suspend fun ping(node: Tailcfg.Node): Result<IpnState.PingResult>

  suspend fun currentProfile(): Result<IpnLocal.LoginProfile>

  suspend fun logout(): Result<Unit>

  suspend fun start(options: Ipn.Options): Result<Unit>

  suspend fun startLoginInteractive(): Result<Unit>

  suspend fun setUseExitNode(use: Boolean): Result<Ipn.Prefs>

  suspend fun netcheck(): Result<com.tailscale.ipn.tszh.status.NetcheckReport> =
      Result.failure(UnsupportedOperationException("netcheck not implemented"))
}
