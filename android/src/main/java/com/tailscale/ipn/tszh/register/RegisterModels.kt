// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.register

import com.tailscale.ipn.tszh.core.BackendUiState

enum class ServerType(val label: String) {
  OFFICIAL("Tailscale 官方"),
  HEADSCALE("自建 Headscale"),
  UNKNOWN("未知"),
}

data class RegisterUiState(
    val backend: BackendUiState = BackendUiState.Unknown,
    /** 仅校验通过时非空（actualServer 未知显示「未知（未核实）」，绝不显示默认 headscale 冒充实际）。 */
    val actualServer: String? = null,
    val serverType: ServerType = ServerType.UNKNOWN,
    val targetServer: String = "",
    /** 接入码仅存内存：不落盘/不入日志/不入 SavedState；提交或离页即清空。 */
    val authKey: String = "",
    val authUrl: String? = null,
    val message: String? = null,
    val busy: Boolean = false,
    val canRegister: Boolean = false,
    val canLogout: Boolean = false,
    /** 非空表示等待用户确认退出登录（值为 expectedServer，防目标错位）。 */
    val logoutConfirmServer: String? = null,
)

sealed interface RegisterEffect {
  data class OpenUrl(val url: String) : RegisterEffect
}
