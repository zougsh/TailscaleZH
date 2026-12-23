// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.core

import com.tailscale.ipn.ui.model.Ipn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BackendStateMapperTest {
  @Test
  fun fromMapsAllStates() {
    assertEquals(BackendUiState.Unknown, BackendStateMapper.from(null))
    assertEquals(BackendUiState.Unknown, BackendStateMapper.from(Ipn.State.NoState))
    assertEquals(BackendUiState.InUseOtherUser, BackendStateMapper.from(Ipn.State.InUseOtherUser))
    assertEquals(BackendUiState.NeedsLogin, BackendStateMapper.from(Ipn.State.NeedsLogin))
    assertEquals(
        BackendUiState.NeedsMachineAuth,
        BackendStateMapper.from(Ipn.State.NeedsMachineAuth),
    )
    assertEquals(BackendUiState.Stopped, BackendStateMapper.from(Ipn.State.Stopped))
    assertEquals(BackendUiState.Starting, BackendStateMapper.from(Ipn.State.Starting))
    assertEquals(BackendUiState.Running, BackendStateMapper.from(Ipn.State.Running))
    assertEquals(BackendUiState.Stopping, BackendStateMapper.from(Ipn.State.Stopping))
  }

  @Test
  fun labelsAreChinese() {
    assertEquals("未知", BackendStateMapper.label(BackendUiState.Unknown))
    assertEquals("被其他用户占用", BackendStateMapper.label(BackendUiState.InUseOtherUser))
    assertEquals("未登录", BackendStateMapper.label(BackendUiState.NeedsLogin))
    assertEquals("等待审批", BackendStateMapper.label(BackendUiState.NeedsMachineAuth))
    assertEquals("已停止", BackendStateMapper.label(BackendUiState.Stopped))
    assertEquals("正在启动", BackendStateMapper.label(BackendUiState.Starting))
    assertEquals("已连接", BackendStateMapper.label(BackendUiState.Running))
    assertEquals("正在断开", BackendStateMapper.label(BackendUiState.Stopping))
  }

  @Test
  fun registeredOnlyForRunningOrStopped() {
    val registered = setOf(BackendUiState.Running, BackendUiState.Stopped)
    for (s in BackendUiState.values()) {
      assertEquals("state=$s", s in registered, BackendStateMapper.isRegistered(s))
    }
  }

  @Test
  fun canRegisterOnlyWhenNeedsLogin() {
    for (s in BackendUiState.values()) {
      assertEquals("state=$s", s == BackendUiState.NeedsLogin, BackendStateMapper.canRegister(s))
    }
  }

  @Test
  fun canLogoutMatrix() {
    val allowed =
        setOf(
            BackendUiState.Running,
            BackendUiState.Stopped,
            BackendUiState.NeedsLogin,
            BackendUiState.NeedsMachineAuth,
        )
    for (s in BackendUiState.values()) {
      assertEquals("state=$s valid", s in allowed, BackendStateMapper.canLogout(s, true))
      assertFalse("state=$s invalid", BackendStateMapper.canLogout(s, false))
    }
  }

  @Test
  fun approvalPendingOnlyNeedsMachineAuth() {
    for (s in BackendUiState.values()) {
      assertEquals(s == BackendUiState.NeedsMachineAuth, BackendStateMapper.isApprovalPending(s))
    }
  }
}
