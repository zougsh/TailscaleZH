// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tailscale.ipn.BuildConfig
import com.tailscale.ipn.UninitializedApp
import com.tailscale.ipn.tszh.connect.AndroidVpnPort
import com.tailscale.ipn.tszh.connect.ConnectCoordinator
import com.tailscale.ipn.tszh.connect.ConnectEvent
import com.tailscale.ipn.tszh.connect.ConnectUiState
import com.tailscale.ipn.tszh.data.AppLog
import com.tailscale.ipn.tszh.data.AppPrefsFactory
import com.tailscale.ipn.tszh.data.TszhLocalApi
import com.tailscale.ipn.tszh.data.TszhLog
import com.tailscale.ipn.tszh.data.TszhStateSource
import com.tailscale.ipn.tszh.exit.ExitViewModel
import com.tailscale.ipn.tszh.help.HelpViewModel
import com.tailscale.ipn.tszh.nodes.NodesStatusViewModel
import com.tailscale.ipn.tszh.prefs.AndroidAlwaysOnVpnGateway
import com.tailscale.ipn.tszh.prefs.AndroidAutoStartGateway
import com.tailscale.ipn.tszh.prefs.LogViewModel
import com.tailscale.ipn.tszh.prefs.PrefsViewModel
import com.tailscale.ipn.tszh.register.OfficialLoginFlow
import com.tailscale.ipn.tszh.register.RegisterViewModel
import com.tailscale.ipn.tszh.speedtest.SpeedtestViewModel
import com.tailscale.ipn.tszh.split.AndroidInstalledAppsSource
import com.tailscale.ipn.tszh.split.AndroidSplitTunnelGateway
import com.tailscale.ipn.tszh.split.SplitTunnelViewModel
import com.tailscale.ipn.tszh.status.NetStatusViewModel
import com.tailscale.ipn.tszh.update.AndroidUpdateInstaller
import com.tailscale.ipn.tszh.update.UpdateSourceConfig
import com.tailscale.ipn.tszh.update.UpdateViewModel
import java.io.File
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** 五页签外壳的 ViewModel：会话级连接协调器（官方 bus 状态流）+ 页签状态。 */
class TszhAppViewModel(app: Application) : AndroidViewModel(app) {
  private val localApi = TszhLocalApi(viewModelScope)
  private val stateSource = TszhStateSource(localApi)
  private val vpnPort = AndroidVpnPort(app)
  private val prefs = AppPrefsFactory.create(app)
  private val coordinator =
      ConnectCoordinator(
          stateSource = stateSource,
          vpn = vpnPort,
          autoConnectEnabled = { prefs.getAutoConnect() },
          scope = viewModelScope,
      )
  private val tabs = TabStateHolder()

  val connect: StateFlow<ConnectUiState> = coordinator.ui
  val connectEvents: SharedFlow<ConnectEvent> = coordinator.events
  val kernelVersion: StateFlow<String?> = stateSource.kernelVersion
  val tabState: StateFlow<TabState> = tabs.state
  val nodesStatus = NodesStatusViewModel(stateSource, viewModelScope)
  val speedtest = SpeedtestViewModel(stateSource, localApi, viewModelScope)
  val netStatus = NetStatusViewModel(stateSource, localApi, viewModelScope)
  val exit = ExitViewModel(stateSource, localApi, viewModelScope)
  val prefsVm =
      PrefsViewModel(
          stateSource = stateSource,
          api = localApi,
          appPrefs = prefs,
          alwaysOn = AndroidAlwaysOnVpnGateway(app),
          autoStart = AndroidAutoStartGateway(app),
          scope = viewModelScope,
      )
  val splitVm =
      SplitTunnelViewModel(
          stateSource = stateSource,
          vpn = vpnPort,
          gateway = AndroidSplitTunnelGateway(),
          appsSource = AndroidInstalledAppsSource(app),
          scope = viewModelScope,
      )
  val logVm = LogViewModel(TszhLog.appLog() ?: AppLog(app.filesDir), viewModelScope)
  val helpVm = HelpViewModel(stateSource, viewModelScope)
  val updateVm =
      UpdateViewModel(
          source =
              UpdateSourceConfig.create(
                  version = BuildConfig.VERSION_NAME,
                  versionCode = BuildConfig.VERSION_CODE.toLong(),
              ),
          installer = AndroidUpdateInstaller(app),
          store = AppPrefsFactory.createStore(app),
          apkFile = File(app.cacheDir, "update/TailscaleZH-update.apk"),
          scope = viewModelScope,
      )
  val registerVm =
      RegisterViewModel(
          stateSource = stateSource,
          api = localApi,
          loginFlow =
              OfficialLoginFlow(localApi) { UninitializedApp.get().startForegroundForLogin() },
          scope = viewModelScope,
      )

  /** 回到前台：连接协调器的既有动作 + 升级检查（持久化 24 小时节流，事件触发）。 */
  fun onAppForeground() {
    coordinator.onAppForeground()
    updateVm.onAppForeground()
  }

  fun onConnectClicked() = coordinator.onConnectClicked()

  fun onPermissionResult(granted: Boolean) = coordinator.onPermissionResult(granted)

  fun selectTop(tab: TopTab) = tabs.selectTop(tab)

  fun selectNodesSub(sub: NodesSubTab) = tabs.selectNodesSub(sub)

  fun selectNetSub(sub: NetSubTab) = tabs.selectNetSub(sub)

  fun selectRegisterSub(sub: RegisterSubTab) = tabs.selectRegisterSub(sub)

  fun onBack(): Boolean = tabs.onBack()

  fun canGoBack(): Boolean = tabs.canBack()
}
