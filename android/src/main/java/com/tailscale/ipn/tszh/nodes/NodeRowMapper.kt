// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.nodes

import com.tailscale.ipn.tszh.core.BackendUiState
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnState
import com.tailscale.ipn.ui.model.Netmap
import com.tailscale.ipn.ui.model.Tailcfg

enum class ConnUi(val label: String) {
  Direct("直连"),
  Pending("待检测"),
  None("—"),
}

data class NodeRow(
    val id: String,
    val host: String,
    val ip: String,
    val os: String,
    val online: Boolean,
    val conn: ConnUi,
    val isSelf: Boolean,
    val isExitActive: Boolean,
)

/**
 * 全网节点行映射（对齐 PC 版 renderNodes/toPeer 语义）：本机第一 + 其余按名排序（忽略大小写，同名按 id）； Mullvad 节点不显示；离线节点连接方式为空；在线时
 * CurAddr 非空=直连、Relay 非空=待检测。
 */
object NodeRowMapper {
  const val DASH = "—"
  const val UNNAMED = "未命名节点"

  fun rows(
      netmap: Netmap.NetworkMap?,
      status: IpnState.Status?,
      prefs: Ipn.Prefs?,
      backend: BackendUiState,
  ): List<NodeRow> {
    if (netmap == null) return emptyList()
    val self =
        buildRow(
            node = netmap.SelfNode,
            peerStatus = status?.Self,
            prefs = prefs,
            isSelf = true,
            online = backend == BackendUiState.Running,
        )
    val peers =
        netmap.Peers.orEmpty()
            .filter { !it.isMullvadNode }
            .map { node ->
              buildRow(
                  node = node,
                  peerStatus = status?.Peer?.get(node.Key),
                  prefs = prefs,
                  isSelf = false,
                  online = node.Online == true,
              )
            }
            .sortedWith(compareBy({ it.host.lowercase() }, { it.id }))
    return listOf(self) + peers
  }

  private fun buildRow(
      node: Tailcfg.Node,
      peerStatus: IpnState.PeerStatus?,
      prefs: Ipn.Prefs?,
      isSelf: Boolean,
      online: Boolean,
  ): NodeRow =
      NodeRow(
          id = node.StableID.ifEmpty { node.Key.ifEmpty { displayHost(node) } },
          host = displayHost(node),
          ip = ipOf(node),
          os = osOf(node),
          online = online,
          conn = connOf(peerStatus, online),
          isSelf = isSelf,
          isExitActive = if (isSelf) false else isExitActive(node, peerStatus, prefs),
      )

  fun displayHost(node: Tailcfg.Node): String {
    val computed = node.ComputedName?.trimEnd('.').orEmpty().trim()
    if (computed.isNotEmpty()) return computed
    val name = node.Name.trimEnd('.').trim()
    if (name.isNotEmpty()) return name
    val hostname = node.Hostinfo.Hostname?.trim().orEmpty()
    if (hostname.isNotEmpty()) return hostname
    val rawIp = rawIpOf(node)
    return if (rawIp.isNotEmpty()) rawIp else UNNAMED
  }

  fun ipOf(node: Tailcfg.Node): String = rawIpOf(node).ifEmpty { DASH }

  fun osOf(node: Tailcfg.Node): String =
      node.Hostinfo.OS?.trim()?.takeIf { it.isNotEmpty() } ?: DASH

  fun connOf(peerStatus: IpnState.PeerStatus?, online: Boolean): ConnUi {
    if (!online) return ConnUi.None
    if (peerStatus == null) return ConnUi.None
    if (!peerStatus.CurAddr.isNullOrEmpty()) return ConnUi.Direct
    if (!peerStatus.Relay.isNullOrEmpty()) return ConnUi.Pending
    return ConnUi.None
  }

  fun isExitActive(
      node: Tailcfg.Node,
      peerStatus: IpnState.PeerStatus?,
      prefs: Ipn.Prefs?,
  ): Boolean {
    if (node.StableID.isEmpty()) return false
    if (prefs != null) {
      val active = prefs.activeExitNodeID
      return !active.isNullOrEmpty() && node.StableID == active
    }
    return peerStatus?.ExitNode == true
  }

  private fun rawIpOf(node: Tailcfg.Node): String =
      node.primaryIPv4Address ?: node.primaryIPv6Address ?: ""
}
