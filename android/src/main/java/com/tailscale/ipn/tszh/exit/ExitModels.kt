// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.exit

import com.tailscale.ipn.tszh.nodes.NodeRowMapper
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.Netmap

data class ExitNodeItem(
    val id: String,
    val host: String,
    val ip: String,
    val online: Boolean,
    val selected: Boolean,
)

sealed interface ExitApplyDecision {
  object AllowClose : ExitApplyDecision

  data class AllowEnable(val id: String) : ExitApplyDecision

  object Noop : ExitApplyDecision

  data class RejectOffline(val host: String) : ExitApplyDecision

  object RejectUnknown : ExitApplyDecision
}

/** 出口节点候选/当前/切换校验（对齐 PC 版 doExit 业务审计 M4：离线出口拒绝启用，关闭恒允许）。 */
object ExitNodeMapper {
  fun candidates(netmap: Netmap.NetworkMap?, prefs: Ipn.Prefs?): List<ExitNodeItem> {
    val active = prefs?.activeExitNodeID
    return netmap
        ?.Peers
        .orEmpty()
        .filter { !it.isMullvadNode && it.isExitNode && it.StableID.isNotEmpty() }
        .map { node ->
          ExitNodeItem(
              id = node.StableID,
              host = NodeRowMapper.displayHost(node),
              ip = NodeRowMapper.ipOf(node),
              online = node.Online == true,
              selected = !active.isNullOrEmpty() && node.StableID == active,
          )
        }
        .sortedWith(compareBy({ it.host.lowercase() }, { it.id }))
  }

  fun current(items: List<ExitNodeItem>): ExitNodeItem? = items.firstOrNull { it.selected }

  fun validateApply(
      targetId: String?,
      items: List<ExitNodeItem>,
      current: ExitNodeItem?,
  ): ExitApplyDecision {
    if (targetId.isNullOrEmpty()) return ExitApplyDecision.AllowClose
    val target = items.firstOrNull { it.id == targetId } ?: return ExitApplyDecision.RejectUnknown
    if (!target.online) return ExitApplyDecision.RejectOffline(target.host)
    if (current != null && target.id == current.id) return ExitApplyDecision.Noop
    return ExitApplyDecision.AllowEnable(target.id)
  }
}
