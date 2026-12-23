// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.prefs

import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.data.AppLogPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class LogUiState(
    val text: String = "",
    val loaded: Boolean = false,
    val error: String? = null,
)

/** 运行日志页 VM：读取/清空 AppLog、分享当前文本（空白不可分享）。 */
class LogViewModel(
    private val log: AppLogPort,
    @Suppress("unused") private val scope: CoroutineScope,
) {
  private val _ui = MutableStateFlow(LogUiState())
  val ui: StateFlow<LogUiState> = _ui.asStateFlow()

  private val _shareEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
  val shareEvents: SharedFlow<String> = _shareEvents.asSharedFlow()

  fun load() {
    val text =
        try {
          log.readTail(MAX_TAIL_LINES)
        } catch (e: Exception) {
          _ui.update { it.copy(loaded = true, error = TszhStrings.LOG_READ_FAILED) }
          return
        }
    _ui.value = LogUiState(text = text, loaded = true, error = null)
  }

  fun refresh() {
    load()
  }

  fun clear() {
    try {
      log.clear()
    } catch (e: Exception) {
      _ui.update { it.copy(error = TszhStrings.LOG_CLEAR_FAILED) }
      return
    }
    _ui.value = LogUiState(text = "", loaded = true, error = null)
  }

  fun share() {
    val text = _ui.value.text
    if (text.isBlank()) return
    _shareEvents.tryEmit(text)
  }

  companion object {
    const val MAX_TAIL_LINES = 500
  }
}
