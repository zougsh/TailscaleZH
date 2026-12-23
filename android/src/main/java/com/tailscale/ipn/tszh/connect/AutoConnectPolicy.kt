// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.connect

import com.tailscale.ipn.tszh.core.BackendUiState

enum class AutoConnectAction {
  Noop,
  Connect,
  OpenRegister,
}

/**
 * 启动自动连接判定（对齐 PC 版语义）：开启时 Stopped→连接；NeedsLogin/NeedsMachineAuth→打开注册页； 其余不动；关闭恒 Noop（Unknown
 * 由协调器等待初始状态后再结算，不在此判定）。
 */
object AutoConnectPolicy {
  fun decide(enabled: Boolean, state: BackendUiState): AutoConnectAction =
      when {
        !enabled -> AutoConnectAction.Noop
        state == BackendUiState.NeedsLogin || state == BackendUiState.NeedsMachineAuth ->
            AutoConnectAction.OpenRegister
        state == BackendUiState.Stopped -> AutoConnectAction.Connect
        else -> AutoConnectAction.Noop
      }
}
