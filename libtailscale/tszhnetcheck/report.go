// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

// Package tszhnetcheck 提供 TailscaleZH 的 netcheck 结果映射（纯 Go，无 Android cgo 依赖，便于主机单测）。
package tszhnetcheck

import (
	"fmt"
	"math"
	"sort"
	"strings"
	"time"

	"tailscale.com/net/netcheck"
	"tailscale.com/tailcfg"
	"tailscale.com/types/opt"
)

type DerpLatency struct {
	Name      string  `json:"name"`
	LatencyMs float64 `json:"latencyMs"`
	Location  string  `json:"location,omitempty"`
}

type Report struct {
	UDP         *bool         `json:"udp,omitempty"`
	IPv4        *bool         `json:"ipv4,omitempty"`
	IPv6        *bool         `json:"ipv6,omitempty"`
	OSHasIPv6   bool          `json:"osHasIPv6"`
	IPv6CanSend bool          `json:"ipv6CanSend"`
	PortMapping string        `json:"portMapping,omitempty"`
	NearestDerp string        `json:"nearestDerp,omitempty"`
	Derp        []DerpLatency `json:"derp"`
	Error       string        `json:"error,omitempty"`
}

// ErrorReport builds the JSON error response (always HTTP 200 with error field).
func ErrorReport(message string) Report {
	return Report{Derp: []DerpLatency{}, Error: message}
}

func regionName(regionID tailcfg.DERPRegionID, dm *tailcfg.DERPMap) string {
	if dm != nil {
		if r := dm.Regions[regionID]; r != nil {
			if r.RegionCode != "" {
				return strings.ToLower(r.RegionCode)
			}
			if r.RegionName != "" {
				return r.RegionName
			}
		}
	}
	return fmt.Sprintf("derp-%d", regionID)
}

func regionLocation(regionID tailcfg.DERPRegionID, dm *tailcfg.DERPMap) string {
	if dm != nil {
		if r := dm.Regions[regionID]; r != nil {
			return r.RegionName
		}
	}
	return ""
}

func FormatPortMapping(upnp, pmp, pcp opt.Bool) string {
	parts := make([]string, 0, 3)
	add := func(name string, b opt.Bool) {
		if v, ok := b.Get(); ok {
			if v {
				parts = append(parts, name+": 是")
			} else {
				parts = append(parts, name+": 否")
			}
		}
	}
	add("UPnP", upnp)
	add("NAT-PMP", pmp)
	add("PCP", pcp)
	return strings.Join(parts, "，")
}

// Map converts a netcheck report + DERP map into the stable JSON model consumed by the Android UI.
func Map(rep *netcheck.Report, dm *tailcfg.DERPMap) Report {
	if rep == nil {
		return ErrorReport("netcheck 无结果")
	}
	udp := rep.UDP
	ipv4 := rep.IPv4
	ipv6 := rep.IPv6
	out := Report{
		UDP:         &udp,
		IPv4:        &ipv4,
		IPv6:        &ipv6,
		OSHasIPv6:   rep.OSHasIPv6,
		IPv6CanSend: rep.IPv6CanSend,
		PortMapping: FormatPortMapping(rep.UPnP, rep.PMP, rep.PCP),
		Derp:        []DerpLatency{},
	}
	if rep.PreferredDERP != 0 {
		out.NearestDerp = regionName(rep.PreferredDERP, dm)
	}
	for regionID, lat := range rep.RegionLatency {
		ms := float64(lat) / float64(time.Millisecond)
		ms = math.Round(ms*10) / 10
		out.Derp = append(out.Derp, DerpLatency{
			Name:      regionName(regionID, dm),
			LatencyMs: ms,
			Location:  regionLocation(regionID, dm),
		})
	}
	sort.Slice(out.Derp, func(i, j int) bool {
		if out.Derp[i].LatencyMs != out.Derp[j].LatencyMs {
			return out.Derp[i].LatencyMs < out.Derp[j].LatencyMs
		}
		return out.Derp[i].Name < out.Derp[j].Name
	})
	return out
}
