// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TopTab(val label: String) {
  NODES("节点"),
  NET("网络"),
  PREFS("设置"),
  REGISTER("注册"),
  HELP("说明"),
}

enum class NodesSubTab(val label: String) {
  STATUS("节点状态"),
  SPEEDTEST("节点测速"),
}

enum class NetSubTab(val label: String) {
  STATUS("本机状态"),
  SPLIT("应用分流"),
}

enum class RegisterSubTab(val label: String) {
  BROWSER("浏览器"),
  AUTHKEY("接入码"),
}

data class TabState(
    val top: TopTab = TopTab.NODES,
    val nodesSub: NodesSubTab = NodesSubTab.STATUS,
    val netSub: NetSubTab = NetSubTab.STATUS,
    val registerSub: RegisterSubTab = RegisterSubTab.BROWSER,
)

/** 五页签 + 子页签状态：切换顶层保留各页子状态；返回键逐级回退（对齐 PC 版 curSubTab 语义）。 */
class TabStateHolder {
  private val _state = MutableStateFlow(TabState())
  val state: StateFlow<TabState> = _state.asStateFlow()

  fun selectTop(tab: TopTab) {
    _state.value = _state.value.copy(top = tab)
  }

  fun selectNodesSub(sub: NodesSubTab) {
    _state.value = _state.value.copy(nodesSub = sub)
  }

  fun selectNetSub(sub: NetSubTab) {
    _state.value = _state.value.copy(netSub = sub)
  }

  fun selectRegisterSub(sub: RegisterSubTab) {
    _state.value = _state.value.copy(registerSub = sub)
  }

  fun canBack(): Boolean {
    val s = _state.value
    val subNotDefault =
        when (s.top) {
          TopTab.NODES -> s.nodesSub != NodesSubTab.STATUS
          TopTab.NET -> s.netSub != NetSubTab.STATUS
          TopTab.REGISTER -> s.registerSub != RegisterSubTab.BROWSER
          TopTab.PREFS,
          TopTab.HELP -> false
        }
    return subNotDefault || s.top != TopTab.NODES
  }

  /** 返回 true 表示事件被消费（子页签回默认 → 顶层回 NODES）；false 交系统处理（退出）。 */
  fun onBack(): Boolean {
    if (!canBack()) return false
    val s = _state.value
    val resetSub =
        when (s.top) {
          TopTab.NODES ->
              if (s.nodesSub != NodesSubTab.STATUS) s.copy(nodesSub = NodesSubTab.STATUS) else null
          TopTab.NET ->
              if (s.netSub != NetSubTab.STATUS) s.copy(netSub = NetSubTab.STATUS) else null
          TopTab.REGISTER ->
              if (s.registerSub != RegisterSubTab.BROWSER)
                  s.copy(registerSub = RegisterSubTab.BROWSER)
              else null
          TopTab.PREFS,
          TopTab.HELP -> null
        }
    _state.value = resetSub ?: s.copy(top = TopTab.NODES)
    return true
  }
}
