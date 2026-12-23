// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.exit

import com.tailscale.ipn.tszh.testutil.NodeFixtures
import com.tailscale.ipn.ui.model.Ipn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExitNodeMapperTest {
  private val selfNode =
      NodeFixtures.node(id = "self", computedName = "my-phone", ipv4 = "100.64.0.4")
  private val exitA =
      NodeFixtures.node(id = "a", computedName = "exit-a", ipv4 = "100.64.0.10", exitNode = true)
  private val exitB =
      NodeFixtures.node(id = "b", computedName = "exit-b", ipv4 = "100.64.0.11", exitNode = true)
  private val exitC =
      NodeFixtures.node(
          id = "c",
          computedName = "exit-c",
          ipv4 = "100.64.0.12",
          exitNode = true,
          online = false,
      )
  private val exitNullOnline =
      NodeFixtures.node(
          id = "n",
          computedName = "exit-null",
          ipv4 = "100.64.0.13",
          exitNode = true,
          online = null,
      )
  private val normalNode =
      NodeFixtures.node(id = "normal", computedName = "normal", ipv4 = "100.64.0.20")
  private val mullvadExit =
      NodeFixtures.node(
          id = "m",
          computedName = "fra.mullvad.ts.net",
          ipv4 = "100.64.0.30",
          exitNode = true,
      )
  private val emptyIdExit =
      NodeFixtures.node(
          id = "",
          key = "k",
          computedName = "empty-id",
          ipv4 = "100.64.0.31",
          exitNode = true,
      )

  @Test
  fun candidatesFilterAndSort() {
    val netmap =
        NodeFixtures.netmap(
            selfNode,
            listOf(exitC, normalNode, exitA, mullvadExit, exitB, emptyIdExit),
        )
    val items = ExitNodeMapper.candidates(netmap, Ipn.Prefs())
    assertEquals(listOf("a", "b", "c"), items.map { it.id })
    assertEquals(listOf("exit-a", "exit-b", "exit-c"), items.map { it.host })
    assertEquals(listOf(true, true, false), items.map { it.online })
    assertTrue(items.none { it.selected })
  }

  @Test
  fun onlineNullTreatedAsOffline() {
    val items =
        ExitNodeMapper.candidates(
            NodeFixtures.netmap(selfNode, listOf(exitNullOnline)),
            Ipn.Prefs(),
        )
    assertEquals(1, items.size)
    assertFalse(items[0].online)
  }

  @Test
  fun currentResolutionUsesActiveExitNodeIdOnly() {
    val netmap = NodeFixtures.netmap(selfNode, listOf(exitA, exitB))

    val active = ExitNodeMapper.candidates(netmap, Ipn.Prefs(ExitNodeID = "b"))
    assertEquals("b", ExitNodeMapper.current(active)!!.id)
    assertTrue(active.first { it.id == "b" }.selected)
    assertFalse(active.first { it.id == "a" }.selected)

    val priorOnly = ExitNodeMapper.candidates(netmap, Ipn.Prefs(InternalExitNodePrior = "b"))
    assertNull(ExitNodeMapper.current(priorOnly))
    assertTrue(priorOnly.none { it.selected })

    val missing = ExitNodeMapper.candidates(netmap, Ipn.Prefs(ExitNodeID = "missing"))
    assertNull(ExitNodeMapper.current(missing))

    val nullPrefs = ExitNodeMapper.candidates(netmap, null)
    assertNull(ExitNodeMapper.current(nullPrefs))
  }

  @Test
  fun emptyNetmapYieldsNoCandidates() {
    assertTrue(ExitNodeMapper.candidates(null, Ipn.Prefs()).isEmpty())
    assertTrue(ExitNodeMapper.candidates(NodeFixtures.netmap(selfNode), Ipn.Prefs()).isEmpty())
  }

  @Test
  fun validateApplyMatrix() {
    val items =
        ExitNodeMapper.candidates(
            NodeFixtures.netmap(selfNode, listOf(exitA, exitB, exitC, exitNullOnline)),
            Ipn.Prefs(ExitNodeID = "a"),
        )
    val currentA = ExitNodeMapper.current(items)

    assertEquals(ExitApplyDecision.AllowClose, ExitNodeMapper.validateApply(null, items, currentA))
    assertEquals(ExitApplyDecision.AllowClose, ExitNodeMapper.validateApply("", items, currentA))
    assertEquals(
        ExitApplyDecision.RejectUnknown,
        ExitNodeMapper.validateApply("zzz", items, currentA),
    )
    assertEquals(
        ExitApplyDecision.RejectOffline("exit-c"),
        ExitNodeMapper.validateApply("c", items, currentA),
    )
    assertEquals(
        ExitApplyDecision.RejectOffline("exit-null"),
        ExitNodeMapper.validateApply("n", items, currentA),
    )
    assertEquals(
        ExitApplyDecision.AllowEnable("b"),
        ExitNodeMapper.validateApply("b", items, currentA),
    )
    assertEquals(ExitApplyDecision.Noop, ExitNodeMapper.validateApply("a", items, currentA))
    assertEquals(
        ExitApplyDecision.AllowEnable("a"),
        ExitNodeMapper.validateApply("a", items, null),
    )

    val currentOffline =
        ExitNodeMapper.current(
            ExitNodeMapper.candidates(
                NodeFixtures.netmap(selfNode, listOf(exitC)),
                Ipn.Prefs(ExitNodeID = "c"),
            )
        )
    assertEquals(
        ExitApplyDecision.AllowClose,
        ExitNodeMapper.validateApply(null, items, currentOffline),
    )
  }
}
