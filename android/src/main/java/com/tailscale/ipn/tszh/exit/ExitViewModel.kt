// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.exit

import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.data.LocalApiPort
import com.tailscale.ipn.tszh.data.StateSource
import com.tailscale.ipn.ui.model.Ipn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExitUiState(
    val items: List<ExitNodeItem> = emptyList(),
    val current: ExitNodeItem? = null,
    val prefsLoaded: Boolean = false,
    val applying: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
) {
  val canApply: Boolean
    get() = prefsLoaded && !applying
}

/**
 * 出口切换 VM：候选/当前出口来自官方 bus（netmap + prefs）实时映射； 写操作互斥、离线出口拒绝、未知 ID 拒绝、同当前 Noop；不乐观改状态（以 prefs 流为准）。
 */
class ExitViewModel(
    private val stateSource: StateSource,
    private val api: LocalApiPort,
    private val scope: CoroutineScope,
) {
  private val _ui = MutableStateFlow(ExitUiState())
  val ui: StateFlow<ExitUiState> = _ui.asStateFlow()

  private var applyJob: Job? = null

  init {
    scope.launch {
      combine(stateSource.netmap, stateSource.prefs) { netmap, prefs -> netmap to prefs }
          .collect { (netmap, prefs) ->
            val items = ExitNodeMapper.candidates(netmap, prefs)
            val current = ExitNodeMapper.current(items)
            _ui.update { it.copy(items = items, current = current, prefsLoaded = prefs != null) }
          }
    }
  }

  /** targetId 为 null/空串表示关闭出口节点。 */
  fun apply(targetId: String?) {
    val ui = _ui.value
    if (ui.applying) return
    if (!ui.prefsLoaded) {
      _ui.update { it.copy(error = TszhStrings.EXIT_NOT_READY, notice = null) }
      return
    }
    when (val decision = ExitNodeMapper.validateApply(targetId, ui.items, ui.current)) {
      is ExitApplyDecision.RejectOffline -> {
        _ui.update {
          it.copy(error = TszhStrings.exitOfflineRejected(decision.host), notice = null)
        }
        return
      }
      ExitApplyDecision.RejectUnknown -> {
        _ui.update { it.copy(error = TszhStrings.EXIT_UNKNOWN_REJECTED, notice = null) }
        return
      }
      ExitApplyDecision.Noop -> {
        _ui.update { it.copy(error = null) }
        return
      }
      ExitApplyDecision.AllowClose -> runApply(targetId = null)
      is ExitApplyDecision.AllowEnable -> runApply(targetId = decision.id)
    }
  }

  fun clearMessages() {
    _ui.update { it.copy(error = null, notice = null) }
  }

  private fun runApply(targetId: String?) {
    _ui.update { it.copy(applying = true, error = null, notice = null) }
    applyJob = scope.launch {
      val result: Result<Unit> =
          try {
            if (targetId == null) {
              api.setUseExitNode(false).map { Unit }
            } else {
              val masked = Ipn.MaskedPrefs().apply { ExitNodeID = targetId }
              api.editPrefs(masked).map { Unit }
            }
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Result.failure(e)
          }
      result
          .onSuccess {
            val notice =
                if (targetId == null) {
                  TszhStrings.EXIT_CLOSED
                } else {
                  val host = _ui.value.items.firstOrNull { it.id == targetId }?.host ?: targetId
                  TszhStrings.exitEnabled(host)
                }
            _ui.update { it.copy(applying = false, error = null, notice = notice) }
          }
          .onFailure { e ->
            _ui.update {
              it.copy(
                  applying = false,
                  notice = null,
                  error = TszhStrings.exitApplyFailed(e.message),
              )
            }
          }
    }
  }
}
