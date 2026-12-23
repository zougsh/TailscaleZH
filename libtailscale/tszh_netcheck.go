// Copyright © 2026 1TaxChina
// SPDX-License-Identifier: MIT

package libtailscale

import (
	"context"
	"encoding/json"
	"net/http"
	"time"

	"github.com/tailscale/tailscale-android/libtailscale/tszhnetcheck"
	"tailscale.com/net/netcheck"
	"tailscale.com/types/logger"
)

// serveTszhNetcheck 处理 GET /localapi/v0/tszh-netcheck：始终返回 200 + JSON；
// 失败时 JSON 带 error 字段，由客户端转中文提示。
func (a *App) serveTszhNetcheck(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	if r.Method != http.MethodGet {
		w.WriteHeader(http.StatusMethodNotAllowed)
		_ = json.NewEncoder(w).Encode(tszhnetcheck.ErrorReport("仅支持 GET"))
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), 15*time.Second)
	defer cancel()
	_ = json.NewEncoder(w).Encode(a.runTszhNetcheck(ctx))
}

func (a *App) runTszhNetcheck(ctx context.Context) tszhnetcheck.Report {
	backend := a.backend
	if backend == nil {
		return tszhnetcheck.ErrorReport("内核尚未就绪")
	}
	dm := backend.DERPMap()
	if dm == nil || len(dm.Regions) == 0 {
		return tszhnetcheck.ErrorReport("DERP 地图不可用")
	}
	mon := backend.NetMon()
	if mon == nil {
		return tszhnetcheck.ErrorReport("网络监视器不可用")
	}
	// 每次新建独立 Client，避免 GetReport 不允许并发调用的限制。
	c := &netcheck.Client{
		NetMon:      mon,
		Logf:        logger.Discard,
		UseDNSCache: false,
	}
	// tailscale.com v1.107 起 netcheck.Client 不再自带 UDP socket/收包循环；
	// 必须通过 Standalone 创建（IPv4/IPv6）socket 并驱动 ReceiveSTUNPacket，否则 SendPacket 为 nil，
	// 所有 STUN 探针会被跳过（表现为 UDP 打洞=不支持且各中继延迟缺失）。
	if err := c.Standalone(ctx, ":0"); err != nil {
		return tszhnetcheck.ErrorReport("UDP 探测初始化失败：" + err.Error())
	}
	rep, err := c.GetReport(ctx, dm, nil)
	if err != nil {
		return tszhnetcheck.ErrorReport(err.Error())
	}
	return tszhnetcheck.Map(rep, dm)
}
