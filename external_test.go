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
		{"https://login.tailscale.com/start", true},
		{"https://tailscale.com/download/windows", true},
		{"https://tailscale.com/download/windows/", false},
		{"https://tailscale.com/download/windows?redirect=1", false},
		{"https://tailscale.com/download/windows#fragment", false},
		{"https://tailscale.com/", false},
		{"https://tailscale.com:443/download/windows", false},
		{"https://TAILSCALE.com/download/windows", false},
		{"https://user@tailscale.com/download/windows", false},
		{"https://tailscale.com.evil.example/download/windows", false},
		{"https://tailscale.com\\\\@evil.example/download/windows", false},
		{" https://tailscale.com/download/windows", false},
		{"https://tailscale.com/download/windows\n", false},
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

func TestExternalURLActualServerChangesAndUnavailable(t *testing.T) {
	old := currentLoginServer
	t.Cleanup(func() { currentLoginServer = old })
	server := "https://a.example:8443"
	currentLoginServer = func() (string, error) { return server, nil }
	if err := validateExternalURL("https://a.example:8443/register/node"); err != nil {
		t.Fatal(err)
	}
	server = "https://b.example:9443"
	for _, tc := range []struct {
		raw string
		ok  bool
	}{
		{"https://a.example:8443/register/node", false},
		{"https://b.example:9443/register/node", true},
		{"https://c.example:9443/register/node", false},
		{"https://b.example/register/node", false},
		{"https://b.example:443/register/node", false},
		{"https://B.example:9443/register/node", false},
	} {
		if err := validateExternalURL(tc.raw); (err == nil) != tc.ok {
			t.Errorf("%s: err=%v, want allowed=%v", tc.raw, err, tc.ok)
		}
	}
	for _, unavailable := range []string{"", "https://", "http://b.example:9443", "https://user@b.example:9443", "b.example:9443"} {
		server = unavailable
		for _, raw := range []string{"https://a.example:8443/a/node", "https://b.example:9443/a/node", "https://c.example/a/node", "https://login.tailscale.com/a/node"} {
			if err := validateExternalURL(raw); err == nil {
				t.Errorf("unavailable actual server %q allowed %s", server, raw)
			}
		}
		for _, raw := range []string{appGitHubURL, "https://login.tailscale.com/start", "https://tailscale.com/download/windows"} {
			if err := validateExternalURL(raw); err != nil {
				t.Errorf("fixed public link depends on actual server %q: %s: %v", server, raw, err)
			}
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
	backendCalls := 0
	currentLoginServer = func() (string, error) { backendCalls++; return "", errors.New("actual server unavailable") }
	for _, raw := range []string{appGitHubURL, "https://login.tailscale.com/start", "https://tailscale.com/download/windows"} {
		if err := validateExternalURL(raw); err != nil {
			t.Fatalf("exact public link should not depend on backend configuration: %s: %v", raw, err)
		}
	}
	if backendCalls != 0 {
		t.Fatalf("fixed public links queried backend %d times", backendCalls)
	}
	if err := validateExternalURL("https://login.tailscale.com"); err == nil {
		t.Fatal("configuration error ignored")
	}
}
