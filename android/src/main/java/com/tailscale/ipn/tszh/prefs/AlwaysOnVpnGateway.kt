// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.prefs

import android.content.Context
import android.content.Intent
import android.provider.Settings

interface AlwaysOnVpnGateway {
  /** 打开系统 VPN 设置页（「始终开启的 VPN」在其中设置）。 */
  fun openSettings(): Boolean
}

/** 跳转系统 VPN 设置；不写任何系统设置。 */
class AndroidAlwaysOnVpnGateway(context: Context) : AlwaysOnVpnGateway {
  private val appContext = context.applicationContext

  override fun openSettings(): Boolean =
      try {
        val intent =
            Intent(Settings.ACTION_VPN_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        appContext.startActivity(intent)
        true
      } catch (e: Exception) {
        false
      }
}
