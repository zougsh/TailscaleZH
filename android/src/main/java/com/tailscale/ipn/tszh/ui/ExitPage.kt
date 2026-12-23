// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.exit.ExitNodeItem
import com.tailscale.ipn.tszh.exit.ExitViewModel

/** 「设置 → 出口」分区：当前出口 + 出口切换（与「允许访问本地网络」同区）。 */
@Composable
fun ExitSection(vm: ExitViewModel) {
  val ui by vm.ui.collectAsStateWithLifecycle()
  var selectedId by remember { mutableStateOf("") }
  var expanded by remember { mutableStateOf(false) }

  LaunchedEffect(ui.current?.id) { selectedId = ui.current?.id ?: "" }
  LaunchedEffect(ui.items) {
    if (selectedId.isNotEmpty() && ui.items.none { it.id == selectedId }) {
      selectedId = ""
    }
  }

  val selectedItem = ui.items.firstOrNull { it.id == selectedId }
  val selectedLabel =
      if (selectedItem == null) TszhStrings.EXIT_CLOSE_OPTION
      else TszhStrings.exitOptionLabel(selectedItem.host, selectedItem.ip, selectedItem.online)

  Column(modifier = Modifier.fillMaxWidth()) {
    Text(
        text = TszhStrings.EXIT_CURRENT_TITLE,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(4.dp))
    val current = ui.current
    if (current == null) {
      Text(
          text = TszhStrings.EXIT_NONE,
          style = MaterialTheme.typography.bodyLarge,
      )
    } else {
      Text(
          text = "${current.host}（${current.ip}）",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
      )
      Spacer(Modifier.height(2.dp))
      Text(
          text = TszhStrings.EXIT_RISK,
          style = MaterialTheme.typography.bodySmall,
          color = Color(0xFFB45309),
      )
      if (!current.online) {
        Spacer(Modifier.height(2.dp))
        Text(
            text = TszhStrings.EXIT_OFFLINE_WARN,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
      }
    }

    Spacer(Modifier.height(10.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(modifier = Modifier.weight(1f)) {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = ui.canApply,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
          Text(
              text = selectedLabel,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
          )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
          DropdownMenuItem(
              text = { Text(TszhStrings.EXIT_CLOSE_OPTION) },
              onClick = {
                expanded = false
                selectedId = ""
              },
          )
          ui.items.forEach { item ->
            DropdownMenuItem(
                text = { Text(optionLabel(item)) },
                onClick = {
                  expanded = false
                  selectedId = item.id
                },
            )
          }
        }
      }
      Spacer(Modifier.width(8.dp))
      Button(
          onClick = { vm.apply(selectedId.ifEmpty { null }) },
          enabled = ui.canApply,
      ) {
        Text(if (ui.applying) TszhStrings.EXIT_APPLYING else TszhStrings.EXIT_APPLY)
      }
    }
    if (ui.items.isEmpty()) {
      Spacer(Modifier.height(8.dp))
      Text(
          text = TszhStrings.EXIT_EMPTY,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    ui.error?.let { message ->
      Spacer(Modifier.height(8.dp))
      Text(
          text = message,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
      )
    }
    ui.notice?.let { message ->
      Spacer(Modifier.height(8.dp))
      Text(
          text = message,
          style = MaterialTheme.typography.bodySmall,
          color = Color(0xFF16A34A),
      )
    }
  }
}

private fun optionLabel(item: ExitNodeItem): String =
    TszhStrings.exitOptionLabel(item.host, item.ip, item.online)
