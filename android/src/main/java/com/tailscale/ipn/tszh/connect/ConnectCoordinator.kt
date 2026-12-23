// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.connect

import com.tailscale.ipn.tszh.core.BackendStateMapper
import com.tailscale.ipn.tszh.core.BackendUiState
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.data.StateSource
import com.tailscale.ipn.ui.model.Ipn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConnectUiState(
    val backend: BackendUiState = BackendUiState.Unknown,
    val busy: Boolean = false,
    val pendingPermission: Boolean = false,
    val error: String? = null,
) {
  val connected: Boolean
    get() = backend == BackendUiState.Running

  val buttonEnabled: Boolean
    get() =
        !busy &&
            (backend == BackendUiState.Running ||
                backend == BackendUiState.Stopped ||
                backend == BackendUiState.NeedsLogin ||
                backend == BackendUiState.NeedsMachineAuth)

  fun buttonLabel(): String =
      when {
        busy && connected -> TszhStrings.BTN_DISCONNECTING
        busy -> TszhStrings.BTN_CONNECTING
        connected -> TszhStrings.BTN_DISCONNECT
        backend == BackendUiState.NeedsLogin -> TszhStrings.BTN_GO_REGISTER
        backend == BackendUiState.NeedsMachineAuth -> TszhStrings.BTN_VIEW_APPROVAL
        else -> TszhStrings.BTN_CONNECT
      }
}

sealed interface ConnectEvent {
  /** 未登录/等待审批：切换到「注册配置」页签（不弹错误框）。 */
  object OpenRegister : ConnectEvent
}

/**
 * 连接/断开与启动自动连接协调器：操作互斥、VPN 授权流程、等待总线状态变化（10s 超时仅解除忙碌并提示， 不自动重试）。状态以官方 IPN
 * bus（[StateSource.state]）为准，不轮询。
 */
class ConnectCoordinator(
    private val stateSource: StateSource,
    private val vpn: VpnPort,
    private val autoConnectEnabled: () -> Boolean,
    private val scope: CoroutineScope,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
  private enum class Waiting {
    Connect,
    Disconnect,
  }

  private val _ui =
      MutableStateFlow(ConnectUiState(backend = BackendStateMapper.from(stateSource.state.value)))
  val ui: StateFlow<ConnectUiState> = _ui.asStateFlow()

  private val _events = MutableSharedFlow<ConnectEvent>(extraBufferCapacity = 16)
  val events: SharedFlow<ConnectEvent> = _events.asSharedFlow()

  private var waiting: Waiting? = null
  private var timeoutJob: Job? = null
  private var autoConnectRequested = false
  private var autoConnectSettled = false
  private var vpnStartRequested = false

  init {
    scope.launch { stateSource.state.collect { st -> onState(st) } }
  }

  /** 顶栏连接/断开按钮点击。 */
  fun onConnectClicked() {
    if (_ui.value.busy) return
    when (_ui.value.backend) {
      BackendUiState.Running -> startDisconnect()
      BackendUiState.Stopped -> startConnect()
      BackendUiState.NeedsLogin,
      BackendUiState.NeedsMachineAuth -> emit(ConnectEvent.OpenRegister)
      else -> {}
    }
  }

  /** 系统 VPN 授权对话框结果回调（仅在有 pendingPermission 时生效）。 */
  fun onPermissionResult(granted: Boolean) {
    if (!_ui.value.pendingPermission) return
    _ui.update { it.copy(pendingPermission = false) }
    if (!granted) {
      _ui.update { it.copy(busy = false, error = TszhStrings.ERR_VPN_PERMISSION) }
      // 后端若已 Running 但没有隧道，则停掉它，避免界面显示「已连接」却无法上网。
      if (_ui.value.backend == BackendUiState.Running) {
        runCatching { vpn.stopVpn() }
      }
      return
    }
    // 授权对话框中状态可能已变化（例如别处触发进入未登录/已连接），以最新状态为准。
    when (_ui.value.backend) {
      BackendUiState.NeedsLogin,
      BackendUiState.NeedsMachineAuth -> {
        _ui.update { it.copy(busy = false) }
        emit(ConnectEvent.OpenRegister)
      }
      BackendUiState.Running -> {
        _ui.update { it.copy(busy = false) }
        startVpnForRunning()
      }
      BackendUiState.Stopped -> beginConnect()
      else -> _ui.update { it.copy(busy = false) }
    }
  }

  /** 应用进入前台：每进程只结算一次「启动自动连接」。 */
  fun onAppForeground() {
    autoConnectRequested = true
    maybeSettleAutoConnect()
  }

  /** 用户手动动作后清除错误提示（UI 可在下一次操作时调用）。 */
  fun clearError() {
    _ui.update { it.copy(error = null) }
  }

  private fun onState(state: Ipn.State) {
    val backend = BackendStateMapper.from(state)
    val currentWait = waiting
    val terminal =
        currentWait != null &&
            when (currentWait) {
              Waiting.Connect ->
                  backend == BackendUiState.Running ||
                      backend == BackendUiState.Stopped ||
                      backend == BackendUiState.NeedsLogin ||
                      backend == BackendUiState.NeedsMachineAuth
              Waiting.Disconnect ->
                  backend == BackendUiState.Stopped ||
                      backend == BackendUiState.NeedsLogin ||
                      backend == BackendUiState.NeedsMachineAuth
            }
    // 仅在新操作成功到达终态或已连接时清除旧错误；权限被拒/启动失败后回落到 Stopped 时需保留提示。
    _ui.update {
      it.copy(
          backend = backend,
          error = if (backend == BackendUiState.Running || terminal) null else it.error,
      )
    }
    if (terminal) {
      finishAction()
      if (
          currentWait == Waiting.Connect &&
              (backend == BackendUiState.NeedsLogin || backend == BackendUiState.NeedsMachineAuth)
      ) {
        emit(ConnectEvent.OpenRegister)
      }
    }
    // 后端 Running 但系统 VpnService 未建立隧道（登录成功/Activity 重建/授权被拒后）时，
    // 自动补做 VPN 授权与启动。
    if (backend == BackendUiState.Running) {
      if (!vpnStartRequested && !_ui.value.pendingPermission && !vpn.isActive()) {
        ensureVpnForRunning()
      }
    } else if (
        backend == BackendUiState.Stopped ||
            backend == BackendUiState.NeedsLogin ||
            backend == BackendUiState.NeedsMachineAuth ||
            backend == BackendUiState.Unknown
    ) {
      vpnStartRequested = false
    }
    maybeSettleAutoConnect()
  }

  private fun ensureVpnForRunning() {
    val prepared =
        try {
          vpn.isPrepared()
        } catch (e: Exception) {
          false
        }
    if (!prepared) {
      _ui.update { it.copy(pendingPermission = true) }
      return
    }
    startVpnForRunning()
  }

  private fun startVpnForRunning() {
    vpnStartRequested = true
    try {
      vpn.startVpn()
    } catch (e: Exception) {
      vpnStartRequested = false
      _ui.update { it.copy(error = TszhStrings.connectFailed(e.message)) }
      if (_ui.value.backend == BackendUiState.Running) {
        runCatching { vpn.stopVpn() }
      }
    }
  }

  private fun startConnect() {
    _ui.update { it.copy(busy = true, error = null, pendingPermission = false) }
    val prepared =
        try {
          vpn.isPrepared()
        } catch (e: Exception) {
          false
        }
    if (!prepared) {
      _ui.update { it.copy(pendingPermission = true) }
      return
    }
    beginConnect()
  }

  private fun beginConnect() {
    waiting = Waiting.Connect
    _ui.update { it.copy(busy = true, error = null) }
    try {
      vpn.startVpn()
    } catch (e: Exception) {
      failAction(TszhStrings.connectFailed(e.message))
      return
    }
    vpnStartRequested = true
    scheduleTimeout(TszhStrings.ERR_CONNECT_TIMEOUT)
  }

  private fun startDisconnect() {
    waiting = Waiting.Disconnect
    _ui.update { it.copy(busy = true, error = null) }
    try {
      vpn.stopVpn()
    } catch (e: Exception) {
      failAction(TszhStrings.disconnectFailed(e.message))
      return
    }
    scheduleTimeout(TszhStrings.ERR_DISCONNECT_TIMEOUT)
  }

  private fun scheduleTimeout(message: String) {
    timeoutJob?.cancel()
    timeoutJob = scope.launch {
      delay(timeoutMs)
      if (waiting != null) {
        failAction(message)
      }
    }
  }

  private fun finishAction() {
    timeoutJob?.cancel()
    timeoutJob = null
    waiting = null
    _ui.update { it.copy(busy = false) }
  }

  private fun failAction(message: String) {
    timeoutJob?.cancel()
    timeoutJob = null
    waiting = null
    _ui.update { it.copy(busy = false, error = message) }
  }

  private fun maybeSettleAutoConnect() {
    if (autoConnectSettled || !autoConnectRequested) return
    val enabled =
        try {
          autoConnectEnabled()
        } catch (e: Exception) {
          false
        }
    if (!enabled) {
      autoConnectSettled = true
      return
    }
    val backend = _ui.value.backend
    if (backend == BackendUiState.Unknown) return // 等待官方 bus 初始状态到达后再结算
    autoConnectSettled = true
    when (AutoConnectPolicy.decide(true, backend)) {
      AutoConnectAction.Connect -> if (!_ui.value.busy) startConnect()
      AutoConnectAction.OpenRegister -> emit(ConnectEvent.OpenRegister)
      AutoConnectAction.Noop -> {}
    }
  }

  private fun emit(event: ConnectEvent) {
    _events.tryEmit(event)
  }

  companion object {
    const val DEFAULT_TIMEOUT_MS = 10_000L
  }
}
