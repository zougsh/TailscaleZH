// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.connect

import android.content.Context
import android.net.VpnService
import com.tailscale.ipn.App

/** VPN 启动/停止端口（生产实现包装官方 App.startVPN/stopVPN 与 VpnService.prepare）。 */
interface VpnPort {
  fun isPrepared(): Boolean

  /** 系统 VpnService 隧道是否已实际建立（IPNService 状态）。 */
  fun isActive(): Boolean = false

  fun startVpn()

  fun stopVpn()
}

class AndroidVpnPort(context: Context) : VpnPort {
  private val appContext = context.applicationContext

  override fun isPrepared(): Boolean {
    val prepared = VpnService.prepare(appContext) == null
    // 与上游 AppViewModel.vpnPrepared 同步（Quick Settings 磁贴等依赖该状态）。
    runCatching { App.get().getAppScopedViewModel().setVpnPrepared(prepared) }
    return prepared
  }

  override fun isActive(): Boolean = runCatching {
    App.get().getAppScopedViewModel().vpnActive.value
  }
      .getOrDefault(false)

  override fun startVpn() {
    runCatching { App.get().getAppScopedViewModel().setVpnPrepared(true) }
    if (!App.get().startVPN()) throw IllegalStateException("无法启动 VPN 服务")
  }

  override fun stopVpn() {
    App.get().stopVPN()
  }
}
