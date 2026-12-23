// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.nodes

import com.tailscale.ipn.tszh.core.BackendStateMapper
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.data.StateSource
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnState
import com.tailscale.ipn.ui.model.Netmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NodesStatusUiState(
    val rows: List<NodeRow> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val error: String? = null,
)

/** 节点状态页 VM：行数据随官方 bus（state/prefs/netmap 推送）实时重映射； 连接方式来自一次性 status 快照（进入页面/手动刷新各调用一次，无定时轮询）。 */
class NodesStatusViewModel(
    private val stateSource: StateSource,
    private val scope: CoroutineScope,
) {
  private val _ui = MutableStateFlow(NodesStatusUiState())
  val ui: StateFlow<NodesStatusUiState> = _ui.asStateFlow()

  private var lastStatus: IpnState.Status? = null
  private var refreshJob: Job? = null

  init {
    scope.launch {
      combine(stateSource.state, stateSource.prefs, stateSource.netmap) { state, prefs, netmap ->
            Triple(state, prefs, netmap)
          }
          .collect { (state, prefs, netmap) ->
            _ui.update { it.copy(rows = mapRows(netmap, prefs, state)) }
          }
    }
  }

  /** 进入页面时调用（每次入页一次，与刷新按钮同等语义）。 */
  fun onEnter() {
    refresh()
  }

  fun refresh() {
    if (refreshJob?.isActive == true) return
    _ui.update { it.copy(loading = true, error = null) }
    refreshJob = scope.launch {
      stateSource
          .refreshOnce()
          .onSuccess { status ->
            lastStatus = status
            _ui.update {
              it.copy(
                  rows =
                      mapRows(
                          stateSource.netmap.value,
                          stateSource.prefs.value,
                          stateSource.state.value,
                      ),
                  loading = false,
                  loaded = true,
                  error = null,
              )
            }
          }
          .onFailure { e ->
            _ui.update {
              it.copy(
                  loading = false,
                  loaded = true,
                  error = TszhStrings.nodeRefreshFailed(e.message),
              )
            }
          }
    }
  }

  private fun mapRows(
      netmap: Netmap.NetworkMap?,
      prefs: Ipn.Prefs?,
      state: Ipn.State,
  ): List<NodeRow> = NodeRowMapper.rows(netmap, lastStatus, prefs, BackendStateMapper.from(state))
}
