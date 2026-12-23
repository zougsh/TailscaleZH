// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.status

import com.tailscale.ipn.tszh.core.ServerUrlPolicy
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.data.LocalApiPort
import com.tailscale.ipn.tszh.data.StateSource
import com.tailscale.ipn.tszh.nodes.NodeRowMapper
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnState
import com.tailscale.ipn.ui.model.Netmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NetStatusUiState(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val report: NetcheckReport? = null,
    val error: String? = null,
    val hostName: String = "—",
    val tailscaleIps: String = "—",
    val kernelVersion: String = "未知",
    val controlServer: String = "未知（未核实）",
    val relay: String = "—",
)

/**
 * 本机状态页 VM：进入页面/点「重新体检」各触发一次；顺序为 currentProfile（服务器显示）→ status（本机中继） →
 * netcheck；任一步失败不阻塞其余步骤；并发合并；离页取消并丢弃陈旧结果；无定时轮询。
 */
class NetStatusViewModel(
    private val stateSource: StateSource,
    private val api: LocalApiPort,
    private val scope: CoroutineScope,
) {
  private val _ui = MutableStateFlow(NetStatusUiState())
  val ui: StateFlow<NetStatusUiState> = _ui.asStateFlow()

  private var loadJob: Job? = null
  private var requestSeq = 0L
  private var profileServer: String? = null
  private var lastStatus: IpnState.Status? = null

  init {
    scope.launch {
      combine(
              stateSource.state,
              stateSource.netmap,
              stateSource.prefs,
              stateSource.kernelVersion,
          ) { _, netmap, prefs, kernel ->
            BaseSnapshot(netmap, prefs, kernel)
          }
          .collect { snap ->
            _ui.update {
              it.copy(
                  hostName = hostName(snap.netmap),
                  tailscaleIps = ips(snap.netmap),
                  kernelVersion = TszhStrings.unknownIfBlank(snap.kernel),
                  controlServer = serverDisplay(snap.prefs),
                  relay = relayDisplay(),
              )
            }
          }
    }
  }

  /** 进入页面时调用。 */
  fun onEnter() {
    load()
  }

  fun load() {
    if (loadJob?.isActive == true) return
    val requestId = ++requestSeq
    _ui.update { it.copy(loading = true, error = null) }
    loadJob = scope.launch {
      val profileResult =
          try {
            stateSource.currentProfile()
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Result.failure(e)
          }
      if (requestId != requestSeq) return@launch
      profileServer = profileResult.getOrNull()?.ControlURL
      _ui.update { it.copy(controlServer = serverDisplay(stateSource.prefs.value)) }

      val statusResult =
          try {
            stateSource.refreshOnce()
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Result.failure(e)
          }
      if (requestId != requestSeq) return@launch
      statusResult.getOrNull()?.let { lastStatus = it }
      _ui.update { it.copy(relay = relayDisplay()) }

      val netResult =
          try {
            api.netcheck()
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Result.failure(e)
          }
      if (requestId != requestSeq) return@launch
      netResult
          .onSuccess { report ->
            if (!report.error.isNullOrBlank()) {
              _ui.update {
                it.copy(
                    loading = false,
                    loaded = true,
                    error = TszhStrings.netcheckFailed(report.error),
                )
              }
            } else {
              _ui.update { it.copy(loading = false, loaded = true, report = report, error = null) }
            }
          }
          .onFailure { e ->
            _ui.update {
              it.copy(
                  loading = false,
                  loaded = true,
                  error = TszhStrings.netcheckFailed(e.message),
              )
            }
          }
    }
  }

  /** 离页回调：取消进行中的体检并丢弃陈旧结果。 */
  fun onLeave() {
    requestSeq++
    loadJob?.cancel()
    loadJob = null
    _ui.update { it.copy(loading = false) }
  }

  private data class BaseSnapshot(
      val netmap: Netmap.NetworkMap?,
      val prefs: Ipn.Prefs?,
      val kernel: String?,
  )

  private fun hostName(netmap: Netmap.NetworkMap?): String =
      netmap?.SelfNode?.let { NodeRowMapper.displayHost(it) } ?: "—"

  private fun ips(netmap: Netmap.NetworkMap?): String {
    val self = netmap?.SelfNode ?: return "—"
    val list =
        listOfNotNull(self.primaryIPv4Address, self.primaryIPv6Address).filter { it.isNotBlank() }
    return if (list.isEmpty()) "—" else list.joinToString(", ")
  }

  private fun serverDisplay(prefs: Ipn.Prefs?): String {
    val candidate = profileServer?.takeIf { it.isNotBlank() } ?: prefs?.ControlURL
    val valid = ServerUrlPolicy.normalizeAndValidate(candidate) ?: return "未知（未核实）"
    return valid
  }

  private fun relayDisplay(): String = lastStatus?.Self?.Relay?.takeIf { it.isNotBlank() } ?: "—"
}
