// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package tszhnetcheck

import (
	"encoding/json"
	"testing"
	"time"

	"tailscale.com/net/netcheck"
	"tailscale.com/tailcfg"
	"tailscale.com/types/opt"
)

func testDERPMap() *tailcfg.DERPMap {
	return &tailcfg.DERPMap{Regions: map[tailcfg.DERPRegionID]*tailcfg.DERPRegion{
		1: {RegionID: 1, RegionCode: "hkg", RegionName: "Hong Kong"},
		2: {RegionID: 2, RegionCode: "tok", RegionName: "Tokyo"},
		3: {RegionID: 3},
	}}
}

func TestMapTypical(t *testing.T) {
	rep := &netcheck.Report{
		UDP:           true,
		IPv4:          true,
		IPv6:          false,
		OSHasIPv6:     true,
		IPv6CanSend:   false,
		PreferredDERP: 1,
		RegionLatency: netcheck.RegionLatency{
			1: 83800000 * time.Nanosecond,  // 83.8 ms
			2: 150000000 * time.Nanosecond, // 150.0 ms
			3: 30000000 * time.Nanosecond,  // 30.0 ms
		},
		UPnP: opt.True,
		PMP:  opt.False,
		PCP:  opt.Empty,
	}
	out := Map(rep, testDERPMap())
	if out.Error != "" {
		t.Fatalf("unexpected error: %q", out.Error)
	}
	if out.UDP == nil || !*out.UDP || out.IPv4 == nil || !*out.IPv4 || out.IPv6 == nil || *out.IPv6 {
		t.Fatalf("flags wrong: udp=%v ipv4=%v ipv6=%v", out.UDP, out.IPv4, out.IPv6)
	}
	if !out.OSHasIPv6 || out.IPv6CanSend {
		t.Errorf("IPv6 support flags wrong: osHasIPv6=%v ipv6CanSend=%v", out.OSHasIPv6, out.IPv6CanSend)
	}
	if out.NearestDerp != "hkg" {
		t.Errorf("NearestDerp = %q, want hkg", out.NearestDerp)
	}
	if out.PortMapping != "UPnP: 是，NAT-PMP: 否" {
		t.Errorf("PortMapping = %q", out.PortMapping)
	}
	if len(out.Derp) != 3 {
		t.Fatalf("len(Derp) = %d, want 3", len(out.Derp))
	}
	if out.Derp[0].Name != "derp-3" || out.Derp[0].LatencyMs != 30.0 {
		t.Errorf("derp[0] = %+v", out.Derp[0])
	}
	if out.Derp[1].Name != "hkg" || out.Derp[1].LatencyMs != 83.8 || out.Derp[1].Location != "Hong Kong" {
		t.Errorf("derp[1] = %+v", out.Derp[1])
	}
	if out.Derp[2].Name != "tok" || out.Derp[2].LatencyMs != 150.0 {
		t.Errorf("derp[2] = %+v", out.Derp[2])
	}
}

func TestMapEmptyAndNil(t *testing.T) {
	out := Map(nil, nil)
	if out.Error == "" {
		t.Errorf("nil report should produce error")
	}
	if out.UDP != nil || out.IPv4 != nil || out.IPv6 != nil {
		t.Errorf("nil report flags should be nil")
	}

	out = Map(&netcheck.Report{}, nil)
	if out.Error != "" {
		t.Errorf("empty report error = %q", out.Error)
	}
	if out.UDP == nil || *out.UDP || out.IPv4 == nil || *out.IPv4 || out.IPv6 == nil || *out.IPv6 {
		t.Errorf("empty report flags should be explicit false: %v %v %v", out.UDP, out.IPv4, out.IPv6)
	}
	if out.Derp == nil || len(out.Derp) != 0 {
		t.Errorf("Derp should be empty non-nil slice, got %#v", out.Derp)
	}
	if out.NearestDerp != "" {
		t.Errorf("NearestDerp = %q, want empty", out.NearestDerp)
	}
}

func TestMapRoundingAndTieSort(t *testing.T) {
	dm := &tailcfg.DERPMap{Regions: map[tailcfg.DERPRegionID]*tailcfg.DERPRegion{
		1: {RegionID: 1, RegionCode: "bbb"},
		2: {RegionID: 2, RegionCode: "aaa"},
	}}
	rep := &netcheck.Report{
		RegionLatency: netcheck.RegionLatency{
			1: 83860000 * time.Nanosecond,
			2: 83860000 * time.Nanosecond,
		},
	}
	out := Map(rep, dm)
	if len(out.Derp) != 2 {
		t.Fatalf("len = %d", len(out.Derp))
	}
	if out.Derp[0].Name != "aaa" || out.Derp[1].Name != "bbb" {
		t.Errorf("tie sort wrong: %+v", out.Derp)
	}
	if out.Derp[0].LatencyMs != 83.9 {
		t.Errorf("rounding = %v, want 83.9", out.Derp[0].LatencyMs)
	}
}

func TestMapJSONShape(t *testing.T) {
	rep := &netcheck.Report{
		UDP:           false,
		IPv4:          true,
		IPv6:          false,
		PreferredDERP: 1,
		RegionLatency: netcheck.RegionLatency{1: 10 * time.Millisecond},
	}
	out := Map(rep, testDERPMap())
	b, err := json.Marshal(out)
	if err != nil {
		t.Fatalf("marshal: %v", err)
	}
	var m map[string]any
	if err := json.Unmarshal(b, &m); err != nil {
		t.Fatalf("unmarshal: %v", err)
	}
	for _, key := range []string{"udp", "ipv4", "ipv6", "osHasIPv6", "ipv6CanSend", "nearestDerp", "derp"} {
		if _, ok := m[key]; !ok {
			t.Errorf("missing JSON key %q in %s", key, string(b))
		}
	}
	if m["udp"] != false {
		t.Errorf("udp = %v, want false (omitempty must not drop false)", m["udp"])
	}
	if _, ok := m["error"]; ok {
		t.Errorf("error should be omitted on success: %s", string(b))
	}
}

func TestErrorReportJSON(t *testing.T) {
	b, err := json.Marshal(ErrorReport("boom"))
	if err != nil {
		t.Fatalf("marshal: %v", err)
	}
	var m map[string]any
	if err := json.Unmarshal(b, &m); err != nil {
		t.Fatalf("unmarshal: %v", err)
	}
	if m["error"] != "boom" {
		t.Errorf("error = %v", m["error"])
	}
	if _, ok := m["derp"]; !ok {
		t.Errorf("derp field should be present: %s", string(b))
	}
}
