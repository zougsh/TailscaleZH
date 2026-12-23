// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.prefs.LogViewModel

@Composable
fun LogPage(vm: LogViewModel, onBack: () -> Unit) {
  val ui by vm.ui.collectAsStateWithLifecycle()
  val context = LocalContext.current
  var showClearConfirm by remember { mutableStateOf(false) }

  BackHandler { onBack() }
  LaunchedEffect(Unit) { vm.load() }
  LaunchedEffect(Unit) {
    vm.shareEvents.collect { text ->
      val send =
          Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, TszhStrings.LOG_SHARE_SUBJECT)
            putExtra(Intent.EXTRA_TEXT, text)
          }
      try {
        context.startActivity(Intent.createChooser(send, TszhStrings.LOG_PAGE_SHARE))
      } catch (_: Exception) {
        // 分享失败不影响页面
      }
    }
  }

  if (showClearConfirm) {
    AlertDialog(
        onDismissRequest = { showClearConfirm = false },
        title = { Text(TszhStrings.LOG_CLEAR_CONFIRM_TITLE) },
        text = { Text(TszhStrings.LOG_CLEAR_CONFIRM_TEXT) },
        confirmButton = {
          TextButton(
              onClick = {
                showClearConfirm = false
                vm.clear()
              }
          ) {
            Text(TszhStrings.LOG_CLEAR_CONFIRM_OK)
          }
        },
        dismissButton = {
          TextButton(onClick = { showClearConfirm = false }) { Text(TszhStrings.cancelLabel()) }
        },
    )
  }

  Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      TextButton(onClick = onBack) { Text(TszhStrings.LOG_PAGE_BACK) }
      Text(
          text = TszhStrings.LOG_PAGE_TITLE,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          modifier = Modifier.weight(1f),
      )
      TextButton(onClick = { vm.refresh() }) { Text(TszhStrings.LOG_PAGE_REFRESH) }
      TextButton(onClick = { showClearConfirm = true }, enabled = ui.text.isNotEmpty()) {
        Text(TszhStrings.LOG_PAGE_CLEAR)
      }
      TextButton(onClick = { vm.share() }, enabled = ui.text.isNotBlank()) {
        Text(TszhStrings.LOG_PAGE_SHARE)
      }
    }
    ui.error?.let { message ->
      Spacer(Modifier.height(6.dp))
      Text(
          text = message,
          color = MaterialTheme.colorScheme.error,
          style = MaterialTheme.typography.bodySmall,
      )
    }
    Spacer(Modifier.height(8.dp))
    if (ui.loaded && ui.text.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = TszhStrings.LOG_PAGE_EMPTY,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    } else {
      Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            text = ui.text,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
      }
    }
  }
}
