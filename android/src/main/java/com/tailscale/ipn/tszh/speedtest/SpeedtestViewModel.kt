// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.speedtest

import com.tailscale.ipn.tszh.data.LocalApiPort
import com.tailscale.ipn.tszh.data.StateSource
import com.tailscale.ipn.tszh.nodes.NodeRowMapper
import com.tailscale.ipn.ui.model.Netmap
import com.tailscale.ipn.ui.model.Tailcfg
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SpeedtestUiState(
    val candidates: List<SpeedtestCandidate> = emptyList(),
    val selectedId: String? = null,
    val testing: Boolean = false,
    val result: SpeedtestResult? = null,
    val error: String? = null,
)

/**
 * 节点测速 VM（对齐 PC 版：选择节点 + 开始测试；单次 localapi ping + status 路径判定）。 测试期间切节点/离页/取消会取消旧 Job
 * 并丢弃旧结果；同一时间只允许一次测试；无定时轮询。
 */
class SpeedtestViewModel(
    private val stateSource: StateSource,
    private val api: LocalApiPort,
    private val scope: CoroutineScope,
) {
  private val _ui = MutableStateFlow(SpeedtestUiState())
  val ui: StateFlow<SpeedtestUiState> = _ui.asStateFlow()

  private var nodesById: Map<String, Tailcfg.Node> = emptyMap()
  private var testJob: Job? = null
  private var requestSeq = 0L

  init {
    scope.launch {
      stateSource.netmap.collect { netmap ->
        val (candidates, nodes) = buildCandidates(netmap)
        nodesById = nodes
        val current = _ui.value
        val selected =
            current.selectedId?.takeIf { id -> candidates.any { it.id == id } }
                ?: candidates.firstOrNull()?.id
        if (selected != current.selectedId && current.testing) {
          // 正在测的节点已从网络消失：取消旧任务，避免结果落到别的节点上
          cancelTestInternal()
          _ui.update {
            it.copy(candidates = candidates, selectedId = selected, result = null, error = null)
          }
        } else {
          _ui.update { it.copy(candidates = candidates, selectedId = selected) }
        }
      }
    }
  }

  fun select(id: String) {
    val ui = _ui.value
    if (ui.candidates.none { it.id == id }) return
    if (ui.testing) {
      cancelTestInternal()
    }
    _ui.update { state ->
      if (state.selectedId == id) {
        state
      } else {
        state.copy(selectedId = id, result = null, error = null)
      }
    }
  }

  /**
   * 双击节点行跳转用：选中指定节点并立即开始测速。节点不在可测候选（本机/离线/无 IP）时不改动状态并返回 false。
   */
  fun testNow(id: String): Boolean {
    if (_ui.value.candidates.none { it.id == id }) return false
    select(id)
    startTest()
    return true
  }

  fun startTest() {
    val ui = _ui.value
    if (ui.testing) return
    val selectedId = ui.selectedId ?: return
    val node = nodesById[selectedId] ?: return
    val host = NodeRowMapper.displayHost(node)
    val requestId = ++requestSeq
    _ui.update { it.copy(testing = true, result = null, error = null) }
    testJob = scope.launch {
      val statusResult =
          try {
            stateSource.refreshOnce()
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Result.failure(e)
          }
      if (requestId != requestSeq) return@launch
      val path =
          statusResult.getOrNull()?.Peer?.get(node.Key)?.let { SpeedtestFormatter.pathOf(it) }
              ?: PathUi.Pending

      val pingResult =
          try {
            api.ping(node)
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Result.failure(e)
          }
      if (requestId != requestSeq) return@launch

      if (pingResult.isFailure) {
        val err = pingResult.exceptionOrNull()
        val message =
            if (SpeedtestFormatter.isTimeout(err)) {
              SpeedtestFormatter.timeoutMessage(host)
            } else {
              SpeedtestFormatter.unknownFailure()
            }
        _ui.update { it.copy(testing = false, result = null, error = message) }
        return@launch
      }
      val ping = pingResult.getOrThrow()
      if (!ping.Err.isNullOrBlank()) {
        _ui.update {
          it.copy(
              testing = false,
              result = null,
              error = SpeedtestFormatter.failureFromPingError(ping.Err),
          )
        }
        return@launch
      }
      val latencyText = SpeedtestFormatter.formatLatency(ping.LatencySeconds) ?: "未知"
      _ui.update {
        it.copy(
            testing = false,
            result = SpeedtestResult(host = host, latencyText = latencyText, path = path),
            error = null,
        )
      }
    }
  }

  /** 取消测速并回到可再次点击状态（保留当前选择）。 */
  fun cancelTest() {
    cancelTestInternal()
  }

  /** 离页回调：取消进行中的测试（结果不再更新）。 */
  fun onLeave() {
    cancelTestInternal()
  }

  private fun cancelTestInternal() {
    requestSeq++
    testJob?.cancel()
    testJob = null
    _ui.update { it.copy(testing = false) }
  }

  private fun buildCandidates(
      netmap: Netmap.NetworkMap?
  ): Pair<List<SpeedtestCandidate>, Map<String, Tailcfg.Node>> {
    val self = netmap?.SelfNode
    val peers =
        netmap
            ?.Peers
            .orEmpty()
            .filter { !it.isMullvadNode }
            .filter { it.Online == true }
            .filterNot { node -> self != null && isSelfNode(node, self) }
    val candidates = mutableListOf<SpeedtestCandidate>()
    val nodes = mutableMapOf<String, Tailcfg.Node>()
    for (node in peers) {
      val ip = NodeRowMapper.ipOf(node)
      if (ip == NodeRowMapper.DASH) continue
      val id = node.StableID.ifEmpty { node.Key }
      if (id.isEmpty()) continue
      candidates += SpeedtestCandidate(id = id, host = NodeRowMapper.displayHost(node), ip = ip)
      nodes[id] = node
    }
    candidates.sortWith(compareBy({ it.host.lowercase() }, { it.id }))
    return candidates to nodes
  }

  private fun isSelfNode(node: Tailcfg.Node, self: Tailcfg.Node): Boolean =
      (node.Key.isNotEmpty() && node.Key == self.Key) ||
          (node.ID != 0L && node.ID == self.ID) ||
          (node.StableID.isNotEmpty() && node.StableID == self.StableID)
}
