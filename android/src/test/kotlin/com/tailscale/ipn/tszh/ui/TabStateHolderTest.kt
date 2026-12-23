// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabStateHolderTest {
  @Test
  fun defaultState() {
    val h = TabStateHolder()
    assertEquals(TabState(), h.state.value)
    assertEquals(TopTab.NODES, h.state.value.top)
    assertEquals(NodesSubTab.STATUS, h.state.value.nodesSub)
    assertEquals(NetSubTab.STATUS, h.state.value.netSub)
    assertEquals(RegisterSubTab.BROWSER, h.state.value.registerSub)
    assertFalse(h.canBack())
  }

  @Test
  fun selectingTopKeepsSubTabStates() {
    val h = TabStateHolder()
    h.selectNetSub(NetSubTab.SPLIT)
    h.selectRegisterSub(RegisterSubTab.AUTHKEY)
    h.selectTop(TopTab.PREFS)
    h.selectTop(TopTab.NET)
    assertEquals(NetSubTab.SPLIT, h.state.value.netSub)
    h.selectTop(TopTab.REGISTER)
    assertEquals(RegisterSubTab.AUTHKEY, h.state.value.registerSub)
    h.selectTop(TopTab.NODES)
    assertEquals(NodesSubTab.STATUS, h.state.value.nodesSub)
  }

  @Test
  fun backFromNodesSubTabReturnsToDefaultSub() {
    val h = TabStateHolder()
    h.selectNodesSub(NodesSubTab.SPEEDTEST)
    assertTrue(h.canBack())
    assertTrue(h.onBack())
    assertEquals(TopTab.NODES, h.state.value.top)
    assertEquals(NodesSubTab.STATUS, h.state.value.nodesSub)
    assertFalse(h.canBack())
    assertFalse(h.onBack())
  }

  @Test
  fun backFromNetSubTabThenTop() {
    val h = TabStateHolder()
    h.selectTop(TopTab.NET)
    h.selectNetSub(NetSubTab.SPLIT)
    assertTrue(h.onBack())
    assertEquals(TopTab.NET, h.state.value.top)
    assertEquals(NetSubTab.STATUS, h.state.value.netSub)
    assertTrue(h.onBack())
    assertEquals(TopTab.NODES, h.state.value.top)
    assertFalse(h.onBack())
  }

  @Test
  fun backFromRegisterSubTabThenTop() {
    val h = TabStateHolder()
    h.selectTop(TopTab.REGISTER)
    h.selectRegisterSub(RegisterSubTab.AUTHKEY)
    assertTrue(h.onBack())
    assertEquals(TopTab.REGISTER, h.state.value.top)
    assertEquals(RegisterSubTab.BROWSER, h.state.value.registerSub)
    assertTrue(h.onBack())
    assertEquals(TopTab.NODES, h.state.value.top)
  }

  @Test
  fun backFromTabsWithoutSubTabsReturnsToNodes() {
    val h = TabStateHolder()
    h.selectTop(TopTab.PREFS)
    assertTrue(h.onBack())
    assertEquals(TopTab.NODES, h.state.value.top)
    h.selectTop(TopTab.HELP)
    assertTrue(h.onBack())
    assertEquals(TopTab.NODES, h.state.value.top)
  }

  @Test
  fun retainedInactiveSubTabDoesNotConsumeBackOnNodes() {
    val h = TabStateHolder()
    h.selectTop(TopTab.NET)
    h.selectNetSub(NetSubTab.SPLIT)
    h.selectTop(TopTab.NODES)
    assertFalse(h.canBack())
    assertFalse(h.onBack())
    assertEquals(NetSubTab.SPLIT, h.state.value.netSub)
  }

  @Test
  fun topTabLabelsAreMobileFriendly() {
    assertEquals(listOf("节点", "网络", "设置", "注册", "说明"), TopTab.entries.map { it.label })
    assertEquals(listOf("节点状态", "节点测速"), NodesSubTab.entries.map { it.label })
    assertEquals(listOf("本机状态", "应用分流"), NetSubTab.entries.map { it.label })
    assertEquals(listOf("浏览器", "接入码"), RegisterSubTab.entries.map { it.label })
  }
}
