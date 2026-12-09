package main

import (
	"encoding/json"
	"os"
	"strings"
	"testing"
)

func TestBrandAndVersion(t *testing.T) {
	if appVersion != "1.0.6" || appNameEN != "TailscaleZH" || appName != "Tailscale中文版" {
		t.Fatal("release identity mismatch")
	}
	page := renderPanel("https://headscale.example.com/</script>")
	if strings.Contains(page, "__APP_") || strings.Contains(page, "__LOGIN_SERVER") || strings.Contains(page, "__GITHUB_URL__") {
		t.Fatal("unrendered branding placeholders")
	}
	if panelTitle != "tailscale中文版" || !strings.Contains(page, "Tailscale Ver "+appVersion) || strings.Contains(page, "https://headscale.example.com/</script>") {
		t.Fatal("missing version or unsafe server interpolation")
	}
	data, err := os.ReadFile("versioninfo.json")
	if err != nil {
		t.Fatal(err)
	}
	var version struct{ StringFileInfo map[string]string }
	if err := json.Unmarshal(data, &version); err != nil {
		t.Fatal(err)
	}
	if version.StringFileInfo["ProductVersion"] != appVersion || version.StringFileInfo["OriginalFilename"] != appNameEN+".exe" {
		t.Fatal("Windows version metadata mismatch")
	}
}
