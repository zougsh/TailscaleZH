// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.status.MetricLevel
import com.tailscale.ipn.tszh.status.MetricUi
import com.tailscale.ipn.tszh.status.NetStatusMapper
import com.tailscale.ipn.tszh.status.NetStatusViewModel

@Composable
fun NetStatusPage(vm: NetStatusViewModel) {
  val ui by vm.ui.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) { vm.onEnter() }
  DisposableEffect(Unit) { onDispose { vm.onLeave() } }

  Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Spacer(Modifier.weight(1f))
      TextButton(onClick = { vm.load() }, enabled = !ui.loading) {
        Text(if (ui.loading) TszhStrings.NET_STATUS_LOADING else TszhStrings.NET_STATUS_RETRY)
      }
    }

    SectionCard(TszhStrings.NET_SECTION_BASE) {
      InfoLine(TszhStrings.NET_LABEL_HOST, ui.hostName)
      InfoLine(TszhStrings.NET_LABEL_IP, ui.tailscaleIps)
      InfoLine(TszhStrings.NET_LABEL_KERNEL, TszhStrings.shortKernelVersion(ui.kernelVersion))
      InfoLine(TszhStrings.NET_LABEL_SERVER, ui.controlServer)
      InfoLine(TszhStrings.NET_LABEL_RELAY, ui.relay)
    }

    ui.error?.let { message ->
      Spacer(Modifier.height(8.dp))
      Text(
          text = message,
          color = MaterialTheme.colorScheme.error,
          style = MaterialTheme.typography.bodyMedium,
      )
    }

    val report = ui.report
    if (report != null) {
      Spacer(Modifier.height(10.dp))
      SectionCard(TszhStrings.NET_SECTION_CHECK) {
        MetricLine(TszhStrings.NET_UDP, NetStatusMapper.udp(report.udp))
        MetricLine(TszhStrings.NET_IPV4, NetStatusMapper.ipv4(report.ipv4))
        MetricLine(TszhStrings.NET_IPV6, NetStatusMapper.ipv6(report.ipv6, report.osHasIPv6))
        NetStatusMapper.portMappingText(report)?.let { pm ->
          MetricLine(TszhStrings.NET_PORT_MAPPING, MetricUi(pm, MetricLevel.Neutral))
        }
        InfoLine(TszhStrings.NET_NEAREST_DERP, NetStatusMapper.nearestText(report))
      }
      Spacer(Modifier.height(10.dp))
      SectionCard(TszhStrings.NET_SECTION_DERP) {
        val rows = NetStatusMapper.derpRows(report)
        if (rows.isEmpty()) {
          Text(
              text = TszhStrings.NET_EMPTY_DERP,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            HeaderCell(TszhStrings.NET_DERP_NAME, 1.3f)
            HeaderCell(TszhStrings.NET_DERP_LATENCY, 1f)
            HeaderCell(TszhStrings.NET_DERP_LOCATION, 1.2f)
          }
          rows.forEach { row ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
              Text(
                  text = row.name,
                  style = MaterialTheme.typography.bodyMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1.3f),
              )
              Text(
                  text = row.latencyText,
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = levelColor(row.level),
                  modifier = Modifier.weight(1f),
              )
              Text(
                  text = row.location,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1.2f),
              )
            }
          }
        }
      }
    } else if (ui.loading) {
      Spacer(Modifier.height(12.dp))
      Text(
          text = TszhStrings.NET_STATUS_LOADING,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
  Surface(
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 1.dp,
      shape = MaterialTheme.shapes.medium,
      modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
      )
      Spacer(Modifier.height(8.dp))
      content()
    }
  }
}

@Composable
private fun InfoLine(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.width(88.dp),
    )
    Text(
        text = value,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.weight(1f),
    )
  }
}

@Composable
private fun MetricLine(label: String, metric: MetricUi) {
  Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.width(88.dp),
    )
    Text(
        text = metric.text,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        color = levelColor(metric.level),
        modifier = Modifier.weight(1f),
    )
  }
}

@Composable
private fun RowScope.HeaderCell(text: String, weight: Float) {
  Text(
      text = text,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.weight(weight),
  )
}

@Composable
private fun levelColor(level: MetricLevel): Color =
    when (level) {
      MetricLevel.Good -> Color(0xFF16A34A)
      MetricLevel.Warn -> Color(0xFFB45309)
      MetricLevel.Bad -> Color(0xFFB91C1C)
      MetricLevel.Neutral -> MaterialTheme.colorScheme.onSurface
    }
