package main

import (
	"encoding/json"
	"log"
	"net"
	"net/http"
	"strings"
	"sync"
	"time"

	"tszh-tray/tailscale"
)

// 面板走本地 HTTP：WebView2 打开 http://127.0.0.1:<port>/，页面用 fetch 取数据。
// 每个 HTTP 请求都是独立 goroutine，跑 CLI 时不会卡 UI 线程；比 webview Bind 桥稳定。
// 只监听 127.0.0.1 回环、随机端口，外部无法访问。

// apiResp Go -> 前端的统一响应。
type apiResp struct {
	OK      bool                    `json:"ok"`
	Error   string                  `json:"error,omitempty"`
	Status  *tailscale.Status       `json:"status,omitempty"`
	Service *tailscale.ServiceState `json:"service,omitempty"`
	Pref    *tailscale.Pref         `json:"pref,omitempty"`
	Text    string                  `json:"text,omitempty"`
}

func writeJSON(w http.ResponseWriter, v interface{}) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	_ = json.NewEncoder(w).Encode(v)
}

func respOK(status *tailscale.Status, text string) apiResp {
	return apiResp{OK: true, Status: status, Text: text}
}

func respErr(err error, text string) apiResp {
	if err == nil {
		return apiResp{OK: false, Error: text}
	}
	return apiResp{OK: false, Error: err.Error(), Text: text}
}

// handleAPI 分发 /api/<op>。
func handleAPI(op string, r *http.Request) apiResp {
	arg := r.URL.Query().Get("arg")
	switch op {
	case "status":
		st, err := tailscale.GetStatus()
		if err != nil {
			return respErr(err, "")
		}
		return respOK(st, "")

	case "netcheck":
		out, err := tailscale.Netcheck()
		if err != nil {
			return respErr(err, out)
		}
		return respOK(nil, out)

	case "ping":
		if arg == "" {
			return apiResp{OK: false, Error: "缺少目标 IP"}
		}
		out, err := tailscale.Ping(arg)
		if err != nil {
			return respErr(err, out)
		}
		return respOK(nil, out)

	case "exitlist":
		out, err := tailscale.ExitNodeList()
		if err != nil {
			return respErr(err, out)
		}
		return respOK(nil, out)

	case "exitset":
		out, err := tailscale.ExitNodeSet(arg) // 空=关闭
		if err != nil {
			return respErr(err, out)
		}
		return respOK(nil, out)

	case "connect":
		out, err := tailscale.Connect("")
		if err != nil {
			return respErr(err, out)
		}
		return respOK(nil, out)

	case "disconnect":
		out, err := tailscale.Down()
		if err != nil {
			return respErr(err, out)
		}
		return respOK(nil, out)

	case "svcstatus":
		st := tailscale.ServiceStatus()
		return apiResp{OK: true, Service: &st}

	case "svcstart":
		out, err := tailscale.ServiceStart()
		if err != nil {
			return respErr(err, out)
		}
		return respOK(nil, "服务已启动")
	case "svcstop":
		out, err := tailscale.ServiceStop()
		if err != nil {
			return respErr(err, out)
		}
		return respOK(nil, "服务已停止")
	case "svcrestart":
		out, err := tailscale.ServiceRestart()
		if err != nil {
			return respErr(err, out)
		}
		return respOK(nil, "服务已重启")

	case "prefs":
		p, err := tailscale.PGet()
		if err != nil {
			return respErr(err, "")
		}
		return apiResp{OK: true, Pref: p}

	case "prefsset":
		// arg 形如 "dns=1" / "dns=0" / "lan=1" / "lan=0"
		parts := strings.SplitN(arg, "=", 2)
		if len(parts) != 2 || (parts[1] != "0" && parts[1] != "1") {
			return apiResp{OK: false, Error: "偏好参数缺失（形如 dns=1 / lan=0）"}
		}
		which := parts[0]
		on := parts[1] == "1"
		out, err := tailscale.PSet(which, on)
		if err != nil {
			return respErr(err, out)
		}
		msg := "偏好已更新"
		if which == "dns" {
			state := "已开启"
			if !on {
				state = "已关闭"
			}
			msg = "DNS 走 Tailscale：" + state
		} else {
			state := "已开启"
			if !on {
				state = "已关闭"
			}
			msg = "允许访问本地网络：" + state
		}
		return respOK(nil, msg)
	}
	return apiResp{OK: false, Error: "未知操作: " + op}
}

// startPanelServer 的关闭函数释放监听器及请求；随机端口不是授权机制。
func startPanelServer(indexHTML string) (string, func()) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		log.Println("panel listen:", err)
		return "", func() {}
	}
	base := "http://" + ln.Addr().String()
	mux := http.NewServeMux()
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/" {
			http.NotFound(w, r)
			return
		}
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store")
		_, _ = w.Write([]byte(indexHTML))
	})
	mux.HandleFunc("/assets/logo.png", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "image/png")
		_, _ = w.Write(logo256PNG)
	})
	var mutation sync.Mutex
	mux.HandleFunc("/api/", func(w http.ResponseWriter, r *http.Request) {
		op := strings.TrimPrefix(r.URL.Path, "/api/")
		if mutatingOp(op) {
			if r.Method != http.MethodPost {
				w.Header().Set("Allow", http.MethodPost)
				http.Error(w, "POST required", http.StatusMethodNotAllowed)
				return
			}
			if r.Header.Get("Origin") != base {
				http.Error(w, "invalid origin", http.StatusForbidden)
				return
			}
			mutation.Lock()
			defer mutation.Unlock()
		} else if r.Method != http.MethodGet {
			http.Error(w, "GET required", http.StatusMethodNotAllowed)
			return
		}
		w.Header().Set("Cache-Control", "no-store")
		writeJSON(w, handleAPI(op, r))
	})
	srv := &http.Server{Handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Host != ln.Addr().String() {
			http.Error(w, "invalid host", http.StatusForbidden)
			return
		}
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("X-Frame-Options", "DENY")
		mux.ServeHTTP(w, r)
	}), ReadHeaderTimeout: 5 * time.Second, IdleTimeout: 30 * time.Second}
	go func() { _ = srv.Serve(ln) }()
	return base + "/", func() { _ = srv.Close() }
}

func mutatingOp(op string) bool {
	switch op {
	case "connect", "disconnect", "exitset", "prefsset", "svcstart", "svcstop", "svcrestart":
		return true
	}
	return false
}
