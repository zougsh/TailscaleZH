package main

import (
	"io"
	"net/http"
	"strings"
	"testing"
	"time"
)

func TestPanelSecurityAndLifecycle(t *testing.T) {
	base, closeServer := startPanelServer("test panel")
	if base == "" {
		t.Fatal("listen failed")
	}
	defer closeServer()
	client := &http.Client{Timeout: 3 * time.Second}
	for _, tc := range []struct {
		path, method, origin, host string
		want                       int
	}{
		{"api/disconnect", "GET", "", "", 405},
		{"api/disconnect", "POST", "https://evil.example", "", 403},
		{"api/connect", "POST", "", "", 403},
		{"api/prefsset?arg=dns=invalid", "POST", strings.TrimSuffix(base, "/"), "", 200},
		{"api/not-an-op", "GET", "", "evil.example", 403},
		{"api/not-an-op", "GET", "", "", 200},
		{"assets/logo.png", "GET", "", "", 200},
	} {
		req, err := http.NewRequest(tc.method, base+tc.path, nil)
		if err != nil {
			t.Fatal(err)
		}
		req.Header.Set("Origin", tc.origin)
		if tc.host != "" {
			req.Host = tc.host
		}
		res, err := client.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		body, _ := io.ReadAll(res.Body)
		res.Body.Close()
		if res.StatusCode != tc.want {
			t.Errorf("%s %s status=%d body=%s", tc.method, tc.path, res.StatusCode, body)
		}
		if tc.path == "assets/logo.png" && (res.Header.Get("Content-Type") != "image/png" || string(body) != string(logo256PNG)) {
			t.Error("logo mismatch")
		}
		if strings.Contains(tc.path, "invalid") && !strings.Contains(string(body), `"ok":false`) {
			t.Error("invalid prefs accepted")
		}
	}
	closeServer()
	if res, err := client.Get(base); err == nil {
		res.Body.Close()
		t.Fatal("listener still alive")
	}
}
func TestRespErrNilAndMalformedPrefs(t *testing.T) {
	if r := respErr(nil, "service missing"); r.OK || r.Error != "service missing" {
		t.Fatalf("%+v", r)
	}
	for _, arg := range []string{"dns", "dns=yes", "dns=2", "lan=", "dns=1=1"} {
		req, _ := http.NewRequest("POST", "http://local/api/prefsset?arg="+arg, nil)
		if r := handleAPI("prefsset", req); r.OK {
			t.Fatalf("accepted %q", arg)
		}
	}
}
