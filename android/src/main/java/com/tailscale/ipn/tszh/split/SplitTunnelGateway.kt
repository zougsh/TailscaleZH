// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.split

import android.content.Context
import com.tailscale.ipn.App
import com.tailscale.ipn.UninitializedApp
import com.tailscale.ipn.mdm.MDMSettings
import com.tailscale.ipn.ui.util.InstalledAppsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledAppItem(
    val name: String,
    val packageName: String,
    val isSystem: Boolean = false,
)

data class SplitTunnelConfig(
    val allowSelected: Boolean,
    val selected: Set<String>,
    val builtInDisallowed: Set<String>,
    val mdmLocked: Boolean,
)

/** MDM 包名列表解析：统一 IPNService 与设置页口径（去空白、忽略空项）。 */
fun parseMdmPackageList(value: String?): List<String> =
    value?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

/** 应用分流偏好读写 + 隧道重启端口（JVM 单测用 Fake 注入）。 */
interface SplitTunnelGateway {
  fun read(): SplitTunnelConfig

  /** 同步保存应用分流设置；保存失败抛异常，由调用方提示并保留草稿。 */
  fun save(allowSelected: Boolean, selected: Set<String>)

  /** 请求重启隧道；返回 false 表示重启请求未被系统接受（设置已保存，可稍后重试）。 */
  fun restartVpn(): Boolean
}

class AndroidSplitTunnelGateway : SplitTunnelGateway {
  override fun read(): SplitTunnelConfig {
    val app = UninitializedApp.get()
    val mdmIncluded =
        parseMdmPackageList(MDMSettings.includedPackages.flow.value.value).isNotEmpty()
    val mdmExcluded =
        parseMdmPackageList(MDMSettings.excludedPackages.flow.value.value).isNotEmpty()
    return SplitTunnelConfig(
        allowSelected = app.allowSelectedPackages(),
        selected = app.selectedPackageNames().toSet(),
        builtInDisallowed = app.builtInDisallowedPackageNames.toSet(),
        mdmLocked = mdmIncluded || mdmExcluded,
    )
  }

  override fun save(allowSelected: Boolean, selected: Set<String>) {
    if (!UninitializedApp.get().saveSplitTunnelSettings(allowSelected, selected)) {
      throw IllegalStateException("saveSplitTunnelSettings failed")
    }
  }

  override fun restartVpn(): Boolean = App.get().restartVPN()
}

interface InstalledAppsSource {
  suspend fun load(): List<InstalledAppItem>
}

/** 读取可联网的已安装应用（排除本应用）；图标由 UI 按需异步加载。 */
class AndroidInstalledAppsSource(context: Context) : InstalledAppsSource {
  private val appContext = context.applicationContext

  override suspend fun load(): List<InstalledAppItem> =
      withContext(Dispatchers.IO) {
        InstalledAppsManager(appContext.packageManager)
            .fetchInstalledApps()
            .distinctBy { it.packageName }
            .map { app -> InstalledAppItem(app.name, app.packageName, app.isSystem) }
      }
}
