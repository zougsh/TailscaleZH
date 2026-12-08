package main

import (
	"encoding/json"
	"html"
	"strings"
)

const (
	appName      = "Tailscale中文版"
	appNameEN    = "TailscaleZH"
	appVersion   = "1.0.1"
	appPublisher = "1TaxChina"
	appCopyright = "© 2026 1TaxChina · MIT · 非 Tailscale 官方客户端"
	appAUMID     = "1TaxChina.TailscaleZH"
	appGitHubURL = "https://github.com/zougsh/TailscaleZH"
)

func renderPanel(loginServer string) string {
	versionJSON, _ := json.Marshal(appVersion)
	serverJSON, _ := json.Marshal(loginServer)
	return strings.NewReplacer(
		"__APP_NAME_EN__", html.EscapeString(appNameEN),
		"__APP_NAME__", html.EscapeString(appName),
		"__APP_VERSION_JSON__", string(versionJSON),
		"__APP_VERSION__", appVersion,
		"__LOGIN_SERVER_JSON__", string(serverJSON),
		"__GITHUB_URL__", html.EscapeString(appGitHubURL),
	).Replace(indexHTML)
}
