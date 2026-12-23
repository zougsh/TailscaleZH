// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package com.tailscale.ipn.tszh.testutil

import com.tailscale.ipn.ui.model.IpnState
import com.tailscale.ipn.ui.model.Netmap
import com.tailscale.ipn.ui.model.Tailcfg

object NodeFixtures {
  fun node(
      id: String,
      key: String = "key-$id",
      computedName: String? = null,
      name: String = "",
      ipv4: String? = null,
      ipv6: String? = null,
      os: String? = null,
      hostname: String? = null,
      online: Boolean? = true,
      location: Tailcfg.Location? = null,
      exitNode: Boolean = false,
  ): Tailcfg.Node {
    val addrs = mutableListOf<String>()
    if (ipv4 != null) addrs.add("$ipv4/32")
    if (ipv6 != null) addrs.add("$ipv6/128")
    return Tailcfg.Node(
        StableID = id,
        Key = key,
        Name = name,
        ComputedName = computedName,
        Addresses = addrs.takeIf { it.isNotEmpty() },
        AllowedIPs = if (exitNode) listOf("0.0.0.0/0", "::/0") else null,
        Hostinfo = Tailcfg.Hostinfo(OS = os, Hostname = hostname, Location = location),
        Online = online,
    )
  }

  fun netmap(
      self: Tailcfg.Node,
      peers: List<Tailcfg.Node> = emptyList(),
  ): Netmap.NetworkMap =
      Netmap.NetworkMap(
          SelfNode = self,
          Peers = peers,
          Domain = "tail.ts.net",
          UserProfiles = emptyMap(),
          TKAEnabled = false,
      )

  fun status(
      self: IpnState.PeerStatus? = null,
      peers: Map<String, IpnState.PeerStatus> = emptyMap(),
  ): IpnState.Status = IpnState.Status(Self = self, Peer = peers)
}
