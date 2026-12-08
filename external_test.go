package main

import (
	"errors"
	"testing"
)

func TestExternalURLAllowlist(t *testing.T) {
	old := currentLoginServer
	currentLoginServer = func() (string, error) { return "https://headscale.example.com:8443", nil }
	t.Cleanup(func() { currentLoginServer = old })
	for _, tc := range []struct {
		url string
		ok  bool
	}{
		{appGitHubURL, true},
		{"https://github.com/evil?redirect=1", false},
		{"https://github.com.evil.example/", false},
		{"https://user@github.com/", false},
		{"https://headscale.example.com:8443/register/node", true},
		{"https://headscale.example.com:8443", true},
		{"https://login.tailscale.com/a/node", true},
		{"http://headscale.example.com:8443", false},
		{"https://headscale.example.com.evil.example:8443", false},
		{"https://user@headscale.example.com:8443", false},
		{"https://headscale.example.com:443", false},
		{"https://headscale.example.com", false},
		{"https://HEADSCALE.example.com:8443", false},
		{"https://headscale.example.com.:8443", false},
		{"https://headscale.example.com:08443", false},
		{"https://login.tailscale.com:443", false},
		{"https://login.tailscale.com:", false},
		{"https://login.tailscale.com.evil.example", false},
		{"https://user:secret@login.tailscale.com", false},
		{"https://headscale.example.com:8443@evil.example", false},
		{"https://headscale.example.com:8443\\@evil.example", false},
		{"https://headscale.example.com%2f.evil.example:8443", false},
		{"//headscale.example.com:8443/path", false},
		{"javascript:alert(1)", false},
		{"file:///C:/Windows/System32/cmd.exe", false},
	} {
		if err := validateExternalURL(tc.url); (err == nil) != tc.ok {
			t.Errorf("%s: err=%v, expected valid=%v", tc.url, err, tc.ok)
		}
	}
}

func TestExternalURLDefaultAndConfigFailure(t *testing.T) {
	old := currentLoginServer
	t.Cleanup(func() { currentLoginServer = old })
	currentLoginServer = func() (string, error) { return "https://controlplane.tailscale.com", nil }
	for _, raw := range []string{"https://controlplane.tailscale.com", "https://login.tailscale.com/a/node"} {
		if err := validateExternalURL(raw); err != nil {
			t.Fatal(err)
		}
	}
	if err := validateExternalURL("https://headscale.example.com"); err == nil {
		t.Fatal("unconfigured server allowed")
	}
	currentLoginServer = func() (string, error) { return "", errors.New("invalid configuration") }
	if err := validateExternalURL(appGitHubURL); err != nil {
		t.Fatal("GitHub documentation should not depend on backend configuration")
	}
	if err := validateExternalURL("https://login.tailscale.com"); err == nil {
		t.Fatal("configuration error ignored")
	}
}
