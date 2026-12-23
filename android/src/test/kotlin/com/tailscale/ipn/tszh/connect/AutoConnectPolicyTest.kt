// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.connect

import com.tailscale.ipn.tszh.core.BackendUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoConnectPolicyTest {
  @Test
  fun disabledAlwaysNoop() {
    for (s in BackendUiState.values()) {
      assertEquals("state=$s", AutoConnectAction.Noop, AutoConnectPolicy.decide(false, s))
    }
  }

  @Test
  fun enabledMapping() {
    assertEquals(
        AutoConnectAction.OpenRegister,
        AutoConnectPolicy.decide(true, BackendUiState.NeedsLogin),
    )
    assertEquals(
        AutoConnectAction.OpenRegister,
        AutoConnectPolicy.decide(true, BackendUiState.NeedsMachineAuth),
    )
    assertEquals(AutoConnectAction.Connect, AutoConnectPolicy.decide(true, BackendUiState.Stopped))
    for (s in
        listOf(
            BackendUiState.Running,
            BackendUiState.Starting,
            BackendUiState.Stopping,
            BackendUiState.Unknown,
            BackendUiState.InUseOtherUser,
        )) {
      assertEquals("state=$s", AutoConnectAction.Noop, AutoConnectPolicy.decide(true, s))
    }
  }
}
