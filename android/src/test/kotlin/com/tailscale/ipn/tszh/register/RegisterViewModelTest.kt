// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.register

import com.tailscale.ipn.BuildConfig
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.testutil.FakeLocalApi
import com.tailscale.ipn.tszh.testutil.FakeLoginFlow
import com.tailscale.ipn.tszh.testutil.FakeStateSource
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnLocal
import com.tailscale.ipn.ui.model.Tailcfg
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RegisterViewModelTest {
  private val defaultServer = BuildConfig.TSZH_DEFAULT_CONTROL_SERVER
  private val profileServer = "https://profile.example.com:13590"

  private fun profile(controlUrl: String?): IpnLocal.LoginProfile =
      IpnLocal.LoginProfile(
          ID = "p1",
          Name = "profile",
          Key = "key",
          UserProfile = Tailcfg.UserProfile(),
          LocalUserID = "u1",
          ControlURL = controlUrl,
      )

  private class Harness(
      val source: FakeStateSource,
      val api: FakeLocalApi,
      val flow: FakeLoginFlow,
      val vm: RegisterViewModel,
      val effects: MutableList<RegisterEffect>,
  )

  private fun TestScope.create(
      state: Ipn.State = Ipn.State.NeedsLogin,
      profileResult: Result<IpnLocal.LoginProfile>? =
          Result.success(profile("https://profile.example.com:13590")),
      prefsUrl: String? = null,
  ): Harness {
    val source = FakeStateSource(state)
    source.prefs.value = Ipn.Prefs(ControlURL = prefsUrl ?: "")
    source.profileResult = profileResult
    val api = FakeLocalApi()
    val flow = FakeLoginFlow()
    val vm = RegisterViewModel(source, api, flow, backgroundScope, defaultServer)
    val effects = mutableListOf<RegisterEffect>()
    backgroundScope.launch { vm.effects.collect { effects += it } }
    runCurrent()
    return Harness(source, api, flow, vm, effects)
  }

  @Test
  fun registeredStatesDisableRegisterAndShowHint() = runTest {
    for (state in listOf(Ipn.State.Running, Ipn.State.Stopped)) {
      val h = create(state = state)
      val ui = h.vm.ui.value
      assertFalse("state=$state", ui.canRegister)
      assertEquals("state=$state", "已注册。换服务器或重新注册，请先「退出登录」。", ui.message)
      assertTrue("state=$state", ui.canLogout)
    }
  }

  @Test
  fun registeredWithoutValidServerCannotLogout() = runTest {
    val h = create(state = Ipn.State.Running, profileResult = null)
    val ui = h.vm.ui.value
    assertNull(ui.actualServer)
    assertFalse(ui.canLogout)
    assertEquals("已注册。换服务器或重新注册，请先「退出登录」。", ui.message)
  }

  @Test
  fun needsMachineAuthShowsApprovalHint() = runTest {
    val h = create(state = Ipn.State.NeedsMachineAuth)
    val ui = h.vm.ui.value
    assertFalse(ui.canRegister)
    assertEquals("等待管理员审批。", ui.message)
    assertTrue(ui.canLogout)
  }

  @Test
  fun needsLoginAllowsRegisterAndLogout() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    val ui = h.vm.ui.value
    assertTrue(ui.canRegister)
    assertTrue(ui.canLogout)
    assertEquals("", ui.message)
  }

  @Test
  fun noState_disablesRegisterWithUnknownHint() = runTest {
    val h = create(state = Ipn.State.NoState)
    val ui = h.vm.ui.value
    assertFalse(ui.canRegister)
    assertFalse(ui.canLogout)
    assertEquals("状态读取失败，请刷新。", ui.message)
    h.vm.onAuthKeyChanged("headscale-key123")
    h.vm.startAuthKeyRegister()
    h.vm.startBrowserRegister()
    runCurrent()
    assertTrue(h.flow.calls.isEmpty())
    assertFalse(h.vm.ui.value.busy)
  }

  @Test
  fun unknownActualServerShowsUnknownAndDisablesLogout() = runTest {
    val noProfile = create(state = Ipn.State.NeedsLogin, profileResult = null)
    assertNull(noProfile.vm.ui.value.actualServer)
    assertEquals(ServerType.UNKNOWN, noProfile.vm.ui.value.serverType)
    assertFalse(noProfile.vm.ui.value.canLogout)

    val invalidProfile =
        create(
            state = Ipn.State.NeedsLogin,
            profileResult = Result.success(profile("http://invalid.example.com")),
        )
    assertNull(invalidProfile.vm.ui.value.actualServer)
    assertEquals(ServerType.UNKNOWN, invalidProfile.vm.ui.value.serverType)

    val invalidPrefs =
        create(state = Ipn.State.NeedsLogin, profileResult = null, prefsUrl = "https://u@h")
    assertNull(invalidPrefs.vm.ui.value.actualServer)
    assertEquals(ServerType.UNKNOWN, invalidPrefs.vm.ui.value.serverType)
  }

  @Test
  fun serverTypeDetection() = runTest {
    val official =
        create(profileResult = Result.success(profile("https://controlplane.tailscale.com")))
    assertEquals(ServerType.OFFICIAL, official.vm.ui.value.serverType)
    val subOfficial = create(profileResult = Result.success(profile("https://x.tailscale.com")))
    assertEquals(ServerType.OFFICIAL, subOfficial.vm.ui.value.serverType)
    val headscale = create(profileResult = Result.success(profile(profileServer)))
    assertEquals(ServerType.HEADSCALE, headscale.vm.ui.value.serverType)
    val unknown = create(profileResult = null)
    assertEquals(ServerType.UNKNOWN, unknown.vm.ui.value.serverType)
  }

  @Test
  fun actualServerFallsBackToPrefsWhenProfileUnavailable() = runTest {
    val h = create(profileResult = null, prefsUrl = "https://prefs.example.com:13590")
    assertEquals("https://prefs.example.com:13590", h.vm.ui.value.actualServer)
    assertEquals(ServerType.HEADSCALE, h.vm.ui.value.serverType)
  }

  @Test
  fun browserRegisterValidServerCallsFlowOnce() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.vm.onTargetServerChanged("https://headscale.example.com")
    h.vm.startBrowserRegister()
    assertTrue(h.vm.ui.value.busy)
    assertEquals("正在请求注册…", h.vm.ui.value.message)
    runCurrent()
    assertEquals(listOf("https://headscale.example.com" to null), h.flow.calls)
    assertFalse(h.vm.ui.value.busy)
    assertEquals("在浏览器登录后，回到本页。", h.vm.ui.value.message)
    assertTrue(h.vm.ui.value.canRegister)
  }

  @Test
  fun browserRegisterInvalidServerRejectedWithoutCall() = runTest {
    val bad = listOf("http://h", "https://u:p@h", "https://h/?a=1", "https://h/#x", "not a url")
    for (server in bad) {
      val h = create(state = Ipn.State.NeedsLogin)
      h.vm.onTargetServerChanged(server)
      h.vm.startBrowserRegister()
      runCurrent()
      assertTrue("server=$server", h.flow.calls.isEmpty())
      assertEquals("server=$server", "请输入有效的 https 服务器地址", h.vm.ui.value.message)
      assertFalse("server=$server", h.vm.ui.value.busy)
    }
  }

  @Test
  fun browserRegisterFailureShowsFixedMessageNoRetry() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.flow.handler = { _, _ -> Result.failure(RuntimeException("boom")) }
    h.vm.startBrowserRegister()
    runCurrent()
    assertEquals(1, h.flow.calls.size)
    assertFalse(h.vm.ui.value.busy)
    assertEquals("注册失败，请刷新状态后重试。", h.vm.ui.value.message)
    advanceTimeBy(30_000)
    runCurrent()
    assertEquals(1, h.flow.calls.size)
  }

  @Test
  fun browserRegisterAutoOpensAuthUrlWhenItArrivesLater() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    val url = "$profileServer/a/xyz"
    h.vm.startBrowserRegister()
    runCurrent()
    assertTrue(h.effects.isEmpty())
    // 登录链接由 IPN 总线异步到达后，自动打开一次
    h.source.browseToUrl.value = url
    runCurrent()
    assertEquals(listOf(RegisterEffect.OpenUrl(url)), h.effects)
    // 后续状态刷新不重复自动弹出；仍可手动「打开登录页」
    h.vm.onTargetServerChanged("https://profile.example.com:13590")
    runCurrent()
    assertEquals(1, h.effects.size)
    h.vm.openAuthUrl()
    runCurrent()
    assertEquals(2, h.effects.size)
  }

  @Test
  fun browserRegisterAutoOpensExistingAuthUrlOnSuccess() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    val url = "$profileServer/a/xyz"
    h.source.browseToUrl.value = url
    runCurrent()
    assertTrue(h.effects.isEmpty())
    h.vm.startBrowserRegister()
    runCurrent()
    assertEquals(listOf(RegisterEffect.OpenUrl(url)), h.effects)
  }

  @Test
  fun authUrlAcceptedAndOpenEmitsEffect() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    val url = "$profileServer/a/xyz?x=1"
    h.source.browseToUrl.value = url
    runCurrent()
    assertEquals(url, h.vm.ui.value.authUrl)
    h.vm.openAuthUrl()
    runCurrent()
    assertEquals(listOf(RegisterEffect.OpenUrl(url)), h.effects)
  }

  @Test
  fun adversarialAuthUrlRejectedAndNoEffect() = runTest {
    val bad =
        listOf(
            "http://profile.example.com:13590/a",
            "https://evil.example.com/a",
            "https://profile.example.com:13590.evil.example/a",
            "https://user@profile.example.com:13590/a",
            "https://profile.example.com:13590@evil.example/a",
            "https://profile.example.com:13590\\@evil.example/a",
            "https://profile.example.com/a", // 缺端口：authority 与允许集合不一致
            "https://profile.example.com:13591/a",
            "javascript:alert(1)",
        )
    val h = create(state = Ipn.State.NeedsLogin)
    for (url in bad) {
      h.source.browseToUrl.value = url
      runCurrent()
      assertNull("url=$url", h.vm.ui.value.authUrl)
      h.vm.openAuthUrl()
      runCurrent()
    }
    h.vm.openAuthUrl()
    runCurrent()
    assertTrue(h.effects.isEmpty())
  }

  @Test
  fun stateTransitionsUpdateMessagesAndClearAuthUrl() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.source.browseToUrl.value = "$profileServer/a/xyz"
    runCurrent()
    assertNotNull(h.vm.ui.value.authUrl)
    h.vm.startBrowserRegister()
    runCurrent()
    assertEquals("在浏览器登录后，回到本页。", h.vm.ui.value.message)

    h.source.state.value = Ipn.State.NeedsMachineAuth
    runCurrent()
    assertEquals("等待管理员审批。", h.vm.ui.value.message)
    assertNull(h.vm.ui.value.authUrl)

    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertEquals("已注册。换服务器或重新注册，请先「退出登录」。", h.vm.ui.value.message)
    assertNull(h.vm.ui.value.authUrl)
  }

  @Test
  fun authKeyRegisterSuccessSendsKeyOnlyToFlowAndClearsInput() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.vm.onAuthKeyChanged("headscale-key123")
    assertEquals("headscale-key123", h.vm.ui.value.authKey)
    h.vm.startAuthKeyRegister()
    assertEquals("", h.vm.ui.value.authKey)
    assertTrue(h.vm.ui.value.busy)
    runCurrent()
    assertEquals(listOf(defaultServer to "headscale-key123"), h.flow.calls)
    // 登录调用返回后仍在等后端离开「未登录」：输入框/按钮保持禁用
    assertTrue(h.vm.ui.value.busy)
    assertFalse(h.vm.ui.value.canRegister)
    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertFalse(h.vm.ui.value.busy)
    assertEquals("", h.vm.ui.value.authKey)
    assertEquals("已注册。换服务器或重新注册，请先「退出登录」。", h.vm.ui.value.message)
    assertTrue(h.api.calls.isEmpty())
  }

  @Test
  fun authKeyRegisterStaysBusyWhileBackendStaysInNeedsLogin() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.vm.onAuthKeyChanged("headscale-bad")
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertTrue(h.vm.ui.value.busy)
    advanceTimeBy(RegisterViewModel.REGISTER_ACCEPT_MS - 1)
    runCurrent()
    assertTrue(h.vm.ui.value.busy)
    // 等满上限仍是未登录（上游登录被拒只在后台重试、不推进状态机）：接入码无效或连不上服务器；可重试
    advanceTimeBy(1)
    runCurrent()
    assertFalse(h.vm.ui.value.busy)
    assertEquals(TszhStrings.REG_MSG_REGISTER_REJECTED, h.vm.ui.value.message)
    assertTrue(h.vm.ui.value.canRegister)
  }

  @Test
  fun authKeyRegisterReachingStartingIsAcceptedAndShowsConnecting() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.flow.handler = { _, _ ->
      h.source.state.value = Ipn.State.Starting
      Result.success(Unit)
    }
    h.vm.onAuthKeyChanged("headscale-key123")
    h.vm.startAuthKeyRegister()
    runCurrent()
    // 离开「未登录」= 接入码已被接受；Starting 表示已注册但尚无活跃连接
    assertFalse(h.vm.ui.value.busy)
    assertEquals(TszhStrings.REG_MSG_WAIT_CONNECT, h.vm.ui.value.message)
    assertFalse(h.vm.ui.value.canRegister)
    // 长时间停在 Starting 也不放行重复提交（一次性接入码已用掉）
    advanceTimeBy(RegisterViewModel.REGISTER_ACCEPT_MS * 3)
    runCurrent()
    assertFalse(h.vm.ui.value.canRegister)
    assertEquals(TszhStrings.REG_MSG_WAIT_CONNECT, h.vm.ui.value.message)

    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertEquals("已注册。换服务器或重新注册，请先「退出登录」。", h.vm.ui.value.message)
    assertFalse(h.vm.ui.value.canRegister)
  }

  @Test
  fun authKeyRegisterIgnoresTransientUnknownAndStoppingWhileWaiting() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.flow.handler = { _, _ ->
      h.source.state.value = Ipn.State.NoState
      Result.success(Unit)
    }
    h.vm.onAuthKeyChanged("headscale-key123")
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertTrue(h.vm.ui.value.busy)
    h.source.state.value = Ipn.State.Stopping
    runCurrent()
    assertTrue(h.vm.ui.value.busy)
    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertFalse(h.vm.ui.value.busy)
    assertEquals("已注册。换服务器或重新注册，请先「退出登录」。", h.vm.ui.value.message)
  }

  @Test
  fun authKeyRegisterSuccessInMachineAuthOrStopped() = runTest {
    for (successState in listOf(Ipn.State.NeedsMachineAuth, Ipn.State.Stopped)) {
      val h = create(state = Ipn.State.NeedsLogin)
      h.flow.handler = { _, _ ->
        h.source.state.value = successState
        Result.success(Unit)
      }
      h.vm.onAuthKeyChanged("key")
      h.vm.startAuthKeyRegister()
      runCurrent()
      assertFalse("state=$successState", h.vm.ui.value.busy)
      assertFalse("state=$successState", h.vm.ui.value.canRegister)
      assertEquals(
          "state=$successState",
          if (successState == Ipn.State.NeedsMachineAuth) "等待管理员审批。" else "已注册。换服务器或重新注册，请先「退出登录」。",
          h.vm.ui.value.message,
      )
    }
  }

  @Test
  fun authKeyRegisterLateAcceptAfterTimeoutSelfCorrects() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.vm.onAuthKeyChanged("headscale-key123")
    h.vm.startAuthKeyRegister()
    runCurrent()
    advanceTimeBy(RegisterViewModel.REGISTER_ACCEPT_MS)
    runCurrent()
    assertEquals(TszhStrings.REG_MSG_REGISTER_REJECTED, h.vm.ui.value.message)
    assertTrue(h.vm.ui.value.canRegister)
    // 慢网络下后端随后才被接受：状态推送自动纠正提示并禁止重复提交
    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertEquals("已注册。换服务器或重新注册，请先「退出登录」。", h.vm.ui.value.message)
    assertFalse(h.vm.ui.value.canRegister)
  }

  @Test
  fun authKeyLoginCallTimesOutAndReenablesInput() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.flow.delayMs = RegisterViewModel.LOGIN_CALL_TIMEOUT_MS + 1_000
    h.vm.onAuthKeyChanged("headscale-key123")
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertTrue(h.vm.ui.value.busy)

    advanceTimeBy(RegisterViewModel.LOGIN_CALL_TIMEOUT_MS)
    runCurrent()
    assertFalse(h.vm.ui.value.busy)
    assertEquals(TszhStrings.REG_MSG_REGISTER_FAILED, h.vm.ui.value.message)
    assertTrue(h.vm.ui.value.canRegister)
  }

  @Test
  fun browserRegisterLoginCallTimesOut() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.flow.delayMs = RegisterViewModel.LOGIN_CALL_TIMEOUT_MS + 1_000
    h.vm.startBrowserRegister()
    runCurrent()
    assertTrue(h.vm.ui.value.busy)
    advanceTimeBy(RegisterViewModel.LOGIN_CALL_TIMEOUT_MS)
    runCurrent()
    assertFalse(h.vm.ui.value.busy)
    assertEquals(TszhStrings.REG_MSG_REGISTER_FAILED, h.vm.ui.value.message)
  }

  @Test
  fun onLeaveDoesNotCancelPendingRegistrationWait() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.vm.onAuthKeyChanged("headscale-key123")
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertTrue(h.vm.ui.value.busy)

    h.vm.onLeave()
    assertEquals("", h.vm.ui.value.authKey)
    // 离页不打断等待（旋转屏幕/切子页签都会触发 onLeave）；等待有上限，结束后回到页面能看到结果
    assertTrue(h.vm.ui.value.busy)
    h.source.state.value = Ipn.State.Running
    runCurrent()
    assertFalse(h.vm.ui.value.busy)
    assertEquals("已注册。换服务器或重新注册，请先「退出登录」。", h.vm.ui.value.message)
  }

  @Test
  fun authKeyValidationErrorsDoNotCallFlow() = runTest {
    // empty
    var h = create(state = Ipn.State.NeedsLogin)
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertTrue(h.flow.calls.isEmpty())
    assertEquals("请输入接入码", h.vm.ui.value.message)

    // invalid server
    h = create(state = Ipn.State.NeedsLogin)
    h.vm.onTargetServerChanged("http://bad")
    h.vm.onAuthKeyChanged("k")
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertTrue(h.flow.calls.isEmpty())
    assertEquals("请输入有效的 https 服务器地址", h.vm.ui.value.message)

    // too long
    h = create(state = Ipn.State.NeedsLogin)
    val longKey = "k".repeat(2049)
    h.vm.onAuthKeyChanged(longKey)
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertTrue(h.flow.calls.isEmpty())
    assertEquals("接入码过长（最多 2048 字符）", h.vm.ui.value.message)
    assertEquals("", h.vm.ui.value.authKey)

    // request too large (2048 key + long valid server)
    h = create(state = Ipn.State.NeedsLogin)
    val longServer = "https://" + "a".repeat(2019) // 2027 chars → body 4097 bytes
    h.vm.onTargetServerChanged(longServer)
    h.vm.onAuthKeyChanged("k".repeat(2048))
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertTrue(h.flow.calls.isEmpty())
    assertEquals("内容过长，请缩短服务器地址或接入码", h.vm.ui.value.message)
  }

  @Test
  fun authKeyFailureClearsKeyAndShowsFixedMessage() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.flow.handler = { _, _ -> Result.failure(RuntimeException("bad key")) }
    h.vm.onAuthKeyChanged("headscale-bad")
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertEquals(1, h.flow.calls.size)
    assertEquals("", h.vm.ui.value.authKey)
    assertEquals("注册失败，请刷新状态后重试。", h.vm.ui.value.message)
  }

  @Test
  fun authKeyIsNeverExposedInUiOrSideChannels() = runTest {
    val key = "headscale-supersecret-xyz"
    val h = create(state = Ipn.State.NeedsLogin)
    h.flow.delayMs = 1_000
    h.vm.onAuthKeyChanged(key)
    h.vm.startAuthKeyRegister()
    assertFalse(h.vm.ui.value.toString().contains(key))
    assertEquals("", h.vm.ui.value.authKey)
    runCurrent()
    advanceTimeBy(1_000)
    runCurrent()
    assertTrue(h.api.calls.isEmpty())
    assertTrue(h.effects.none { it.toString().contains(key) })
    assertFalse(h.vm.ui.value.toString().contains(key))
    assertFalse((h.source.prefs.value?.ControlURL ?: "").contains(key))
  }

  @Test
  fun unicodeRequestSizeBoundary() = runTest {
    val emoji = "\uD83D\uDE00"
    val server = "https://h"
    val h = create(state = Ipn.State.NeedsLogin)
    h.vm.onTargetServerChanged(server)
    h.vm.onAuthKeyChanged(emoji.repeat(1017)) // 2034 chars, 4068 bytes → 4099 > 4096
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertTrue(h.flow.calls.isEmpty())
    assertEquals("内容过长，请缩短服务器地址或接入码", h.vm.ui.value.message)

    h.vm.onAuthKeyChanged(emoji.repeat(1016)) // 2032 chars, 4064 bytes → 4095 ≤ 4096
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertEquals(1, h.flow.calls.size)
    assertEquals(server, h.flow.calls[0].first)
    assertEquals(emoji.repeat(1016), h.flow.calls[0].second)
  }

  @Test
  fun onLeaveClearsAuthKeyAndPendingLogoutConfirm() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.vm.onAuthKeyChanged("abc")
    h.vm.requestLogout()
    assertNotNull(h.vm.ui.value.logoutConfirmServer)
    h.vm.onLeave()
    assertEquals("", h.vm.ui.value.authKey)
    assertNull(h.vm.ui.value.logoutConfirmServer)
  }

  @Test
  fun logoutCancelDoesNotCallApi() = runTest {
    val h = create(state = Ipn.State.Running)
    h.vm.requestLogout()
    assertEquals(profileServer, h.vm.ui.value.logoutConfirmServer)
    h.vm.cancelLogout()
    assertNull(h.vm.ui.value.logoutConfirmServer)
    assertTrue(h.api.calls.isEmpty())
  }

  @Test
  fun requestLogoutIgnoredWhenCannotLogout() = runTest {
    val h = create(state = Ipn.State.NeedsLogin, profileResult = null)
    assertFalse(h.vm.ui.value.canLogout)
    h.vm.requestLogout()
    assertNull(h.vm.ui.value.logoutConfirmServer)
  }

  @Test
  fun logoutConfirmSuccessCallsApiAndClearsSecrets() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.source.browseToUrl.value = "$profileServer/a/xyz"
    h.vm.onAuthKeyChanged("secretkey")
    runCurrent()
    assertNotNull(h.vm.ui.value.authUrl)

    h.vm.requestLogout()
    val expected = h.vm.ui.value.logoutConfirmServer!!
    assertEquals(profileServer, expected)
    h.vm.confirmLogout(expected)
    assertTrue(h.vm.ui.value.busy)
    runCurrent()
    assertEquals(listOf("logout"), h.api.calls)
    assertFalse(h.vm.ui.value.busy)
    assertEquals("已退出登录。", h.vm.ui.value.message)
    assertNull(h.vm.ui.value.authUrl)
    assertEquals("", h.vm.ui.value.authKey)
  }

  @Test
  fun logoutConfirmWithChangedServerDoesNotCallApi() = runTest {
    val h = create(state = Ipn.State.Running)
    h.vm.requestLogout()
    val oldExpected = h.vm.ui.value.logoutConfirmServer!!
    assertEquals(profileServer, oldExpected)

    // 服务器信息变化（profile 更新）
    val newServer = "https://new.example.com:13590"
    h.source.profileResult = Result.success(profile(newServer))
    h.vm.refreshStatus()
    runCurrent()
    assertEquals(newServer, h.vm.ui.value.actualServer)
    assertNull(h.vm.ui.value.logoutConfirmServer)

    h.vm.confirmLogout(oldExpected)
    runCurrent()
    assertTrue(h.api.calls.isEmpty())
    assertEquals("服务器已变化，请刷新后重试。", h.vm.ui.value.message)
  }

  @Test
  fun logoutFailureShowsFixedMessageNoRetry() = runTest {
    val h = create(state = Ipn.State.Running)
    h.api.logoutResult = Result.failure(RuntimeException("boom"))
    h.vm.requestLogout()
    val expected = h.vm.ui.value.logoutConfirmServer!!
    h.vm.confirmLogout(expected)
    runCurrent()
    assertEquals(1, h.api.calls.count { it == "logout" })
    assertEquals("退出失败，请刷新状态后重试。", h.vm.ui.value.message)
    advanceTimeBy(30_000)
    runCurrent()
    assertEquals(1, h.api.calls.count { it == "logout" })
  }

  @Test
  fun logoutCallTimesOutAndReenablesInput() = runTest {
    val h = create(state = Ipn.State.Running)
    h.api.logoutDelayMs = RegisterViewModel.LOGOUT_CALL_TIMEOUT_MS + 1_000
    h.vm.requestLogout()
    val expected = h.vm.ui.value.logoutConfirmServer!!
    h.vm.confirmLogout(expected)
    runCurrent()
    assertTrue(h.vm.ui.value.busy)
    advanceTimeBy(RegisterViewModel.LOGOUT_CALL_TIMEOUT_MS)
    runCurrent()
    assertFalse(h.vm.ui.value.busy)
    assertEquals(TszhStrings.REG_MSG_LOGOUT_FAILED, h.vm.ui.value.message)
  }

  @Test
  fun busyMutexIgnoresConcurrentActions() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.flow.delayMs = 1_000
    h.vm.startBrowserRegister()
    assertTrue(h.vm.ui.value.busy)
    h.vm.startBrowserRegister()
    h.vm.startAuthKeyRegister()
    h.vm.refreshStatus()
    h.vm.requestLogout()
    runCurrent()
    assertEquals(1, h.flow.calls.size)
    assertEquals(0, h.source.refreshCalls)
    assertTrue(h.api.calls.isEmpty())
    advanceTimeBy(1_000)
    runCurrent()
    assertEquals(1, h.flow.calls.size)
    assertFalse(h.vm.ui.value.busy)
  }

  @Test
  fun initialDisplayAndNoWritesOnOpen() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    assertEquals(defaultServer, h.vm.ui.value.targetServer)
    assertTrue(h.api.calls.isEmpty())
    assertTrue(h.flow.calls.isEmpty())
    advanceTimeBy(60_000)
    runCurrent()
    assertTrue(h.api.calls.isEmpty())
    assertTrue(h.flow.calls.isEmpty())
  }

  @Test
  fun registeredNetworkBlocksRegisteringToAnotherServer() = runTest {
    val h = create(state = Ipn.State.Running)
    h.vm.onTargetServerChanged("https://other.example.com")
    h.vm.onAuthKeyChanged("key")
    h.vm.startBrowserRegister()
    h.vm.startAuthKeyRegister()
    runCurrent()
    assertTrue(h.flow.calls.isEmpty())
    assertTrue(h.api.calls.isEmpty())
    assertFalse(h.vm.ui.value.busy)
  }

  @Test
  fun refreshStatusCallsOnceAndNoPolling() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.vm.refreshStatus()
    runCurrent()
    assertEquals(1, h.source.refreshCalls)
    advanceTimeBy(60_000)
    runCurrent()
    assertEquals(1, h.source.refreshCalls)
  }

  @Test
  fun clearAuthKeyOnlyClearsInput() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.vm.onAuthKeyChanged("abc")
    h.vm.clearAuthKey()
    assertEquals("", h.vm.ui.value.authKey)
    assertNull(h.vm.ui.value.logoutConfirmServer)
  }

  @Test
  fun renewBrowserLoginClearsStaleLinkAndAutoOpensFreshOne() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    val old = "$profileServer/a/old"
    h.source.browseToUrl.value = old
    runCurrent()
    assertEquals(old, h.vm.ui.value.authUrl)

    h.vm.renewBrowserLogin()
    runCurrent()
    assertEquals(1, h.flow.calls.size)
    assertNull(h.vm.ui.value.authUrl)
    val fresh = "$profileServer/a/new"
    h.source.browseToUrl.value = fresh
    runCurrent()
    assertEquals(fresh, h.vm.ui.value.authUrl)
    assertTrue(h.effects.contains(RegisterEffect.OpenUrl(fresh)))

    h.vm.onLeave()
    assertNull(h.vm.ui.value.authUrl)
  }

  @Test
  fun inputChangesClearLocalValidationErrors() = runTest {
    val h = create(state = Ipn.State.NeedsLogin)
    h.vm.onTargetServerChanged("http://bad")
    h.vm.startBrowserRegister()
    runCurrent()
    assertEquals("请输入有效的 https 服务器地址", h.vm.ui.value.message)
    h.vm.onTargetServerChanged("https://good.example.com")
    runCurrent()
    assertEquals("", h.vm.ui.value.message)

    h.vm.startAuthKeyRegister()
    runCurrent()
    assertEquals("请输入接入码", h.vm.ui.value.message)
    h.vm.onAuthKeyChanged("k")
    assertEquals("", h.vm.ui.value.message)
  }
}
