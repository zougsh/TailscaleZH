// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.data

import com.tailscale.ipn.App
import com.tailscale.ipn.tszh.status.NetcheckReport
import com.tailscale.ipn.ui.localapi.Client
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnLocal
import com.tailscale.ipn.ui.model.IpnState
import com.tailscale.ipn.ui.model.Tailcfg
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** 官方 localapi Client（回调式）到挂起函数端口的薄适配。 */
class TszhLocalApi(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : LocalApiPort {
  private val client by lazy { Client(scope) }

  private suspend fun <T> call(block: (Client, (Result<T>) -> Unit) -> Unit): Result<T> =
      suspendCancellableCoroutine { cont ->
        try {
          block(client) { result -> if (cont.isActive) cont.resume(result) }
        } catch (e: Exception) {
          if (cont.isActive) cont.resume(Result.failure(e))
        }
      }

  override suspend fun status(): Result<IpnState.Status> = call { c, cb -> c.status(cb) }

  override suspend fun prefs(): Result<Ipn.Prefs> = call { c, cb -> c.prefs(cb) }

  override suspend fun editPrefs(prefs: Ipn.MaskedPrefs): Result<Ipn.Prefs> = call { c, cb ->
    c.editPrefs(prefs, cb)
  }

  override suspend fun ping(node: Tailcfg.Node): Result<IpnState.PingResult> = call { c, cb ->
    c.ping(node, cb)
  }

  override suspend fun currentProfile(): Result<IpnLocal.LoginProfile> = call { c, cb ->
    c.currentProfile(cb)
  }

  override suspend fun logout(): Result<Unit> = call<String> { c, cb -> c.logout(cb) }.map { Unit }

  override suspend fun start(options: Ipn.Options): Result<Unit> = call { c, cb ->
    c.start(options, cb)
  }

  override suspend fun startLoginInteractive(): Result<Unit> = call { c, cb ->
    c.startLoginInteractive(cb)
  }

  override suspend fun setUseExitNode(use: Boolean): Result<Ipn.Prefs> = call { c, cb ->
    c.setUseExitNode(use, cb)
  }

  /** netcheck 走自定义 localapi 端点（/localapi/v0/tszh-netcheck，由 libtailscale 拦截处理）。 */
  override suspend fun netcheck(): Result<NetcheckReport> =
      withContext(Dispatchers.IO) {
        try {
          val app = App.get().getLibtailscaleApp()
          val resp = app.callLocalAPI(20_000, "GET", NETCHECK_ENDPOINT, null)
          val body = resp.bodyBytes() ?: ByteArray(0)
          if (resp.statusCode() >= 400) {
            Result.failure(Exception("HTTP ${resp.statusCode()}"))
          } else {
            Result.success(netcheckJson.decodeFromString<NetcheckReport>(body.decodeToString()))
          }
        } catch (e: Exception) {
          Result.failure(e)
        }
      }

  companion object {
    const val NETCHECK_ENDPOINT = "/localapi/v0/tszh-netcheck"
    private val netcheckJson = Json { ignoreUnknownKeys = true }
  }
}
