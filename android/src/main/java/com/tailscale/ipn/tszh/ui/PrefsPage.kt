// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.exit.ExitViewModel
import com.tailscale.ipn.tszh.prefs.LogViewModel
import com.tailscale.ipn.tszh.prefs.PrefsViewModel

@Composable
fun PrefsPage(vm: PrefsViewModel, logVm: LogViewModel, exitVm: ExitViewModel) {
  var showLog by rememberSaveable { mutableStateOf(false) }
  if (showLog) {
    LogPage(vm = logVm, onBack = { showLog = false })
    return
  }
  val ui by vm.ui.collectAsStateWithLifecycle()

  Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
  ) {
    ui.error?.let { message ->
      Text(text = message, color = MaterialTheme.colorScheme.error)
      Spacer(Modifier.height(6.dp))
    }
    ui.notice?.let { message ->
      Text(text = message, color = Color(0xFF16A34A))
      Spacer(Modifier.height(6.dp))
    }

    PrefsSection(TszhStrings.PREFS_SECTION_EXIT) {
      ExitSection(vm = exitVm)
      Spacer(Modifier.height(4.dp))
      PrefsSwitchRow(
          title = TszhStrings.PREFS_LAN_TITLE,
          scope = TszhStrings.PREFS_LAN_SCOPE,
          checked = ui.lan,
          enabled = ui.prefsLoaded && !ui.lanBusy,
          onCheckedChange = vm::setLan,
      )
    }

    Spacer(Modifier.height(10.dp))
    PrefsSection(TszhStrings.PREFS_SECTION_NET) {
      PrefsSwitchRow(
          title = TszhStrings.PREFS_DNS_TITLE,
          scope = TszhStrings.PREFS_DNS_SCOPE,
          checked = ui.dns,
          enabled = ui.prefsLoaded && !ui.dnsBusy,
          onCheckedChange = vm::setDns,
      )
    }

    Spacer(Modifier.height(10.dp))
    PrefsSection(TszhStrings.PREFS_SECTION_APP) {
      PrefsSystemSettingsRow(
          title = TszhStrings.PREFS_AUTOSTART_TITLE,
          onClick = vm::openAutoStartSettings,
      )
      PrefsSystemSettingsRow(
          title = TszhStrings.PREFS_ALWAYS_ON_TITLE,
          onClick = vm::openAlwaysOnSettings,
      )

      PrefsSwitchRow(
          title = TszhStrings.PREFS_AUTOCONNECT_TITLE,
          scope = null,
          checked = ui.autoConnect,
          enabled = true,
          onCheckedChange = vm::setAutoConnect,
      )
      Spacer(Modifier.height(8.dp))

      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = TszhStrings.PREFS_LOG_TITLE,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = { showLog = true }) { Text(TszhStrings.PREFS_LOG_BTN) }
      }
    }
  }
}

@Composable
private fun PrefsSection(title: String, content: @Composable () -> Unit) {
  Surface(
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 1.dp,
      shape = MaterialTheme.shapes.medium,
      modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text(
          text = title,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.height(6.dp))
      content()
    }
  }
}

/** 系统设置项行：只跳系统设置页由用户修改，不在应用内显示/修改系统状态。 */
@Composable
private fun PrefsSystemSettingsRow(title: String, onClick: () -> Unit) {
  Row(
      modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
        text = title,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.weight(1f),
    )
    Spacer(Modifier.width(8.dp))
    OutlinedButton(onClick = onClick) { Text(TszhStrings.PREFS_OPEN_SYSTEM_SETTINGS) }
  }
}

@Composable
private fun PrefsSwitchRow(
    title: String,
    scope: String?,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
  Row(
      modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
          text = title,
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = FontWeight.Medium,
      )
      if (scope != null) {
        Text(
            text = scope,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Spacer(Modifier.width(8.dp))
    Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
  }
}
