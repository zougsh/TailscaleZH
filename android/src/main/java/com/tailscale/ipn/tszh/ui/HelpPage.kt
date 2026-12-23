// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.help.HelpContent
import com.tailscale.ipn.tszh.help.HelpViewModel
import com.tailscale.ipn.tszh.update.UpdateUiState
import com.tailscale.ipn.tszh.update.UpdateViewModel

@Composable
fun HelpPage(vm: HelpViewModel, update: UpdateViewModel) {
  val ui by vm.ui.collectAsStateWithLifecycle()
  val updateUi by update.ui.collectAsStateWithLifecycle()
  val uriHandler = LocalUriHandler.current
  var expanded by remember { mutableStateOf(emptySet<String>()) }
  Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
  ) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
              text = TszhStrings.APP_TITLE,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
          )
          Text(
              text = "Ver${ui.appVersion}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
              text = TszhStrings.HELP_LABEL_KERNEL,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
              text = TszhStrings.shortKernelVersion(ui.kernelVersion),
              style = MaterialTheme.typography.bodySmall,
              fontWeight = FontWeight.SemiBold,
          )
        }
        Spacer(Modifier.height(8.dp))
        // 版本更新入口：自动检查的失败只在行内提示；有新版本时这里也能直接开始更新。
        val updateText = updateStatusText(updateUi)
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Text(
              text = updateText,
              style = MaterialTheme.typography.bodySmall,
              color =
                  if (updateUi is UpdateUiState.CheckFailed) {
                    MaterialTheme.colorScheme.error
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
              modifier = Modifier.weight(1f),
          )
          Spacer(Modifier.width(8.dp))
          val available = updateUi is UpdateUiState.Available
          OutlinedButton(
              onClick = if (available) update::startUpdate else update::checkNow,
              enabled = updateUi !is UpdateUiState.Checking,
          ) {
            Text(if (available) TszhStrings.UPDATE_INSTALL else TszhStrings.UPDATE_CHECK)
          }
        }
      }
    }

    HelpContent.sections.forEach { section ->
      val open = section.title in expanded
      Spacer(Modifier.height(8.dp))
      Surface(
          color = MaterialTheme.colorScheme.surface,
          tonalElevation = 1.dp,
          shape = MaterialTheme.shapes.medium,
          modifier =
              Modifier.fillMaxWidth().clickable {
                expanded = if (open) expanded - section.title else expanded + section.title
              },
      ) {
        Column(modifier = Modifier.padding(16.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = section.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (open) "收起" else "展开",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
          }
          if (open) {
            Spacer(Modifier.height(4.dp))
            section.lines.forEach { line ->
              Text(
                  text = "• $line",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(vertical = 2.dp),
              )
            }
          }
        }
      }
    }

    Spacer(Modifier.height(8.dp))
    Text(
        text = HelpContent.DISCLAIMER,
        style = MaterialTheme.typography.bodySmall,
        color = Color(0xFFB45309),
    )
    Spacer(Modifier.height(4.dp))
    HelpContent.links.forEach { link ->
      Text(
          text = link,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.clickable { runCatching { uriHandler.openUri(link) } },
      )
    }
    Spacer(Modifier.height(12.dp))
  }
}

/** 说明页版本卡上的更新状态一行；对话框才会处理的中间态（授权/下载/安装）这里不重复显示。 */
internal fun updateStatusText(state: UpdateUiState): String =
    when (state) {
      is UpdateUiState.Idle,
      is UpdateUiState.NeedInstallPermission,
      is UpdateUiState.Downloading,
      is UpdateUiState.Installing,
      is UpdateUiState.DownloadFailed -> ""
      is UpdateUiState.Checking -> TszhStrings.UPDATE_CHECKING
      is UpdateUiState.UpToDate -> TszhStrings.UPDATE_UP_TO_DATE
      is UpdateUiState.CheckFailed -> "检查失败：${state.message}"
      is UpdateUiState.Available -> TszhStrings.updateAvailable(state.info.version)
    }
