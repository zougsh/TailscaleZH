// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.help

import com.tailscale.ipn.BuildConfig
import com.tailscale.ipn.tszh.data.StateSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HelpUiState(
    val appVersion: String = BuildConfig.VERSION_NAME,
    val kernelVersion: String = "未知",
)

/** 使用说明/关于页 VM：应用版本来自 BuildConfig，内核版本来自官方 bus（缺失显示「未知」）。 */
class HelpViewModel(
    stateSource: StateSource,
    scope: CoroutineScope,
    appVersion: String = BuildConfig.VERSION_NAME,
) {
  private val _ui =
      MutableStateFlow(
          HelpUiState(
              appVersion = appVersion,
              kernelVersion = kernelVersionText(stateSource.kernelVersion.value),
          )
      )
  val ui: StateFlow<HelpUiState> = _ui.asStateFlow()

  init {
    scope.launch {
      stateSource.kernelVersion.collect { version ->
        _ui.update { it.copy(kernelVersion = kernelVersionText(version)) }
      }
    }
  }

  companion object {
    fun kernelVersionText(version: String?): String = if (version.isNullOrBlank()) "未知" else version
  }
}
