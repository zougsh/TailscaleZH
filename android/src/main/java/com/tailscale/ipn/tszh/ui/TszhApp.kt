// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tailscale.ipn.R
import com.tailscale.ipn.tszh.connect.ConnectEvent
import com.tailscale.ipn.tszh.connect.ConnectUiState
import com.tailscale.ipn.tszh.core.BackendStateMapper
import com.tailscale.ipn.tszh.core.BackendUiState
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.update.updateUnknownSourcesIntent
import com.tailscale.ipn.util.TSLog

/** TailscaleZH Android 五页签根界面（简洁顶栏 + 底部 5 页签 + 页内胶囊子页签）。 */
@Composable
fun TszhAppRoot(vm: TszhAppViewModel) {
  val connect by vm.connect.collectAsStateWithLifecycle()
  val tab by vm.tabState.collectAsStateWithLifecycle()
  val context = LocalContext.current

  val permissionLauncher =
      rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result
        ->
        vm.onPermissionResult(result.resultCode == Activity.RESULT_OK)
      }
  val notificationPermissionLauncher =
      rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
  // 「安装未知应用」授权页返回：拿到授权就继续下载升级包。
  val installSettingsLauncher =
      rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.updateVm.onInstallPermissionResult()
      }
  LaunchedEffect(Unit) {
    if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
    ) {
      notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
  }

  LaunchedEffect(connect.pendingPermission) {
    if (connect.pendingPermission) {
      val intent = VpnService.prepare(context)
      if (intent != null) {
        permissionLauncher.launch(intent)
      } else {
        vm.onPermissionResult(true)
      }
    }
  }
  LaunchedEffect(Unit) {
    vm.connectEvents.collect { event ->
      if (event == ConnectEvent.OpenRegister) {
        vm.selectTop(TopTab.REGISTER)
      }
    }
  }
  // 每次回到前台（含从系统设置页返回、后台切回）都触发；VM 内部做 24 小时节流与防重入。
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.onAppForeground() }
  BackHandler(enabled = vm.canGoBack()) { vm.onBack() }

  Scaffold(
      topBar = { TszhTopBar(connect = connect, onConnectClick = vm::onConnectClicked) },
      bottomBar = {
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
        ) {
          TopTab.entries.forEach { topTab ->
            NavigationBarItem(
                selected = tab.top == topTab,
                onClick = { vm.selectTop(topTab) },
                icon = { Icon(topTab.icon(), contentDescription = topTab.label) },
                label = { Text(topTab.label, maxLines = 1) },
            )
          }
        }
      },
  ) { innerPadding ->
    Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
      when (tab.top) {
        TopTab.NODES -> {
          SubTabRow(
              items = NodesSubTab.entries,
              selected = tab.nodesSub,
              label = { it.label },
              onSelect = { vm.selectNodesSub(NodesSubTab.entries[it]) },
          )
          when (tab.nodesSub) {
            NodesSubTab.STATUS ->
                NodesStatusPage(
                    vm = vm.nodesStatus,
                    onNodeDoubleTap = { row ->
                      if (vm.speedtest.testNow(row.id)) {
                        vm.selectNodesSub(NodesSubTab.SPEEDTEST)
                      }
                    },
                )
            NodesSubTab.SPEEDTEST -> SpeedtestPage(vm.speedtest)
          }
        }
        TopTab.NET -> {
          SubTabRow(
              items = NetSubTab.entries,
              selected = tab.netSub,
              label = { it.label },
              onSelect = { vm.selectNetSub(NetSubTab.entries[it]) },
          )
          when (tab.netSub) {
            NetSubTab.STATUS -> NetStatusPage(vm.netStatus)
            NetSubTab.SPLIT ->
                AppSplitPage(vm = vm.splitVm, onExit = { vm.selectNetSub(NetSubTab.STATUS) })
          }
        }
        TopTab.PREFS -> PrefsPage(vm.prefsVm, vm.logVm, vm.exit)
        TopTab.REGISTER -> {
          SubTabRow(
              items = RegisterSubTab.entries,
              selected = tab.registerSub,
              label = { it.label },
              onSelect = { vm.selectRegisterSub(RegisterSubTab.entries[it]) },
          )
          when (tab.registerSub) {
            RegisterSubTab.BROWSER -> RegisterPage(vm.registerVm, RegisterSubTab.BROWSER)
            RegisterSubTab.AUTHKEY -> RegisterPage(vm.registerVm, RegisterSubTab.AUTHKEY)
          }
        }
        TopTab.HELP -> HelpPage(vm.helpVm, vm.updateVm)
      }
    }
  }
  UpdateDialog(
      vm = vm.updateVm,
      onOpenInstallSettings = {
        val opened = runCatching {
          installSettingsLauncher.launch(updateUnknownSourcesIntent(context))
        }
        if (opened.isFailure) {
          TSLog.e("TszhUpdate", "无法打开「安装未知应用」设置页", opened.exceptionOrNull())
          vm.updateVm.onInstallPermissionResult()
        }
      },
  )
}

@Composable
private fun TszhTopBar(connect: ConnectUiState, onConnectClick: () -> Unit) {
  Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.width(10.dp))
        Icon(
            painter = painterResource(R.drawable.ic_vpn_key),
            contentDescription =
                if (connect.connected) TszhStrings.VPN_ICON_CONNECTED
                else TszhStrings.VPN_ICON_DISCONNECTED,
            tint = statusColor(connect),
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = BackendStateMapper.label(connect.backend),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Button(onClick = onConnectClick, enabled = connect.buttonEnabled) {
          Text(connect.buttonLabel())
        }
      }
      connect.error?.let { error ->
        Spacer(Modifier.height(6.dp))
        Text(
            text = error,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
      }
    }
  }
}

private fun statusColor(connect: ConnectUiState): Color =
    when {
      connect.connected -> Color(0xFF16A34A)
      connect.backend == BackendUiState.NeedsLogin ||
          connect.backend == BackendUiState.NeedsMachineAuth -> Color(0xFFF59E0B)
      connect.backend == BackendUiState.Starting || connect.backend == BackendUiState.Stopping ->
          Color(0xFF2563EB)
      else -> Color(0xFF9CA3AF)
    }

@Composable
private fun <T> SubTabRow(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (Int) -> Unit,
) {
  val selectedIndex = items.indexOf(selected).coerceAtLeast(0)
  Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items.forEachIndexed { index, item ->
      val active = index == selectedIndex
      val background =
          if (active) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.surfaceVariant
      val foreground =
          if (active) MaterialTheme.colorScheme.onPrimary
          else MaterialTheme.colorScheme.onSurfaceVariant
      Box(
          modifier =
              Modifier.weight(1f)
                  .clip(RoundedCornerShape(50))
                  .background(background)
                  .clickable { onSelect(index) }
                  .padding(vertical = 8.dp),
          contentAlignment = Alignment.Center,
      ) {
        Text(
            text = label(item),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

private fun TopTab.icon(): ImageVector =
    when (this) {
      TopTab.NODES -> Icons.Filled.List
      TopTab.NET -> Icons.Filled.Settings
      TopTab.PREFS -> Icons.Filled.Build
      TopTab.REGISTER -> Icons.Filled.Person
      TopTab.HELP -> Icons.Filled.Info
    }
