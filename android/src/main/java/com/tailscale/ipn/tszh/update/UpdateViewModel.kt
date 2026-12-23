// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.update

import com.tailscale.ipn.tszh.data.KeyValueStore
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface UpdateUiState {
  /** 还没查过，或没有比当前更新的版本。 */
  data object Idle : UpdateUiState

  data object Checking : UpdateUiState

  data object UpToDate : UpdateUiState

  /** 检查失败：只在「说明」页行内显示，不弹窗。 */
  data class CheckFailed(val message: String) : UpdateUiState

  data class Available(val info: UpdateInfo) : UpdateUiState

  /** 等用户去系统设置允许「安装未知应用」；返回后自动继续下载。 */
  data object NeedInstallPermission : UpdateUiState

  data class Downloading(val version: String, val received: Long, val total: Long) : UpdateUiState

  data class DownloadFailed(val message: String) : UpdateUiState

  data object Installing : UpdateUiState
}

/**
 * 自动升级 VM：回前台时查一次（持久化 24 小时节流），有新版本弹提示；用户点「立即更新」后下载、校验并调起 系统安装。不设定时器、不轮询：[onAppForeground]
 * 之外没有任何自动动作。
 */
class UpdateViewModel(
    private val source: UpdateSource,
    private val installer: UpdateInstallerPort,
    private val store: KeyValueStore,
    private val apkFile: File,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val checkIntervalMs: Long = CHECK_INTERVAL_MS,
) {
  private val _ui = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
  val ui: StateFlow<UpdateUiState> = _ui.asStateFlow()

  /** 是否弹升级对话框：发现新版本（或用户点了「更新」）为 true；「稍后再说」后为 false，只在说明页留提示。 */
  private val _dialogVisible = MutableStateFlow(false)
  val dialogVisible: StateFlow<Boolean> = _dialogVisible.asStateFlow()

  private var info: UpdateInfo? = null
  private var downloadJob: Job? = null

  // 每次下载一个代次：旧下载协程（可能卡在不可打断的阻塞 I/O）晚到收尾时，不得删掉/覆盖新尝试的
  // 安装包、界面状态或调起重复安装。latestAttempt 是最近一次尝试的编号；0 表示最近一次尝试已被取消
  // 且没有新尝试接手（此时旧尝试收尾可以清掉自己留下的文件）。
  @Volatile private var attemptSeq = 0L
  @Volatile private var latestAttempt = 0L

  init {
    // 进程重建/上次异常退出留下的安装包与半成品不跨进程使用（系统安装会话一旦提交就已自带数据，删它无妨）。
    apkFile.absoluteFile.parentFile?.listFiles()?.forEach { it.delete() }
  }

  /** 回到前台：距上次检查满 24 小时才查（手动检查不受此限）。 */
  fun onAppForeground() {
    // 授权引导/下载/安装途中不自动检查（避免把授权等待状态顶掉或打断下载）。
    if (
        busy() ||
            _ui.value is UpdateUiState.NeedInstallPermission ||
            _ui.value is UpdateUiState.Installing
    ) {
      return
    }
    val now = clock()
    val last = store.getLong(KEY_LAST_CHECK_MS, 0L)
    // 上次检查时间为 0/负数、在未来（时钟回拨）或持久化值损坏（如 Long.MIN_VALUE）一律视为已过期，
    // 免得溢出后永远不再检查。
    if (last <= 0L || last > now || now - last >= checkIntervalMs) check()
  }

  /** 手动检查（「说明」页按钮）。 */
  fun checkNow() = check()

  private fun check() {
    val state = _ui.value
    if (state is UpdateUiState.Checking || busy()) return
    _ui.value = UpdateUiState.Checking
    scope.launch {
      // 先记时间再联网：网络不通时不至于每次回前台都重试。
      store.putLong(KEY_LAST_CHECK_MS, clock())
      val found =
          try {
            source.fetchUpdate()
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            applyCheckFailure(e)
            return@launch
          }
      applyResult(found)
    }
  }

  private fun applyResult(found: UpdateInfo?) {
    if (found == null) {
      info = null
      latestAttempt = 0L
      apkFile.delete()
      _ui.value = UpdateUiState.UpToDate
      return
    }
    val previous = info
    info = found
    _ui.value = UpdateUiState.Available(found)
    // 同一版本用户已点过「稍后再说」就不再弹窗；换了新版本才再次提示。
    if (previous?.version != found.version) _dialogVisible.value = true
  }

  private fun applyCheckFailure(e: Exception) {
    // 网络抖动不应抹掉已发现的更新：保留上次结果，只附带失败原因。
    val current = info
    _ui.value =
        if (current != null) {
          UpdateUiState.Available(current)
        } else {
          UpdateUiState.CheckFailed(friendly(e))
        }
  }

  /** 用户点「立即更新」/「更新」/「重试」。 */
  fun startUpdate() {
    val current = info ?: return
    if (busy()) return
    _dialogVisible.value = true
    if (installer.canRequestPackageInstalls()) startDownload(current)
    else _ui.value = UpdateUiState.NeedInstallPermission
  }

  /** 从「安装未知应用」设置页返回。 */
  fun onInstallPermissionResult() {
    val current = info
    if (_ui.value is UpdateUiState.NeedInstallPermission && current != null) {
      if (installer.canRequestPackageInstalls()) startDownload(current)
      else _ui.value = UpdateUiState.Available(current)
    }
  }

  private fun startDownload(current: UpdateInfo) {
    val attempt = ++attemptSeq
    latestAttempt = attempt
    downloadJob?.cancel()
    downloadJob = scope.launch {
      _ui.value = UpdateUiState.Downloading(current.version, 0, -1)
      try {
        source.download(current, apkFile) { received, total ->
          if (latestAttempt == attempt) {
            _ui.update { state ->
              if (state is UpdateUiState.Downloading) state.copy(received = received, total = total)
              else state
            }
          }
        }
      } catch (e: CancellationException) {
        if (latestAttempt != attempt && latestAttempt == 0L) {
          // 已取消且没有新尝试接管：清掉可能留下的旧文件；有新尝试时绝不能动它的文件。
          apkFile.delete()
        }
        throw e
      } catch (e: Exception) {
        if (latestAttempt != attempt) {
          // 旧尝试的收尾：只清理自己（若无新尝试接管）留下的文件，不碰状态、不碰新尝试的安装包。
          if (latestAttempt == 0L) apkFile.delete()
          return@launch
        }
        apkFile.delete()
        _ui.value = UpdateUiState.DownloadFailed(friendly(e))
        return@launch
      }
      // 下载成功：取消若没来得及打断（例如还卡在建连）或已有新尝试接管，不留安装包、不调起系统安装。
      if (latestAttempt != attempt) {
        if (latestAttempt == 0L) apkFile.delete()
        return@launch
      }
      install(current, attempt)
    }
  }

  private suspend fun install(current: UpdateInfo, attempt: Long) {
    _ui.value = UpdateUiState.Installing
    try {
      installer.install(apkFile, current)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      if (latestAttempt != attempt) return
      apkFile.delete()
      _ui.value = UpdateUiState.DownloadFailed(friendly(e))
      return
    }
    if (latestAttempt != attempt) return
    // 已交给系统确认：装成功进程会被换成新版本；用户在系统界面取消则回到「有新版本」的行内提示。
    _dialogVisible.value = false
    _ui.value = UpdateUiState.Available(current)
  }

  fun cancelDownload() {
    if (_ui.value !is UpdateUiState.Downloading) return
    val current = info ?: return
    // 立即作废旧代次并通知源断开：旧协程之后无论正常返回还是失败，看到代次不符都不再碰文件/状态/安装。
    latestAttempt = 0L
    source.cancelDownload() // 打断阻塞中的网络读
    downloadJob?.cancel() // 还卡在建连阶段（响应尚未登记、断不开）时也立即收尾
    // 立刻回到「有新版本」，用户可以马上重试。
    _ui.value = UpdateUiState.Available(current)
  }

  /** 「稍后再说」：关掉对话框，说明页仍保留更新入口。 */
  fun dismissDialog() {
    _dialogVisible.value = false
  }

  private fun busy(): Boolean =
      downloadJob?.isActive == true || _ui.value is UpdateUiState.Installing

  private fun friendly(e: Throwable): String =
      when (e) {
        is UpdateException -> e.message ?: "升级失败"
        is IllegalArgumentException -> e.message ?: "升级清单无效"
        is SecurityException -> e.message ?: "安装包未通过校验"
        else -> "网络不可用或升级源无法访问"
      }

  companion object {
    const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
    const val KEY_LAST_CHECK_MS = "update_last_check_ms"
  }
}
