// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.testutil

import com.tailscale.ipn.tszh.register.LoginFlowPort
import kotlinx.coroutines.delay

class FakeLoginFlow : LoginFlowPort {
  val calls = mutableListOf<Pair<String, String?>>()
  var delayMs = 0L
  var handler: (String, String?) -> Result<Unit> = { _, _ -> Result.success(Unit) }

  override suspend fun login(controlUrl: String, authKey: String?): Result<Unit> {
    calls += controlUrl to authKey
    if (delayMs > 0) delay(delayMs)
    return handler(controlUrl, authKey)
  }
}
