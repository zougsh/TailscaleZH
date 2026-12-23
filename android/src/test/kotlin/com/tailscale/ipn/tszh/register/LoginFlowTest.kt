// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.register

import com.tailscale.ipn.tszh.testutil.FakeLocalApi
import com.tailscale.ipn.ui.model.Ipn
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginFlowTest {
  private val server = "https://headscale.example.com:13590"

  @Test
  fun browserLoginRunsThreeStepSequence() = runTest {
    val api = FakeLocalApi()
    api.prefsResult = Result.success(Ipn.Prefs(ControlURL = "", LoggedOut = true))
    api.editPrefsResult = { Result.success(Ipn.Prefs(ControlURL = server, LoggedOut = true)) }
    var beforeCalls = 0
    val flow = OfficialLoginFlow(api) { beforeCalls++ }
    val result = flow.login(server, authKey = null)
    assertTrue(result.isSuccess)
    assertEquals(1, beforeCalls)
    assertEquals(listOf("editPrefs", "start", "startLoginInteractive"), api.calls)

    val edit = api.editPrefsRequests[0]
    assertEquals(server, edit.ControlURL)
    assertEquals(true, edit.ControlURLSet)
    assertNull(edit.LoggedOutSet)
    assertNull(edit.WantRunning)

    val options = api.startRequests[0]
    assertNull(options.AuthKey)
    val update = options.UpdatePrefs!!
    assertEquals(server, update.ControlURL)
    assertTrue(update.WantRunning)
    // browser 流程不改写 LoggedOut（沿用 editPrefs 返回的 prefs）
    assertTrue(update.LoggedOut)
  }

  @Test
  fun authKeyLoginSetsLoggedOutFalseAndPassesKeyOnlyToStart() = runTest {
    val api = FakeLocalApi()
    api.prefsResult =
        Result.success(Ipn.Prefs(ControlURL = "https://old.example.com", LoggedOut = true))
    val flow = OfficialLoginFlow(api)
    val result = flow.login(server, authKey = "headscale-abc123")
    assertTrue(result.isSuccess)
    assertEquals(listOf("editPrefs", "start", "startLoginInteractive"), api.calls)

    val edit = api.editPrefsRequests[0]
    assertEquals(server, edit.ControlURL)
    assertEquals(false, edit.LoggedOut)
    assertEquals(true, edit.LoggedOutSet)

    val options = api.startRequests[0]
    assertEquals("headscale-abc123", options.AuthKey)
    val update = options.UpdatePrefs!!
    assertEquals(server, update.ControlURL)
    assertEquals(false, update.LoggedOut)
    assertTrue(update.WantRunning)
  }

  @Test
  fun editPrefsFailureShortCircuits() = runTest {
    val api = FakeLocalApi()
    api.editPrefsResult = { Result.failure(RuntimeException("edit boom")) }
    val result = OfficialLoginFlow(api).login(server, authKey = "k")
    assertTrue(result.isFailure)
    assertEquals(listOf("editPrefs"), api.calls)
  }

  @Test
  fun startFailureShortCircuits() = runTest {
    val api = FakeLocalApi()
    api.startResult = { Result.failure(RuntimeException("start boom")) }
    val result = OfficialLoginFlow(api).login(server, authKey = "k")
    assertTrue(result.isFailure)
    assertEquals(listOf("editPrefs", "start"), api.calls)
  }

  @Test
  fun startLoginInteractiveFailurePropagates() = runTest {
    val api = FakeLocalApi()
    api.startLoginInteractiveResult = Result.failure(RuntimeException("interactive boom"))
    val result = OfficialLoginFlow(api).login(server, authKey = null)
    assertTrue(result.isFailure)
    assertEquals(listOf("editPrefs", "start", "startLoginInteractive"), api.calls)
  }

  @Test
  fun beforeLoginExceptionDoesNotFailLogin() = runTest {
    val api = FakeLocalApi()
    val flow = OfficialLoginFlow(api) { throw RuntimeException("service unavailable") }
    val result = flow.login(server, authKey = null)
    assertTrue(result.isSuccess)
    assertEquals(3, api.calls.size)
  }

  @Test
  fun defaultTargetIsUsedWhenNoAuthKeyAndControlUrlNotInPrefs() = runTest {
    val api = FakeLocalApi()
    api.prefsResult = Result.success(Ipn.Prefs())
    val flow = OfficialLoginFlow(api)
    flow.login(server, null)
    val options = api.startRequests[0]
    assertEquals(server, options.UpdatePrefs?.ControlURL)
    assertEquals(server, api.editPrefsRequests[0].ControlURL)
  }
}
