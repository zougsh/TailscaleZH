// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.nodes.NodeRow
import com.tailscale.ipn.tszh.nodes.NodeRowMapper
import com.tailscale.ipn.tszh.nodes.NodesStatusViewModel

@Composable
fun NodesStatusPage(vm: NodesStatusViewModel, onNodeDoubleTap: (NodeRow) -> Unit = {}) {
  val ui by vm.ui.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) { vm.onEnter() }

  Column(modifier = Modifier.fillMaxSize()) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
          text = TszhStrings.nodesCount(ui.rows.size),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f),
      )
      TextButton(onClick = { vm.refresh() }, enabled = !ui.loading) {
        Text(if (ui.loading) TszhStrings.NODES_LOADING else TszhStrings.NODES_REFRESH)
      }
    }
    ui.error?.let { message ->
      Text(
          text = message,
          color = MaterialTheme.colorScheme.error,
          style = MaterialTheme.typography.bodySmall,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
      )
    }
    when {
      ui.rows.isNotEmpty() -> {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
          // 不用稳定 key：节点 id 异常为空/重复时 LazyColumn 会崩溃，行内无有状态内容。
          items(ui.rows) { row ->
            val testable = !row.isSelf && row.online && row.ip != NodeRowMapper.DASH
            NodeRowItem(row = row, onDoubleTap = if (testable) ({ onNodeDoubleTap(row) }) else null)
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
          }
        }
      }
      ui.loaded && ui.loading -> CenteredHint(TszhStrings.NODES_LOADING)
      ui.loaded -> CenteredHint(TszhStrings.NODES_EMPTY)
      else -> CenteredHint(TszhStrings.NODES_LOADING)
    }
  }
}

@Composable
private fun CenteredHint(text: String) {
  Box(
      modifier = Modifier.fillMaxSize().padding(24.dp),
      contentAlignment = Alignment.Center,
  ) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
  }
}

@Composable
private fun NodeRowItem(row: NodeRow, onDoubleTap: (() -> Unit)?) {
  val doubleTapModifier =
      if (onDoubleTap != null) {
        Modifier.pointerInput(row.id) { detectTapGestures(onDoubleTap = { onDoubleTap() }) }
      } else {
        Modifier
      }
  Column(
      modifier = Modifier.fillMaxWidth().then(doubleTapModifier).padding(horizontal = 16.dp, vertical = 10.dp)
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Box(
          modifier =
              Modifier.size(8.dp)
                  .clip(CircleShape)
                  .background(if (row.online) Color(0xFF16A34A) else Color(0xFF9CA3AF))
      )
      Spacer(Modifier.width(10.dp))
      Text(
          text = row.host,
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = FontWeight.Medium,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
      )
      if (row.isSelf) {
        Badge(TszhStrings.BADGE_SELF)
      }
      if (row.isExitActive) {
        Spacer(Modifier.width(4.dp))
        Badge(TszhStrings.BADGE_EXIT)
      }
      Spacer(Modifier.width(8.dp))
      Text(
          text = if (row.online) TszhStrings.ONLINE else TszhStrings.OFFLINE,
          style = MaterialTheme.typography.bodySmall,
          color = if (row.online) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Spacer(Modifier.height(2.dp))
    Text(
        text = TszhStrings.nodeSubLine(row.ip, row.os, row.conn.label),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 18.dp),
    )
  }
}

@Composable
private fun Badge(text: String) {
  Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(6.dp)) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer,
    )
  }
}
