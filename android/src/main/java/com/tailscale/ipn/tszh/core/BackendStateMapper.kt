// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.core

import com.tailscale.ipn.ui.model.Ipn

enum class BackendUiState {
  Unknown,
  InUseOtherUser,
  NeedsLogin,
  NeedsMachineAuth,
  Stopped,
  Starting,
  Running,
  Stopping,
}

/** 后端状态到中文界面语义的统一映射（对齐 PC 版 backendText 与注册/退出按钮权限规则）。 */
object BackendStateMapper {
  fun from(state: Ipn.State?): BackendUiState =
      when (state) {
        Ipn.State.InUseOtherUser -> BackendUiState.InUseOtherUser
        Ipn.State.NeedsLogin -> BackendUiState.NeedsLogin
        Ipn.State.NeedsMachineAuth -> BackendUiState.NeedsMachineAuth
        Ipn.State.Stopped -> BackendUiState.Stopped
        Ipn.State.Starting -> BackendUiState.Starting
        Ipn.State.Running -> BackendUiState.Running
        Ipn.State.Stopping -> BackendUiState.Stopping
        null,
        Ipn.State.NoState -> BackendUiState.Unknown
      }

  fun label(state: BackendUiState): String =
      when (state) {
        BackendUiState.Unknown -> "未知"
        BackendUiState.InUseOtherUser -> "被其他用户占用"
        BackendUiState.NeedsLogin -> "未登录"
        BackendUiState.NeedsMachineAuth -> "等待审批"
        BackendUiState.Stopped -> "已停止"
        BackendUiState.Starting -> "正在启动"
        BackendUiState.Running -> "已连接"
        BackendUiState.Stopping -> "正在断开"
      }

  /** 已注册（PC 版语义：Running 或 Stopped 视为已注册，需先退出才能重新注册）。 */
  fun isRegistered(state: BackendUiState): Boolean =
      state == BackendUiState.Running || state == BackendUiState.Stopped

  fun canRegister(state: BackendUiState): Boolean = state == BackendUiState.NeedsLogin

  fun canLogout(state: BackendUiState, actualServerValid: Boolean): Boolean =
      actualServerValid &&
          (state == BackendUiState.Running ||
              state == BackendUiState.Stopped ||
              state == BackendUiState.NeedsLogin ||
              state == BackendUiState.NeedsMachineAuth)

  fun isApprovalPending(state: BackendUiState): Boolean = state == BackendUiState.NeedsMachineAuth
}
