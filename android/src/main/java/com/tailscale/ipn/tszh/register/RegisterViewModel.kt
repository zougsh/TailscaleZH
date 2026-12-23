// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.register

import com.tailscale.ipn.BuildConfig
import com.tailscale.ipn.tszh.core.AccessKeyCheck
import com.tailscale.ipn.tszh.core.AccessKeyValidator
import com.tailscale.ipn.tszh.core.AuthUrlPolicy
import com.tailscale.ipn.tszh.core.BackendStateMapper
import com.tailscale.ipn.tszh.core.BackendUiState
import com.tailscale.ipn.tszh.core.ServerUrlPolicy
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.data.LocalApiPort
import com.tailscale.ipn.tszh.data.StateSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 注册配置 VM（对齐 PC 版 1.2.4 注册/退出语义）：
 * - 实际服务器来自 currentProfile（校验后）回退 prefs；未知时不拿默认 headscale 冒充；
 * - 已注册（Running/Stopped）禁止注册；NeedsMachineAuth 显示等待审批提示；
 * - 注册/退出统一走 LoginFlowPort / api.logout；操作互斥；不自动重试；
 * - 接入码仅内存、提交即清空、不写日志；退出登录需二次确认并校验 expectedServer；
 * - 无定时轮询（状态来自 IPN bus 推送；刷新按钮手动触发一次）。
 */
class RegisterViewModel(
    private val stateSource: StateSource,
    private val api: LocalApiPort,
    private val loginFlow: LoginFlowPort,
    private val scope: CoroutineScope,
    defaultTargetServer: String = BuildConfig.TSZH_DEFAULT_CONTROL_SERVER,
) {
  private val _ui = MutableStateFlow(RegisterUiState(targetServer = defaultTargetServer))
  val ui: StateFlow<RegisterUiState> = _ui.asStateFlow()

  private val _effects = MutableSharedFlow<RegisterEffect>(extraBufferCapacity = 8)
  val effects: SharedFlow<RegisterEffect> = _effects.asSharedFlow()

  private var profileControlUrl: String? = null
  private var browseRaw: String? = null
  private var customMessage: String? = null
  private var logoutExpectedServer: String? = null
  private var lastBackend: BackendUiState = BackendUiState.Unknown
  private var autoOpenBrowser = false

  init {
    scope.launch {
      stateSource.state.collect { state ->
        val backend = BackendStateMapper.from(state)
        val changed = backend != lastBackend
        lastBackend = backend
        if (
            changed &&
                (backend == BackendUiState.Running ||
                    backend == BackendUiState.Stopped ||
                    backend == BackendUiState.NeedsMachineAuth)
        ) {
          customMessage = null
        }
        _ui.update { it.copy(backend = backend) }
        refreshDerived()
        if (backend != BackendUiState.Unknown) {
          scope.launch { refreshProfile() }
        }
      }
    }
    scope.launch { stateSource.prefs.collect { refreshDerived() } }
    scope.launch {
      stateSource.browseToUrl.collect { raw ->
        browseRaw = raw
        refreshDerived()
        maybeAutoOpenBrowser()
      }
    }
    scope.launch { refreshProfile() }
  }

  fun onTargetServerChanged(value: String) {
    _ui.update { it.copy(targetServer = value) }
    if (!_ui.value.busy) customMessage = null
    refreshDerived()
  }

  fun onAuthKeyChanged(value: String) {
    _ui.update { it.copy(authKey = value) }
    if (!_ui.value.busy) customMessage = null
    refreshDerived()
  }

  fun clearAuthKey() {
    _ui.update { it.copy(authKey = "") }
  }

  /** 离开注册页签：清空接入码与本地缓存的旧登录链接、未确认的退出登录；进行中的注册等待有超时上限，离开不打断。 */
  fun onLeave() {
    logoutExpectedServer = null
    autoOpenBrowser = false
    browseRaw = null
    _ui.update { it.copy(authKey = "", logoutConfirmServer = null) }
    refreshDerived()
  }

  fun refreshStatus() {
    if (_ui.value.busy) return
    scope.launch {
      try {
        stateSource.refreshOnce()
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        // 只读刷新失败保留现状
      }
      refreshProfile()
    }
  }

  fun openAuthUrl() {
    val url = _ui.value.authUrl ?: return
    _effects.tryEmit(RegisterEffect.OpenUrl(url))
  }

  fun startBrowserRegister() {
    val ui = _ui.value
    if (!ui.canRegister || ui.busy) return
    val server = ServerUrlPolicy.normalizeAndValidate(ui.targetServer)
    if (server == null) {
      customMessage = TszhStrings.REG_INVALID_SERVER
      refreshDerived()
      return
    }
    beginBrowserLogin(server)
  }

  /** 登录链接过期/失效后重新向后台请求（丢弃本地缓存的旧链接）。 */
  fun renewBrowserLogin() {
    val ui = _ui.value
    if (!ui.canRegister || ui.busy) return
    val server = ServerUrlPolicy.normalizeAndValidate(ui.targetServer)
    if (server == null) {
      customMessage = TszhStrings.REG_INVALID_SERVER
      refreshDerived()
      return
    }
    browseRaw = null
    refreshDerived()
    beginBrowserLogin(server)
  }

  private fun beginBrowserLogin(server: String) {
    autoOpenBrowser = true
    startOp(
        progress = TszhStrings.REG_PROGRESS_REGISTER,
        op = { loginWithTimeout(controlUrl = server, authKey = null) },
        onSuccess = {
          customMessage =
              when (_ui.value.backend) {
                BackendUiState.NeedsLogin -> TszhStrings.REG_MSG_WAIT_LOGIN
                BackendUiState.NeedsMachineAuth -> TszhStrings.REG_MSG_APPROVAL
                else -> null
              }
          maybeAutoOpenBrowser()
        },
        failureMessage = TszhStrings.REG_MSG_REGISTER_FAILED,
    )
  }

  fun startAuthKeyRegister() {
    val ui = _ui.value
    if (!ui.canRegister || ui.busy) return
    val key = ui.authKey
    // 提交即清空（无论校验结果/成败；key 不进入 ui/日志/偏好）
    _ui.update { it.copy(authKey = "") }
    val serverRaw = ui.targetServer
    when (AccessKeyValidator.validate(serverRaw, key)) {
      AccessKeyCheck.Ok -> {}
      AccessKeyCheck.InvalidServer -> {
        customMessage = TszhStrings.REG_INVALID_SERVER
        refreshDerived()
        return
      }
      AccessKeyCheck.EmptyKey -> {
        customMessage = TszhStrings.REG_EMPTY_KEY
        refreshDerived()
        return
      }
      AccessKeyCheck.TooLong -> {
        customMessage = TszhStrings.REG_KEY_TOO_LONG
        refreshDerived()
        return
      }
      AccessKeyCheck.RequestTooLarge -> {
        customMessage = TszhStrings.REG_REQUEST_TOO_LARGE
        refreshDerived()
        return
      }
    }
    val server = ServerUrlPolicy.normalizeAndValidate(serverRaw) ?: return
    startAuthKeyOp(server, key)
  }

  private enum class WaitOutcome {
    /** 已注册：隧道已建立，或正在等待管理员审批。 */
    REGISTERED,
    /** 接入码已被接受，但还没有活跃连接（后端停在「正在启动」）。 */
    CONNECTING,
    /** 等待期内后端始终未离开「未登录」：接入码无效或连不上服务器。 */
    NOT_ACCEPTED,
  }

  /** 接入码注册：登录序列返回成功不等于注册完成，保持 busy（输入框/按钮禁用）直到后端离开「未登录」或超时。 */
  private fun startAuthKeyOp(server: String, key: String) {
    if (_ui.value.busy) return
    autoOpenBrowser = false
    customMessage = TszhStrings.REG_PROGRESS_REGISTER
    _ui.update { it.copy(busy = true) }
    refreshDerived()
    scope.launch {
      if (loginWithTimeout(controlUrl = server, authKey = key).isFailure) {
        _ui.update { it.copy(busy = false) }
        customMessage = TszhStrings.REG_MSG_REGISTER_FAILED
        refreshDerived()
        return@launch
      }
      val outcome = waitForRegistration()
      _ui.update { it.copy(busy = false) }
      customMessage =
          when (outcome) {
            WaitOutcome.REGISTERED -> null
            WaitOutcome.CONNECTING -> TszhStrings.REG_MSG_WAIT_CONNECT
            WaitOutcome.NOT_ACCEPTED -> TszhStrings.REG_MSG_REGISTER_REJECTED
          }
      refreshDerived()
    }
  }

  /**
   * 注册只可能从「未登录」发起，所以后端离开「未登录」即接入码已被接受：上游登录被拒时只在后台退避重试、不推进状态机，会一直停在「未登录」；登录成功则先进入「正在启动」（已拿到网络映射、尚无活跃连接），再到「已连接」或「等待审批」。
   */
  private suspend fun waitForRegistration(): WaitOutcome {
    val settled =
        withTimeoutOrNull(REGISTER_ACCEPT_MS) {
          stateSource.state.first { state ->
            when (BackendStateMapper.from(state)) {
              BackendUiState.Running,
              BackendUiState.NeedsMachineAuth,
              BackendUiState.Stopped,
              BackendUiState.Starting -> true
              // 「正在断开」会落到「已停止」；其余为过渡态或不可达，继续等。
              BackendUiState.NeedsLogin,
              BackendUiState.Stopping,
              BackendUiState.InUseOtherUser,
              BackendUiState.Unknown -> false
            }
          }
        } ?: return WaitOutcome.NOT_ACCEPTED
    return if (BackendStateMapper.from(settled) == BackendUiState.Starting) {
      WaitOutcome.CONNECTING
    } else {
      WaitOutcome.REGISTERED
    }
  }

  /** 登录序列走多个 localapi 请求；加总超时，避免回调丢失时 busy 永久卡住。 */
  private suspend fun loginWithTimeout(controlUrl: String, authKey: String?): Result<Unit> =
      try {
        withTimeoutOrNull(LOGIN_CALL_TIMEOUT_MS) {
          loginFlow.login(controlUrl = controlUrl, authKey = authKey)
        } ?: Result.failure(IllegalStateException("login timed out"))
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Result.failure(e)
      }

  fun requestLogout() {
    val ui = _ui.value
    if (!ui.canLogout || ui.busy) return
    val actual = ui.actualServer ?: return
    logoutExpectedServer = actual
    refreshDerived()
  }

  fun cancelLogout() {
    logoutExpectedServer = null
    refreshDerived()
  }

  fun confirmLogout(expectedServer: String) {
    val ui = _ui.value
    if (ui.busy) return
    val actual = ui.actualServer
    if (
        logoutExpectedServer != expectedServer ||
            actual == null ||
            actual != expectedServer ||
            !ui.canLogout
    ) {
      logoutExpectedServer = null
      customMessage = TszhStrings.REG_MSG_SERVER_CHANGED
      refreshDerived()
      return
    }
    logoutExpectedServer = null
    customMessage = TszhStrings.REG_PROGRESS_LOGOUT
    _ui.update { it.copy(busy = true) }
    refreshDerived()
    scope.launch {
      val result =
          try {
            withTimeoutOrNull(LOGOUT_CALL_TIMEOUT_MS) { api.logout() }
                ?: Result.failure(IllegalStateException("logout timed out"))
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Result.failure(e)
          }
      _ui.update { it.copy(busy = false) }
      if (result.isSuccess) {
        browseRaw = null
        customMessage = TszhStrings.REG_MSG_LOGOUT_OK
        _ui.update { it.copy(authKey = "") }
      } else {
        customMessage = TszhStrings.REG_MSG_LOGOUT_FAILED
      }
      refreshDerived()
    }
  }

  private fun startOp(
      progress: String,
      op: suspend () -> Result<Unit>,
      onSuccess: () -> Unit,
      failureMessage: String,
  ) {
    if (_ui.value.busy) return
    customMessage = progress
    _ui.update { it.copy(busy = true) }
    refreshDerived()
    scope.launch {
      val result =
          try {
            op()
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Result.failure(e)
          }
      _ui.update { it.copy(busy = false) }
      if (result.isSuccess) {
        onSuccess()
      } else {
        autoOpenBrowser = false
        customMessage = failureMessage
      }
      refreshDerived()
    }
  }

  /** 用户点「浏览器注册」后拿到登录链接：自动打开一次系统浏览器（仍保留手动「打开登录页」按钮）。 */
  private fun maybeAutoOpenBrowser() {
    if (!autoOpenBrowser) return
    val url = _ui.value.authUrl ?: return
    autoOpenBrowser = false
    _effects.tryEmit(RegisterEffect.OpenUrl(url))
  }

  private suspend fun refreshProfile() {
    val result =
        try {
          stateSource.currentProfile()
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          return
        }
    result.onSuccess { profileControlUrl = it.ControlURL }
    refreshDerived()
  }

  private fun refreshDerived() {
    val cur = _ui.value
    val prefs = stateSource.prefs.value
    val actualRaw = profileControlUrl?.takeIf { it.isNotBlank() } ?: prefs?.ControlURL
    val actual = ServerUrlPolicy.normalizeAndValidate(actualRaw)
    val serverType =
        when {
          actual == null -> ServerType.UNKNOWN
          ServerUrlPolicy.isOfficialTailscale(actual) -> ServerType.OFFICIAL
          else -> ServerType.HEADSCALE
        }
    val backend = cur.backend
    val busy = cur.busy
    val authUrl =
        if (backend == BackendUiState.NeedsLogin) {
          AuthUrlPolicy.accepted(browseRaw, AuthUrlPolicy.allowedHosts(actual, cur.targetServer))
        } else {
          null
        }
    val message =
        when {
          busy -> customMessage ?: cur.message
          else -> customMessage ?: defaultMessage(backend)
        }
    val canLogoutBase = !busy && actual != null && BackendStateMapper.canLogout(backend, true)
    val pendingLogout = logoutExpectedServer?.takeIf {
      it == actual && canLogoutBase && actual != null
    }
    _ui.value =
        cur.copy(
            actualServer = actual,
            serverType = serverType,
            authUrl = authUrl,
            message = message,
            canRegister = !busy && BackendStateMapper.canRegister(backend),
            canLogout = canLogoutBase,
            logoutConfirmServer = pendingLogout,
        )
  }

  private fun defaultMessage(backend: BackendUiState): String =
      when (backend) {
        BackendUiState.Running,
        BackendUiState.Stopped -> TszhStrings.REG_MSG_REGISTERED
        BackendUiState.NeedsMachineAuth -> TszhStrings.REG_MSG_APPROVAL
        BackendUiState.Starting -> TszhStrings.BTN_CONNECTING
        BackendUiState.Stopping -> TszhStrings.BTN_DISCONNECTING
        BackendUiState.Unknown -> TszhStrings.REG_MSG_UNKNOWN
        else -> ""
      }

  companion object {
    /** 等待后端离开「未登录」的上限：接入码无效时上游只会停在「未登录」重试，等满即提示未完成。 判早了（网络很慢）也会在后端真正注册成功时由状态推送自动纠正。 */
    const val REGISTER_ACCEPT_MS = 20_000L

    /** 登录 localapi 序列的总超时，避免回调丢失时一直 busy。 */
    const val LOGIN_CALL_TIMEOUT_MS = 45_000L

    /** 退出登录 localapi 请求的总超时，同上。 */
    const val LOGOUT_CALL_TIMEOUT_MS = 30_000L
  }
}
