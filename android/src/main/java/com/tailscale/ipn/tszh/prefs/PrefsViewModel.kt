// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.prefs

import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.data.AppPrefsPort
import com.tailscale.ipn.tszh.data.LocalApiPort
import com.tailscale.ipn.tszh.data.StateSource
import com.tailscale.ipn.ui.model.Ipn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PrefsUiState(
    val prefsLoaded: Boolean = false,
    val dns: Boolean = false,
    val lan: Boolean = false,
    val dnsBusy: Boolean = false,
    val lanBusy: Boolean = false,
    val autoConnect: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
)

/**
 * 参数配置 VM：DNS/LAN 走 editPrefs（成功由 bus prefs 流更新开关，不做乐观翻转）；「开机自启动」「始终开启 VPN」
 * 只负责跳系统设置页由用户修改（应用不写系统设置）；启动自动连接落应用偏好；无定时轮询。
 */
class PrefsViewModel(
    private val stateSource: StateSource,
    private val api: LocalApiPort,
    private val appPrefs: AppPrefsPort,
    private val alwaysOn: AlwaysOnVpnGateway,
    private val autoStart: AutoStartGateway,
    private val scope: CoroutineScope,
) {
  private val _ui = MutableStateFlow(PrefsUiState(autoConnect = readAutoConnect()))
  val ui: StateFlow<PrefsUiState> = _ui.asStateFlow()

  init {
    scope.launch {
      stateSource.prefs.collect { prefs ->
        _ui.update { ui ->
          if (prefs == null) {
            ui.copy(prefsLoaded = false)
          } else {
            ui.copy(
                prefsLoaded = true,
                dns = prefs.CorpDNS,
                lan = prefs.ExitNodeAllowLANAccess,
            )
          }
        }
      }
    }
  }

  /** 跳系统自启动设置页（MIUI 自启动管理页；打不开则回落应用详情页）。 */
  fun openAutoStartSettings() {
    val result =
        try {
          autoStart.openSettings()
        } catch (e: Exception) {
          AutoStartOpenResult.FAILED
        }
    when (result) {
      AutoStartOpenResult.OPENED,
      AutoStartOpenResult.OPENED_APP_DETAILS -> _ui.update { it.copy(error = null) }
      AutoStartOpenResult.FAILED ->
          _ui.update { it.copy(error = TszhStrings.AUTO_START_SETTINGS_FAILED, notice = null) }
    }
  }

  fun openAlwaysOnSettings() {
    val ok =
        try {
          alwaysOn.openSettings()
        } catch (e: Exception) {
          false
        }
    if (!ok) {
      _ui.update { it.copy(error = TszhStrings.ALWAYS_ON_SETTINGS_FAILED, notice = null) }
    } else {
      _ui.update { it.copy(error = null) }
    }
  }

  fun setDns(enabled: Boolean) {
    val ui = _ui.value
    if (!ui.prefsLoaded) return
    if (ui.dnsBusy || ui.dns == enabled) return
    _ui.update { it.copy(dnsBusy = true, error = null, notice = null) }
    scope.launch {
      val masked = Ipn.MaskedPrefs().apply { CorpDNS = enabled }
      val result =
          try {
            api.editPrefs(masked)
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Result.failure(e)
          }
      result
          .onSuccess {
            _ui.update { it.copy(dnsBusy = false, notice = TszhStrings.dnsToggled(enabled)) }
          }
          .onFailure { e ->
            _ui.update {
              it.copy(dnsBusy = false, error = TszhStrings.prefsUpdateFailed(e.message))
            }
          }
    }
  }

  fun setLan(enabled: Boolean) {
    val ui = _ui.value
    if (!ui.prefsLoaded) return
    if (ui.lanBusy || ui.lan == enabled) return
    _ui.update { it.copy(lanBusy = true, error = null, notice = null) }
    scope.launch {
      val masked = Ipn.MaskedPrefs().apply { ExitNodeAllowLANAccess = enabled }
      val result =
          try {
            api.editPrefs(masked)
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Result.failure(e)
          }
      result
          .onSuccess {
            _ui.update { it.copy(lanBusy = false, notice = TszhStrings.lanToggled(enabled)) }
          }
          .onFailure { e ->
            _ui.update {
              it.copy(lanBusy = false, error = TszhStrings.prefsUpdateFailed(e.message))
            }
          }
    }
  }

  fun setAutoConnect(enabled: Boolean) {
    val ok =
        try {
          appPrefs.setAutoConnect(enabled)
        } catch (e: Exception) {
          false
        }
    if (ok) {
      _ui.update {
        it.copy(
            autoConnect = enabled,
            error = null,
            notice = if (enabled) TszhStrings.AUTO_CONNECT_ON else TszhStrings.AUTO_CONNECT_OFF,
        )
      }
    } else {
      _ui.update {
        it.copy(
            autoConnect = readAutoConnect(),
            error = TszhStrings.AUTO_CONNECT_SAVE_FAILED,
            notice = null,
        )
      }
    }
  }

  fun clearMessages() {
    _ui.update { it.copy(error = null, notice = null) }
  }

  private fun readAutoConnect(): Boolean =
      try {
        appPrefs.getAutoConnect()
      } catch (e: Exception) {
        false
      }
}
