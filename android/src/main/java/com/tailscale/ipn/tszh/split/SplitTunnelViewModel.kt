// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.split

import com.tailscale.ipn.tszh.connect.VpnPort
import com.tailscale.ipn.tszh.core.TszhStrings
import com.tailscale.ipn.tszh.data.StateSource
import com.tailscale.ipn.ui.model.Ipn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 分流模式：全部 / 排除所选 / 仅所选（全部 = 排除所选且不选任何应用，存储仍只用 allowSelected + selected）。 */
enum class SplitMode {
  ALL,
  EXCLUDE,
  INCLUDE,
}

/** 应用列表的展示状态（UI 只按此分支，不依赖字段组合的先后顺序）。 */
enum class AppListState {
  /** 首次读取，或没有可占位的旧列表时重读。 */
  LOADING,
  /** 读取完成却没有任何应用：通常是系统限制读取应用列表（如小米「获取应用列表」未授权），需引导去授权。 */
  UNAVAILABLE,
  /** 没有旧列表时读取失败；有旧列表时静默刷新，不进入此状态。 */
  FAILED,
  /** 已有应用列表。 */
  READY,
}

data class SplitTunnelUiState(
    val loadingApps: Boolean = true,
    val apps: List<InstalledAppItem> = emptyList(),
    val query: String = "",
    val allowSelected: Boolean = false,
    val selected: Set<String> = emptySet(),
    val builtInDisallowed: Set<String> = emptySet(),
    val mdmLocked: Boolean = false,
    val showModeConfirm: Boolean = false,
    /** 读取应用列表失败（只决定列表状态，不影响已加载的列表）。 */
    val loadError: String? = null,
    /** 保存或重启隧道失败（与列表状态分离，避免列表/搜索/筛选被吞掉）。 */
    val applyError: String? = null,
    /** 是否显示系统应用；默认隐藏，避免列表被大量系统应用淹没。 */
    val showSystemApps: Boolean = false,
    /** 只看已选择的应用，便于逐个取消。 */
    val selectedOnly: Boolean = false,
    /** 最近一次成功保存的模式与选择；草稿与它不同即为有未应用的更改。 */
    val savedAllowSelected: Boolean = false,
    val savedSelected: Set<String> = emptySet(),
    /** 已保存但还没有在活动隧道上生效，需要重启隧道。 */
    val restartPending: Boolean = false,
    /** 草稿选了「排除所选」但还没勾任何应用（仅 UI 用，不落盘）。 */
    val excludeChosen: Boolean = false,
) {
  /** 当前草稿模式。 */
  val mode: SplitMode
    get() =
        when {
          allowSelected -> SplitMode.INCLUDE
          selected.isNotEmpty() || excludeChosen -> SplitMode.EXCLUDE
          else -> SplitMode.ALL
        }

  /** 草稿是否偏离已保存配置（改回原值会自动回到未修改）。 */
  val dirty: Boolean
    get() = allowSelected != savedAllowSelected || selected != savedSelected

  /** 「应用」按钮是否可点：有未保存草稿，或已保存但等待重启生效。 */
  val canApply: Boolean
    get() = !mdmLocked && (dirty || restartPending)

  fun isChecked(packageName: String): Boolean =
      (!allowSelected && packageName in builtInDisallowed) || packageName in selected

  fun isToggleEnabled(packageName: String): Boolean =
      !mdmLocked && packageName !in builtInDisallowed

  val visibleApps: List<InstalledAppItem>
    get() {
      val q = query.trim()
      return apps.filter { app ->
        // 「只看已选择」优先于系统应用隐藏：已选中的系统应用/内置项也要能看到并取消，
        // 否则勾选系统应用后关掉「显示系统应用」就再也找不到它。
        val matchesFilter =
            if (selectedOnly) isChecked(app.packageName) else showSystemApps || !app.isSystem
        matchesFilter &&
            (q.isEmpty() ||
                app.name.contains(q, ignoreCase = true) ||
                app.packageName.contains(q, ignoreCase = true))
      }
    }

  val summary: String
    get() = TszhStrings.splitSummary(allowSelected, selected.size, mdmLocked)

  val appList: AppListState
    get() =
        when {
          loadingApps -> AppListState.LOADING
          loadError != null -> AppListState.FAILED
          apps.isEmpty() -> AppListState.UNAVAILABLE
          else -> AppListState.READY
        }
}

/**
 * 应用分流 VM：选择/切模式只改本地草稿，用户点「应用」后才保存；VPN 正在运行时重启一次隧道使其生效。
 * 离开页面丢弃未应用的草稿；已保存但重启失败的配置保留待生效标记，在状态就绪/重新进入/回到前台时补重启。
 */
class SplitTunnelViewModel(
    private val stateSource: StateSource,
    private val vpn: VpnPort,
    private val gateway: SplitTunnelGateway,
    private val appsSource: InstalledAppsSource,
    private val scope: CoroutineScope,
) {
  private val initialConfig = gateway.read()
  private val initialStoredSelected = initialConfig.selected
  private val initialSelected = initialStoredSelected - initialConfig.builtInDisallowed
  private val _ui =
      MutableStateFlow(
          SplitTunnelUiState(
              allowSelected = initialConfig.allowSelected,
              // 上游内置固定排除项不由用户维护（排除模式由 IPNService 自动补齐）
              selected = initialSelected,
              builtInDisallowed = initialConfig.builtInDisallowed,
              mdmLocked = initialConfig.mdmLocked,
              savedAllowSelected = initialConfig.allowSelected,
              savedSelected = initialSelected,
          )
      )
  val ui: StateFlow<SplitTunnelUiState> = _ui.asStateFlow()

  private var appsLoaded = false
  private var appsLoading = false
  private var pendingMode: SplitMode? = null
  private var restartInFlight = false

  init {
    // 历史存储中若混入内置固定排除项，先按当前规则规范化；这是数据迁移，不算用户改动。
    if (initialSelected != initialStoredSelected) {
      runCatching { gateway.save(initialConfig.allowSelected, initialSelected) }
    }
    scope.launch { stateSource.state.collect { state -> onState(state) } }
  }

  /** 进入选择页：刷新 MDM 状态与应用列表（保留旧列表占位，失败不打断），并补做待生效的重启。 */
  fun onEnter() {
    refreshMdmLocked()
    ensureAppsLoaded(force = true)
    tryApplyPendingRestart()
  }

  fun reloadApps() = ensureAppsLoaded(force = true)

  /** 回到前台（如从系统权限页返回）：列表为空或上次读取失败时重新读取，并尝试补做待生效重启。 */
  fun onResume() {
    if (appsLoading) return
    val ui = _ui.value
    if (ui.apps.isEmpty() || ui.loadError != null) ensureAppsLoaded(force = true)
    tryApplyPendingRestart()
  }

  fun ensureAppsLoaded(force: Boolean = false) {
    if (appsLoading) return
    if (appsLoaded && !force) return
    // 没有可占位的旧列表（首次读取或上次为空）才进入加载态；静默刷新保留旧列表
    val coldLoad = !appsLoaded || _ui.value.apps.isEmpty()
    appsLoading = true
    if (coldLoad) _ui.update { it.copy(loadingApps = true, loadError = null) }
    scope.launch {
      val result =
          try {
            Result.success(appsSource.load())
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Result.failure(e)
          }
      appsLoading = false
      result
          .onSuccess { loaded ->
            appsLoaded = true
            val apps = loaded.distinctBy { it.packageName }
            val installed = apps.map { it.packageName }.toSet()
            val current = _ui.value
            // 空列表多半是系统限制读取（见 AppListState.UNAVAILABLE），不能据此把已选应用当成已卸载清掉
            val canPrune = installed.isNotEmpty()
            val prunedSaved =
                if (canPrune) current.savedSelected.intersect(installed) else current.savedSelected
            var savedSelected = current.savedSelected
            var saveFailed = false
            if (prunedSaved != savedSelected) {
              // 卸载应用的清理直接落盘（属于数据迁移，不算用户草稿改动），避免反复进入/离开时一直脏。
              try {
                gateway.save(current.savedAllowSelected, prunedSaved)
                savedSelected = prunedSaved
              } catch (_: Exception) {
                saveFailed = true
              }
            }
            val prunedDraft =
                if (canPrune) current.selected.intersect(installed) else current.selected
            _ui.update {
              it.copy(
                  loadingApps = false,
                  apps = apps,
                  selected = prunedDraft,
                  savedSelected = savedSelected,
                  applyError = if (saveFailed) TszhStrings.SPLIT_SAVE_FAILED else it.applyError,
                  loadError = null,
              )
            }
          }
          .onFailure {
            if (coldLoad) {
              _ui.update { it.copy(loadingApps = false, loadError = TszhStrings.SPLIT_LOAD_FAILED) }
            }
          }
    }
  }

  fun onQueryChanged(query: String) {
    _ui.update { it.copy(query = query) }
  }

  fun setShowSystemApps(value: Boolean) {
    _ui.update { it.copy(showSystemApps = value) }
  }

  fun setSelectedOnly(value: Boolean) {
    _ui.update { it.copy(selectedOnly = value) }
  }

  fun setSelected(packageName: String, checked: Boolean) {
    if (refreshMdmLocked()) return
    val ui = _ui.value
    if (packageName in ui.builtInDisallowed) return
    val updated = if (checked) ui.selected + packageName else ui.selected - packageName
    if (updated == ui.selected) return
    _ui.update { it.copy(selected = updated, applyError = null) }
  }

  fun requestModeSwitch(allowSelected: Boolean) {
    requestMode(if (allowSelected) SplitMode.INCLUDE else SplitMode.EXCLUDE)
  }

  /** 选「全部应用」：清空选择，等同默认不限制分流。 */
  fun requestAllApps() {
    requestMode(SplitMode.ALL)
  }

  private fun requestMode(target: SplitMode) {
    if (refreshMdmLocked()) return
    val ui = _ui.value
    if (ui.mode == target) return
    if (ui.selected.isEmpty()) {
      applyModeSwitch(target)
    } else {
      pendingMode = target
      _ui.update { it.copy(showModeConfirm = true) }
    }
  }

  fun confirmModeSwitch() {
    val ui = _ui.value
    if (!ui.showModeConfirm) return
    val target = pendingMode ?: return
    pendingMode = null
    _ui.update { it.copy(showModeConfirm = false) }
    applyModeSwitch(target)
  }

  fun cancelModeSwitch() {
    pendingMode = null
    _ui.update { it.copy(showModeConfirm = false) }
  }

  private fun applyModeSwitch(mode: SplitMode) {
    _ui.update {
      it.copy(
          allowSelected = mode == SplitMode.INCLUDE,
          selected = emptySet(),
          excludeChosen = mode == SplitMode.EXCLUDE,
          applyError = null,
      )
    }
  }

  /**
   * 用户点「应用」：保存当前模式与选择；VPN 正在运行时重启一次隧道使分流生效。 若隧道正在启动（Starting），保存后保留待生效标记，等进入 Running 后自动补一次重启。
   *
   * @return true 表示已保存（无活动隧道时下次连接生效，或已重启/等待自动补重启），页面可以关闭； false 表示保存或重启失败，页面保留并显示错误。
   */
  fun applyChanges(): Boolean {
    val ui = _ui.value
    if (ui.mdmLocked) {
      _ui.update { it.copy(restartPending = false, applyError = null) }
      return true
    }
    if (!ui.dirty && !ui.restartPending) return true
    if (ui.dirty) {
      try {
        gateway.save(ui.allowSelected, ui.selected)
      } catch (_: Exception) {
        _ui.update { it.copy(applyError = TszhStrings.SPLIT_SAVE_FAILED) }
        return false
      }
      _ui.update {
        it.copy(
            savedAllowSelected = it.allowSelected,
            savedSelected = it.selected,
            excludeChosen =
                if (!it.allowSelected && it.selected.isEmpty()) false else it.excludeChosen,
            applyError = null,
        )
      }
    }
    return when (stateSource.state.value) {
      Ipn.State.Running -> if (vpn.isActive()) attemptRestart() else clearRestartPending()
      Ipn.State.Starting,
      Ipn.State.Stopping -> {
        _ui.update { it.copy(restartPending = true, applyError = null) }
        true
      }
      else -> clearRestartPending()
    }
  }

  /** 离开选择页：丢弃未应用的草稿并恢复默认筛选；已保存但待重启的标记保留给状态监听补生效。 */
  fun onLeave() {
    pendingMode = null
    _ui.update {
      it.copy(
          query = "",
          showModeConfirm = false,
          showSystemApps = false,
          selectedOnly = false,
          allowSelected = it.savedAllowSelected,
          selected = it.savedSelected,
          excludeChosen = false,
          applyError = null,
      )
    }
  }

  private fun onState(state: Ipn.State) {
    when (state) {
      Ipn.State.Running -> {
        val ui = _ui.value
        if (!ui.restartPending) return
        if (ui.mdmLocked || !vpn.isActive()) {
          // 无活动隧道时下次连接会读取已保存配置，不需要重启
          _ui.update { it.copy(restartPending = false, applyError = null) }
          return
        }
        tryApplyPendingRestart()
      }
      Ipn.State.Stopped,
      Ipn.State.NeedsLogin,
      Ipn.State.NeedsMachineAuth,
      Ipn.State.InUseOtherUser,
      Ipn.State.NoState -> {
        if (_ui.value.restartPending) {
          _ui.update { it.copy(restartPending = false, applyError = null) }
        }
      }
      // Starting/Stopping：隧道过渡中，保留待生效标记等进入 Running 后再补重启
      else -> Unit
    }
  }

  private fun tryApplyPendingRestart() {
    val ui = _ui.value
    if (!ui.restartPending || restartInFlight || ui.mdmLocked) return
    if (stateSource.state.value != Ipn.State.Running || !vpn.isActive()) return
    attemptRestart()
  }

  private fun attemptRestart(): Boolean {
    if (restartInFlight) return false
    restartInFlight = true
    val restarted =
        try {
          gateway.restartVpn()
        } catch (_: Exception) {
          false
        } finally {
          restartInFlight = false
        }
    if (restarted) {
      _ui.update { it.copy(restartPending = false, applyError = null) }
      return true
    }
    _ui.update {
      it.copy(restartPending = true, applyError = TszhStrings.SPLIT_APPLY_RESTART_FAILED)
    }
    return false
  }

  private fun clearRestartPending(): Boolean {
    _ui.update { it.copy(restartPending = false, applyError = null) }
    return true
  }

  private fun refreshMdmLocked(): Boolean {
    val locked =
        try {
          gateway.read().mdmLocked
        } catch (_: Exception) {
          _ui.value.mdmLocked
        }
    if (locked != _ui.value.mdmLocked) {
      pendingMode = null
      _ui.update {
        it.copy(
            mdmLocked = locked,
            showModeConfirm = if (locked) false else it.showModeConfirm,
            restartPending = if (locked) false else it.restartPending,
            applyError = if (locked) null else it.applyError,
        )
      }
    }
    return locked
  }
}
