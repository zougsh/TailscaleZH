// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.connect

import com.tailscale.ipn.tszh.core.BackendUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectUiStateTest {
  @Test
  fun buttonLabelsMatchBackendState() {
    assertEquals("连接", ConnectUiState(backend = BackendUiState.Stopped).buttonLabel())
    assertEquals("断开", ConnectUiState(backend = BackendUiState.Running).buttonLabel())
    assertEquals("去注册", ConnectUiState(backend = BackendUiState.NeedsLogin).buttonLabel())
    assertEquals("查看审批", ConnectUiState(backend = BackendUiState.NeedsMachineAuth).buttonLabel())
  }

  @Test
  fun busyLabelsTakePriority() {
    assertEquals(
        "正在连接…",
        ConnectUiState(backend = BackendUiState.Stopped, busy = true).buttonLabel(),
    )
    assertEquals(
        "正在断开…",
        ConnectUiState(backend = BackendUiState.Running, busy = true).buttonLabel(),
    )
  }
}
