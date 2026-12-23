// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.nodes

import com.tailscale.ipn.tszh.core.BackendUiState
import com.tailscale.ipn.tszh.testutil.NodeFixtures
import com.tailscale.ipn.ui.model.Ipn
import com.tailscale.ipn.ui.model.IpnState
import com.tailscale.ipn.ui.model.Tailcfg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NodeRowMapperTest {
  private val selfNode =
      NodeFixtures.node(
          id = "self",
          computedName = "my-phone",
          name = "my-phone.tail.ts.net.",
          ipv4 = "100.64.0.4",
          os = "android",
      )

  @Test
  fun nullNetmapReturnsEmpty() {
    assertTrue(NodeRowMapper.rows(null, null, null, BackendUiState.Running).isEmpty())
  }

  @Test
  fun selfRowMapsFieldsWhenRunning() {
    val status = NodeFixtures.status(self = IpnState.PeerStatus(CurAddr = "1.1.1.1:41641"))
    val rows =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode),
            status,
            Ipn.Prefs(),
            BackendUiState.Running,
        )
    assertEquals(1, rows.size)
    val row = rows[0]
    assertEquals("my-phone", row.host)
    assertEquals("100.64.0.4", row.ip)
    assertEquals("android", row.os)
    assertTrue(row.online)
    assertEquals(ConnUi.Direct, row.conn)
    assertTrue(row.isSelf)
    assertFalse(row.isExitActive)
  }

  @Test
  fun selfRowOfflineWhenBackendStoppedOrUnknown() {
    for (backend in listOf(BackendUiState.Stopped, BackendUiState.Unknown)) {
      val rows =
          NodeRowMapper.rows(
              NodeFixtures.netmap(selfNode),
              null,
              Ipn.Prefs(),
              backend,
          )
      assertEquals("backend=$backend", 1, rows.size)
      assertFalse("backend=$backend", rows[0].online)
      assertEquals("backend=$backend", ConnUi.None, rows[0].conn)
    }
  }

  @Test
  fun peerOnlineWithCurAddrIsDirect() {
    val peer =
        NodeFixtures.node(id = "p1", computedName = "peer-a", ipv4 = "100.64.0.5", os = "windows")
    val status =
        NodeFixtures.status(
            peers = mapOf("key-p1" to IpnState.PeerStatus(CurAddr = "2.2.2.2:1234"))
        )
    val rows =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode, listOf(peer)),
            status,
            Ipn.Prefs(),
            BackendUiState.Running,
        )
    val row = rows[1]
    assertEquals("peer-a", row.host)
    assertEquals("100.64.0.5", row.ip)
    assertEquals("windows", row.os)
    assertTrue(row.online)
    assertEquals(ConnUi.Direct, row.conn)
    assertFalse(row.isSelf)
  }

  @Test
  fun peerOnlineRelayOnlyIsPending() {
    val peer = NodeFixtures.node(id = "p1", computedName = "peer-a", ipv4 = "100.64.0.5")
    val status = NodeFixtures.status(peers = mapOf("key-p1" to IpnState.PeerStatus(Relay = "hkg")))
    val rows =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode, listOf(peer)),
            status,
            Ipn.Prefs(),
            BackendUiState.Running,
        )
    assertEquals(ConnUi.Pending, rows[1].conn)
  }

  @Test
  fun peerOfflineHasNoConnectionModeEvenWithStatusFields() {
    val peer =
        NodeFixtures.node(id = "p1", computedName = "peer-a", ipv4 = "100.64.0.5", online = false)
    val status =
        NodeFixtures.status(
            peers = mapOf("key-p1" to IpnState.PeerStatus(CurAddr = "2.2.2.2:1234", Relay = "hkg"))
        )
    val rows =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode, listOf(peer)),
            status,
            Ipn.Prefs(),
            BackendUiState.Running,
        )
    assertFalse(rows[1].online)
    assertEquals(ConnUi.None, rows[1].conn)
  }

  @Test
  fun missingFieldsUseFallbacks() {
    val hostnameOnly =
        NodeFixtures.node(
            id = "p1",
            computedName = "",
            name = "",
            hostname = "hn-1",
        )
    val ipOnly = NodeFixtures.node(id = "p2", computedName = null, name = "", ipv4 = "100.64.0.9")
    val nothing = NodeFixtures.node(id = "p3", computedName = "", name = "", os = "  ")
    val rows =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode, listOf(hostnameOnly, ipOnly, nothing)),
            null,
            Ipn.Prefs(),
            BackendUiState.Running,
        )
    val byId = rows.associateBy { it.id }
    assertEquals("hn-1", byId["p1"]!!.host)
    assertEquals(NodeRowMapper.DASH, byId["p1"]!!.ip)
    assertEquals(NodeRowMapper.DASH, byId["p1"]!!.os)

    assertEquals("100.64.0.9", byId["p2"]!!.host)
    assertEquals("100.64.0.9", byId["p2"]!!.ip)

    assertEquals(NodeRowMapper.UNNAMED, byId["p3"]!!.host)
    assertEquals(NodeRowMapper.DASH, byId["p3"]!!.ip)
    assertEquals(NodeRowMapper.DASH, byId["p3"]!!.os)
  }

  @Test
  fun displayHostTrimsTrailingDot() {
    assertEquals(
        "node-x",
        NodeRowMapper.displayHost(NodeFixtures.node(id = "p1", computedName = "node-x.")),
    )
    assertEquals(
        "full.tail.ts.net",
        NodeRowMapper.displayHost(
            NodeFixtures.node(id = "p2", computedName = null, name = "full.tail.ts.net.")
        ),
    )
  }

  @Test
  fun ipv6OnlyNodeUsesIpv6() {
    val peer = NodeFixtures.node(id = "p1", computedName = "v6", ipv6 = "fd7a:115c:a1e0::1")
    val rows =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode, listOf(peer)),
            null,
            Ipn.Prefs(),
            BackendUiState.Running,
        )
    assertEquals("fd7a:115c:a1e0::1", rows[1].ip)
  }

  @Test
  fun mullvadNodesAreFilteredOut() {
    val byName =
        NodeFixtures.node(id = "m1", computedName = "fra.mullvad.ts.net", ipv4 = "100.64.0.99")
    val byLocation =
        NodeFixtures.node(
            id = "m2",
            computedName = "geo-node",
            ipv4 = "100.64.0.98",
            location = Tailcfg.Location(Country = "Germany"),
        )
    val normal = NodeFixtures.node(id = "p1", computedName = "normal", ipv4 = "100.64.0.5")
    val rows =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode, listOf(byName, byLocation, normal)),
            null,
            Ipn.Prefs(),
            BackendUiState.Running,
        )
    assertEquals(listOf("my-phone", "normal"), rows.map { it.host })
  }

  @Test
  fun sortingSelfFirstPeersByNameCaseInsensitiveThenId() {
    val peers =
        listOf(
            NodeFixtures.node(id = "z", computedName = "zebra"),
            NodeFixtures.node(id = "a", computedName = "Alpha"),
            NodeFixtures.node(id = "b", computedName = "beta"),
            NodeFixtures.node(id = "same-b", computedName = "same"),
            NodeFixtures.node(id = "same-a", computedName = "same"),
        )
    val rows =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode, peers),
            null,
            Ipn.Prefs(),
            BackendUiState.Running,
        )
    assertEquals(
        listOf("my-phone", "Alpha", "beta", "same", "same", "zebra"),
        rows.map { it.host },
    )
    assertEquals(listOf("self", "a", "b", "same-a", "same-b", "z"), rows.map { it.id })
  }

  @Test
  fun exitBadgeUsesPrefsActiveExitNode() {
    val p1 = NodeFixtures.node(id = "p1", computedName = "exit-a", ipv4 = "100.64.0.5")
    val p2 = NodeFixtures.node(id = "p2", computedName = "exit-b", ipv4 = "100.64.0.6")
    val prefs = Ipn.Prefs(ExitNodeID = "p1")
    val rows =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode, listOf(p1, p2)),
            null,
            prefs,
            BackendUiState.Running,
        )
    assertTrue(rows.first { it.id == "p1" }.isExitActive)
    assertFalse(rows.first { it.id == "p2" }.isExitActive)
    assertFalse(rows[0].isExitActive)
  }

  @Test
  fun exitBadgePrefsTakePrecedenceOverStatusFallback() {
    val p1 = NodeFixtures.node(id = "p1", computedName = "exit-a", ipv4 = "100.64.0.5")
    val status =
        NodeFixtures.status(peers = mapOf("key-p1" to IpnState.PeerStatus(ExitNode = true)))

    val withEmptyPrefs =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode, listOf(p1)),
            status,
            Ipn.Prefs(),
            BackendUiState.Running,
        )
    assertFalse(withEmptyPrefs[1].isExitActive)

    val withNullPrefs =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode, listOf(p1)),
            status,
            null,
            BackendUiState.Running,
        )
    assertTrue(withNullPrefs[1].isExitActive)
  }

  @Test
  fun selfNeverGetsExitBadge() {
    val rows =
        NodeRowMapper.rows(
            NodeFixtures.netmap(selfNode),
            null,
            Ipn.Prefs(ExitNodeID = "self"),
            BackendUiState.Running,
        )
    assertFalse(rows[0].isExitActive)
  }

  @Test
  fun connOfMatrix() {
    assertEquals(ConnUi.None, NodeRowMapper.connOf(null, true))
    assertEquals(ConnUi.None, NodeRowMapper.connOf(IpnState.PeerStatus(CurAddr = "x"), false))
    assertEquals(ConnUi.Direct, NodeRowMapper.connOf(IpnState.PeerStatus(CurAddr = "x"), true))
    assertEquals(ConnUi.Pending, NodeRowMapper.connOf(IpnState.PeerStatus(Relay = "hkg"), true))
    assertEquals(ConnUi.None, NodeRowMapper.connOf(IpnState.PeerStatus(), true))
    assertEquals(
        ConnUi.Direct,
        NodeRowMapper.connOf(IpnState.PeerStatus(CurAddr = "x", Relay = "hkg"), true),
    )
  }
}
