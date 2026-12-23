// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.speedtest.SpeedtestViewModel

@Composable
fun SpeedtestPage(vm: SpeedtestViewModel) {
  val ui by vm.ui.collectAsStateWithLifecycle()
  var expanded by remember { mutableStateOf(false) }
  DisposableEffect(Unit) { onDispose { vm.onLeave() } }

  val selected = ui.candidates.firstOrNull { it.id == ui.selectedId }
  Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(modifier = Modifier.weight(1f)) {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = ui.candidates.isNotEmpty() && !ui.testing,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
        ) {
          Text(
              text =
                  selected?.let { TszhStrings.speedtestNodeLabel(it.host, it.ip) }
                      ?: TszhStrings.SPEEDTEST_EMPTY,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
          )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
          ui.candidates.forEach { candidate ->
            DropdownMenuItem(
                text = { Text(TszhStrings.speedtestNodeLabel(candidate.host, candidate.ip)) },
                onClick = {
                  expanded = false
                  vm.select(candidate.id)
                },
            )
          }
        }
      }
      Spacer(Modifier.width(8.dp))
      Button(
          onClick = { vm.startTest() },
          enabled = ui.candidates.isNotEmpty() && ui.selectedId != null && !ui.testing,
      ) {
        Text(if (ui.testing) TszhStrings.SPEEDTEST_RUNNING else TszhStrings.SPEEDTEST_START)
      }
    }
    if (ui.candidates.isNotEmpty() && ui.result == null && ui.error == null && !ui.testing) {
      Spacer(Modifier.height(12.dp))
      Text(
          text = TszhStrings.SPEEDTEST_HINT,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    ui.error?.let { message ->
      Spacer(Modifier.height(12.dp))
      Text(
          text = message,
          color = MaterialTheme.colorScheme.error,
          style = MaterialTheme.typography.bodyMedium,
      )
    }
    ui.result?.let { result ->
      Spacer(Modifier.height(12.dp))
      Surface(
          color = MaterialTheme.colorScheme.secondaryContainer,
          shape = MaterialTheme.shapes.medium,
          modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(16.dp)) {
          Text(
              text = TszhStrings.speedtestSuccessTitle(result.host),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
          )
          Spacer(Modifier.height(4.dp))
          Text(
              text = result.latencyText,
              style = MaterialTheme.typography.headlineMedium,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
          )
          Spacer(Modifier.height(4.dp))
          Text(
              text = TszhStrings.speedtestPathLine(result.path.label),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
          )
        }
      }
    }
  }
}
