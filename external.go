package main

import (
	"fmt"
	"net/url"
	"strings"
	"unsafe"

	"TailscaleZH/tailscale"

	"golang.org/x/sys/windows"
)

var procShellExecuteW = windows.NewLazySystemDLL("shell32.dll").NewProc("ShellExecuteW")
var currentLoginServer = tailscale.ActualLoginServer

func validateExternalURL(raw string) error {
	u, err := url.Parse(raw)
	if err != nil || u.Scheme != "https" || u.Host == "" || u.User != nil || u.Opaque != "" {
		return fmt.Errorf("仅允许打开当前控制服务器或官方登录页的 HTTPS 页面")
	}
	if raw == appGitHubURL || raw == "https://login.tailscale.com/start" || raw == "https://tailscale.com/download/windows" {
		return nil
	}
	server, err := currentLoginServer()
	if err != nil {
		return fmt.Errorf("无法确认控制服务器: %w", err)
	}
	configured, err := url.Parse(server)
	if err != nil || configured.Scheme != "https" || configured.Hostname() == "" || configured.User != nil || configured.Opaque != "" || strings.HasSuffix(configured.Host, ":") {
		return fmt.Errorf("无法确认实际控制服务器")
	}
	if u.Host == configured.Host || u.Host == "login.tailscale.com" {
		return nil
	}
	return fmt.Errorf("仅允许打开当前控制服务器或官方登录页的 HTTPS 页面")
}

func openExternal(raw string) error {
	if err := validateExternalURL(raw); err != nil {
		return err
	}
	r, _, _ := procShellExecuteW.Call(0, uintptr(unsafe.Pointer(mustUTF16("open"))),
		uintptr(unsafe.Pointer(mustUTF16(raw))), 0, 0, _swShow)
	if r <= 32 {
		return fmt.Errorf("无法打开默认浏览器（代码 %d）", r)
	}
	return nil
}
