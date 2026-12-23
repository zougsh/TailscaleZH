// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.prefs

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** 打开系统自启动设置的结果：直接打开 MIUI 自启动管理页 / 只能回落到应用详情页 / 打不开。 */
enum class AutoStartOpenResult {
  OPENED,
  OPENED_APP_DETAILS,
  FAILED,
}

interface AutoStartGateway {
  /** 打开系统自启动设置页（MIUI 自启动管理页；不可用时回落到应用详情页）。 */
  fun openSettings(): AutoStartOpenResult
}

class AndroidAutoStartGateway(context: Context) : AutoStartGateway {
  private val appContext = context.applicationContext

  override fun openSettings(): AutoStartOpenResult {
    if (isMiui()) {
      val candidates =
          listOf(
              Intent().apply {
                component = ComponentName(MIUI_SECURITY_CENTER, MIUI_AUTO_START_ACTIVITY)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
              },
              Intent(MIUI_ACTION_AUTO_START).apply {
                setPackage(MIUI_SECURITY_CENTER)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
              },
          )
      for (intent in candidates) {
        if (runCatching { appContext.startActivity(intent) }.isSuccess) {
          return AutoStartOpenResult.OPENED
        }
      }
    }
    val details =
        Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", appContext.packageName, null),
            )
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return if (runCatching { appContext.startActivity(details) }.isSuccess) {
      AutoStartOpenResult.OPENED_APP_DETAILS
    } else {
      AutoStartOpenResult.FAILED
    }
  }

  private fun isMiui(): Boolean {
    val names = listOf(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty())
    return names.any { name ->
      val lower = name.lowercase()
      lower.contains("xiaomi") || lower.contains("redmi") || lower.contains("poco")
    }
  }

  companion object {
    const val MIUI_SECURITY_CENTER = "com.miui.securitycenter"
    const val MIUI_AUTO_START_ACTIVITY = "com.miui.permcenter.autostart.AutoStartManagementActivity"
    const val MIUI_ACTION_AUTO_START = "miui.intent.action.OP_AUTO_START"
  }
}
