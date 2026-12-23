// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.update.UpdateUiState
import com.tailscale.ipn.tszh.update.UpdateViewModel

/**
 * 升级对话框：发现新版本 → 需要「安装未知应用」授权 → 下载进度 → 失败重试。 调起系统安装后关闭（由系统界面接管确认）。[onOpenInstallSettings] 负责打开系统设置页。
 */
@Composable
fun UpdateDialog(vm: UpdateViewModel, onOpenInstallSettings: () -> Unit) {
  val state by vm.ui.collectAsStateWithLifecycle()
  val visible by vm.dialogVisible.collectAsStateWithLifecycle()
  if (!visible) return
  when (val s = state) {
    is UpdateUiState.Available ->
        AlertDialog(
            onDismissRequest = vm::dismissDialog,
            title = { Text(TszhStrings.UPDATE_DIALOG_TITLE + " " + s.info.version) },
            text = {
              Column(Modifier.verticalScroll(rememberScrollState())) {
                if (s.info.notes.isNotBlank()) {
                  Text(s.info.notes, style = MaterialTheme.typography.bodyMedium)
                }
              }
            },
            confirmButton = {
              TextButton(onClick = vm::startUpdate) { Text(TszhStrings.UPDATE_INSTALL_NOW) }
            },
            dismissButton = {
              TextButton(onClick = vm::dismissDialog) { Text(TszhStrings.UPDATE_LATER) }
            },
        )
    is UpdateUiState.NeedInstallPermission ->
        AlertDialog(
            onDismissRequest = vm::dismissDialog,
            title = { Text(TszhStrings.UPDATE_PERM_TITLE) },
            text = { Text(TszhStrings.UPDATE_PERM_TEXT) },
            confirmButton = {
              TextButton(onClick = onOpenInstallSettings) { Text(TszhStrings.UPDATE_PERM_OPEN) }
            },
            dismissButton = {
              TextButton(onClick = vm::dismissDialog) { Text(TszhStrings.UPDATE_PERM_NOT_NOW) }
            },
        )
    is UpdateUiState.Downloading ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text(TszhStrings.UPDATE_DOWNLOADING + " " + s.version) },
            text = {
              Column {
                val progress = if (s.total > 0) (s.received.toFloat() / s.total) else null
                if (progress != null) {
                  LinearProgressIndicator(
                      progress = { progress.coerceIn(0f, 1f) },
                      modifier = Modifier.fillMaxWidth(),
                  )
                } else {
                  LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                Text(TszhStrings.updateDownloading(s.received, s.total))
              }
            },
            confirmButton = {
              TextButton(onClick = vm::cancelDownload) { Text(TszhStrings.UPDATE_CANCEL) }
            },
        )
    is UpdateUiState.Installing ->
        AlertDialog(
            onDismissRequest = {},
            text = { Text(TszhStrings.UPDATE_INSTALLING) },
            confirmButton = {},
        )
    is UpdateUiState.DownloadFailed ->
        AlertDialog(
            onDismissRequest = vm::dismissDialog,
            title = { Text(TszhStrings.UPDATE_FAILED_TITLE) },
            text = { Text(s.message) },
            confirmButton = {
              TextButton(onClick = vm::startUpdate) { Text(TszhStrings.UPDATE_RETRY) }
            },
            dismissButton = {
              TextButton(onClick = vm::dismissDialog) { Text(TszhStrings.UPDATE_LATER) }
            },
        )
    else -> Unit
  }
}
