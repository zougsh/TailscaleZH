// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.register

import com.tailscale.ipn.tszh.data.LocalApiPort
import com.tailscale.ipn.ui.model.Ipn
import kotlinx.coroutines.CancellationException

/** 登录流程端口（组合官方 LoginActionsDataSource 的两条路径）：editPrefs → start → startLoginInteractive。 */
interface LoginFlowPort {
  suspend fun login(controlUrl: String, authKey: String?): Result<Unit>
}

/**
 * 对齐官方登录序列：
 * 1) editPrefs(ControlURL=server, LoggedOut=false when authKey != null)
 * 2) start(Options{UpdatePrefs = prefs + ControlURL + WantRunning=true (+ LoggedOut=false),
 *    AuthKey}) —— WantRunning 放在 UpdatePrefs，规避旧 control client 上 Login(LoginDefault) 竞态
 * 3) startLoginInteractive()
 */
class OfficialLoginFlow(
    private val api: LocalApiPort,
    private val beforeLogin: () -> Unit = {},
) : LoginFlowPort {
  override suspend fun login(controlUrl: String, authKey: String?): Result<Unit> {
    try {
      beforeLogin()
    } catch (_: Exception) {
      // 前台服务保活失败不阻塞登录尝试
    }
    val masked =
        Ipn.MaskedPrefs().apply {
          ControlURL = controlUrl
          if (authKey != null) {
            LoggedOut = false
          }
        }
    val editResult =
        try {
          api.editPrefs(masked)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          return Result.failure(e)
        }
    val prefs = editResult.getOrElse {
      return Result.failure(it)
    }
    val updatePrefs =
        prefs.copy(
            ControlURL = controlUrl,
            WantRunning = true,
            LoggedOut = if (authKey != null) false else prefs.LoggedOut,
        )
    val startResult =
        try {
          api.start(Ipn.Options(UpdatePrefs = updatePrefs, AuthKey = authKey))
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          return Result.failure(e)
        }
    startResult.getOrElse {
      return Result.failure(it)
    }
    return try {
      api.startLoginInteractive()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }
}
