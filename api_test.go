package main

import (
	"TailscaleZH/tailscale"
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptrace"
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
func TestRegistrationAPI(t *testing.T) {
	old := registerLocal
	t.Cleanup(func() { registerLocal = old })
	calls := 0
	type contextKey struct{}
	registerLocal = func(ctx context.Context, key, server string) (*tailscale.Registration, error) {
		calls++
		if key != "test-secret" || server != "https://control.example:8443" || ctx.Value(contextKey{}) != "passed" {
			t.Fatalf("key/context mismatch")
		}
		return &tailscale.Registration{Backend: "NeedsLogin", AuthURL: "https://control.example/a/structured"}, nil
	}
	req, _ := http.NewRequestWithContext(context.WithValue(context.Background(), contextKey{}, "passed"), "POST", "http://local/api/register", strings.NewReader(`{"key":"test-secret","server":"https://control.example:8443"}`))
	req.Header.Set("Content-Type", "application/json")
	r := handleAPI("register", req)
	if !r.OK || r.Registration == nil || calls != 1 {
		t.Fatalf("%+v calls=%d", r, calls)
	}
	data, _ := json.Marshal(r)
	if strings.Contains(string(data), "test-secret") || !strings.Contains(string(data), `"authURL"`) {
		t.Fatal(string(data))
	}
	for _, body := range []string{`{}`, `null`, `{"key":3}`, `{"key":null}`, `{"key":"x","unknown":true}`, `{"key":"x"} {}`, strings.Repeat(" ", 4096) + `{"key":"x"}`} {
		req, _ := http.NewRequest("POST", "http://local/api/register", strings.NewReader(body))
		req.Header.Set("Content-Type", "application/json")
		if got := handleAPI("register", req); got.OK {
			t.Fatalf("accepted invalid body")
		}
	}
	if calls != 1 {
		t.Fatalf("invalid body invoked registration: %d", calls)
	}
	registerLocal = func(context.Context, string, string) (*tailscale.Registration, error) {
		return nil, errors.New("fixed safe failure")
	}
}

func TestRegistrationSecurityAndBusy(t *testing.T) {
	old := registerLocal
	t.Cleanup(func() { registerLocal = old })
	registerLocal = func(context.Context, string, string) (*tailscale.Registration, error) {
		return nil, tailscale.ErrRegistrationBusy
	}
	base, stop := startPanelServer("mock")
	defer stop()
	client := &http.Client{Timeout: time.Second}
	for _, tc := range []struct {
		method, origin, host string
		code                 int
	}{
		{"GET", "", "", 405}, {"POST", "", "", 403}, {"POST", "https://evil.example", "", 403},
		{"POST", strings.TrimSuffix(base, "/"), "evil.example", 403}, {"POST", strings.TrimSuffix(base, "/"), "", 409},
	} {
		req, _ := http.NewRequest(tc.method, base+"api/register", strings.NewReader(`{"key":"","server":"https://control.example"}`))
		req.Header.Set("Origin", tc.origin)
		req.Header.Set("Content-Type", "application/json")
		if tc.host != "" {
			req.Host = tc.host
		}
		res, err := client.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		body, _ := io.ReadAll(res.Body)
		res.Body.Close()
		if res.StatusCode != tc.code || res.Header.Get("Cache-Control") != "no-store" {
			t.Fatalf("status=%d cache=%s body=%s", res.StatusCode, res.Header.Get("Cache-Control"), body)
		}
	}
}

func TestRegistrationRequestCancellationReleasesMutationLock(t *testing.T) {
	old := registerLocal
	t.Cleanup(func() { registerLocal = old })
	started, canceled := make(chan struct{}), make(chan struct{})
	calls := 0
	registerLocal = func(ctx context.Context, key, server string) (*tailscale.Registration, error) {
		calls++
		if calls == 1 {
			close(started)
			<-ctx.Done()
			close(canceled)
			return nil, ctx.Err()
		}
		return &tailscale.Registration{Backend: "Running"}, nil
	}
	base, stop := startPanelServer("mock")
	defer stop()
	client := &http.Client{Timeout: 3 * time.Second}
	post := func(ctx context.Context) (*http.Response, error) {
		req, _ := http.NewRequestWithContext(ctx, "POST", base+"api/register", strings.NewReader(`{"key":"","server":"https://control.example"}`))
		req.Header.Set("Origin", strings.TrimSuffix(base, "/"))
		req.Header.Set("Content-Type", "application/json")
		return client.Do(req)
	}
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	done := make(chan struct{})
	go func() {
		defer close(done)
		res, _ := post(ctx)
		if res != nil {
			res.Body.Close()
		}
	}()
	select {
	case <-started:
	case <-time.After(2 * time.Second):
		t.Fatal("register did not start")
	}
	res, err := post(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	res.Body.Close()
	if res.StatusCode != http.StatusConflict {
		t.Fatalf("duplicate status=%d", res.StatusCode)
	}
	cancel()
	select {
	case <-canceled:
	case <-time.After(2 * time.Second):
		t.Fatal("request cancellation not propagated")
	}
	<-done
	deadline := time.Now().Add(2 * time.Second)
	for {
		res, err = post(context.Background())
		if err != nil {
			t.Fatal(err)
		}
		res.Body.Close()
		if res.StatusCode == http.StatusOK {
			break
		}
		if res.StatusCode != http.StatusConflict || time.Now().After(deadline) {
			t.Fatalf("lock not released: %d", res.StatusCode)
		}
		time.Sleep(time.Millisecond)
	}
	if calls != 2 {
		t.Fatalf("duplicate replayed: calls=%d", calls)
	}
}

func TestAutostartAPI(t *testing.T) {
	oldGet, oldSet := getAutostartLocal, setAutostartLocal
	t.Cleanup(func() { getAutostartLocal, setAutostartLocal = oldGet, oldSet })
	getCalls, setCalls := 0, 0
	getAutostartLocal = func() (AutostartState, error) { getCalls++; return AutostartState{Enabled: false}, nil }
	setAutostartLocal = func(on bool) (AutostartState, error) { setCalls++; return AutostartState{Enabled: on}, nil }
	base, stop := startPanelServer("mock")
	defer stop()
	client := &http.Client{Timeout: 3 * time.Second}
	for _, tc := range []struct {
		path, method, origin, host string
		code                       int
		enabled                    *bool
	}{
		{"autostart", "GET", "", "", 200, new(bool)},
		{"autostartset?arg=1", "POST", "same", "", 200, func() *bool { v := true; return &v }()},
		{"autostartset?arg=0", "POST", "same", "", 200, new(bool)},
		{"autostartset?arg=1", "GET", "same", "", 405, nil},
		{"autostartset?arg=1", "POST", "", "", 403, nil},
		{"autostartset?arg=1", "POST", "https://evil.example", "", 403, nil},
		{"autostartset?arg=1", "POST", "same", "evil.example", 403, nil},
		{"autostart", "POST", "same", "", 405, nil},
		{"autostartset", "POST", "same", "", 400, nil},
		{"autostartset?arg=true", "POST", "same", "", 400, nil},
		{"autostartset?arg=01", "POST", "same", "", 400, nil},
		{"autostartset?arg=1&arg=0", "POST", "same", "", 400, nil},
		{"autostartset?arg=1&path=C:/other.exe", "POST", "same", "", 400, nil},
		{"autostartset?arg=1;path=x", "POST", "same", "", 400, nil},
	} {
		origin := tc.origin
		if origin == "same" {
			origin = strings.TrimSuffix(base, "/")
		}
		req, _ := http.NewRequest(tc.method, base+"api/"+tc.path, nil)
		req.Header.Set("Origin", origin)
		if tc.host != "" {
			req.Host = tc.host
		}
		res, err := client.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		body, _ := io.ReadAll(res.Body)
		res.Body.Close()
		if res.StatusCode != tc.code || res.Header.Get("Cache-Control") != "no-store" {
			t.Fatalf("%s %s status=%d body=%s", tc.method, tc.path, res.StatusCode, body)
		}
		if tc.enabled != nil {
			want := `{"ok":true,"autostart":{"enabled":false}}`
			if *tc.enabled {
				want = `{"ok":true,"autostart":{"enabled":true}}`
			}
			if strings.TrimSpace(string(body)) != want {
				t.Fatalf("contract: %s", body)
			}
		}
	}
	if getCalls != 1 || setCalls != 2 {
		t.Fatalf("invalid request invoked dependency: get=%d set=%d", getCalls, setCalls)
	}
	failure := errors.New("mock registry failure")
	getAutostartLocal = func() (AutostartState, error) { return AutostartState{}, failure }
	setAutostartLocal = func(bool) (AutostartState, error) { return AutostartState{}, failure }
	for _, op := range []string{"autostart", "autostartset"} {
		req, _ := http.NewRequest("POST", "http://local/api/"+op+"?arg=1", nil)
		if op == "autostart" {
			req.Method = "GET"
		}
		r := handleAPI(op, req)
		if r.OK || r.Error != failure.Error() || r.Autostart != nil {
			t.Fatalf("failure became off: %+v", r)
		}
	}
	req, _ := http.NewRequest("POST", "http://local/api/autostartset?arg=1", strings.NewReader(`{"path":"C:/other.exe"}`))
	if r := handleAPI("autostartset", req); r.OK || r.httpStatus != 400 {
		t.Fatalf("body accepted: %+v", r)
	}
}

func TestAutostartSharesMutationLock(t *testing.T) {
	oldRegister, oldSet := registerLocal, setAutostartLocal
	t.Cleanup(func() { registerLocal, setAutostartLocal = oldRegister, oldSet })
	entered, release, called := make(chan struct{}), make(chan struct{}), make(chan struct{}, 1)
	registerLocal = func(context.Context, string, string) (*tailscale.Registration, error) {
		close(entered)
		<-release
		return &tailscale.Registration{}, nil
	}
	setAutostartLocal = func(on bool) (AutostartState, error) { called <- struct{}{}; return AutostartState{Enabled: on}, nil }
	base, stop := startPanelServer("mock")
	defer stop()
	client := &http.Client{Timeout: 3 * time.Second}
	post := func(path, body string) {
		req, _ := http.NewRequest("POST", base+"api/"+path, strings.NewReader(body))
		req.Header.Set("Origin", strings.TrimSuffix(base, "/"))
		req.Header.Set("Content-Type", "application/json")
		res, err := client.Do(req)
		if err == nil {
			res.Body.Close()
		}
	}
	doneRegister, doneSet := make(chan struct{}), make(chan struct{})
	go func() { defer close(doneRegister); post("register", `{"key":"","server":"https://control.example"}`) }()
	select {
	case <-entered:
	case <-time.After(time.Second):
		close(release)
		t.Fatal("register did not start")
	}
	go func() { defer close(doneSet); post("autostartset?arg=1", "") }()
	select {
	case <-called:
		close(release)
		<-doneRegister
		<-doneSet
		t.Fatal("autostart bypassed shared lock")
	case <-time.After(100 * time.Millisecond):
	}
	close(release)
	<-doneRegister
	<-doneSet
	select {
	case <-called:
	default:
		t.Fatal("autostart did not run after lock release")
	}
}

func TestRegistrationAndLogoutRequestMatrix(t *testing.T) {
	oldRegister, oldLogout := registerLocal, logoutLocal
	t.Cleanup(func() { registerLocal, logoutLocal = oldRegister, oldLogout })
	calls := 0
	registerLocal = func(context.Context, string, string) (*tailscale.Registration, error) {
		calls++
		return &tailscale.Registration{Backend: "Running"}, nil
	}
	logoutLocal = func(context.Context, string) (*tailscale.Registration, error) {
		calls++
		return &tailscale.Registration{Backend: "NeedsLogin"}, nil
	}
	base, stop := startPanelServer("mock")
	defer stop()
	client := &http.Client{Timeout: time.Second}
	for _, op := range []string{"register", "logout"} {
		valid := `{"key":"","server":""}`
		invalid := []string{`{}`, `null`, `[]`, `{"key":""}`, `{"server":""}`, `{"key":null,"server":""}`, `{"key":"","server":null}`, `{"key":3,"server":""}`, `{"key":"","server":true}`}
		if op == "logout" {
			valid = `{"confirm":true,"expectedServer":"https://control.example:8443"}`
			invalid = []string{`{}`, `null`, `[]`, `{"confirm":true}`, `{"expectedServer":"https://control.example"}`, `{"confirm":false,"expectedServer":""}`, `{"confirm":null,"expectedServer":""}`, `{"confirm":"true","expectedServer":""}`, `{"confirm":1,"expectedServer":""}`, `{"confirm":true,"expectedServer":null}`, `{"confirm":true,"expectedServer":42}`}
		}
		cases := []struct {
			name, body, query, media, method, origin, host string
			code                                           int
		}{
			{name: "valid", body: valid, code: 200},
			{name: "charset", body: valid, media: "application/json; charset=utf-8", code: 200},
			{name: "unknown", body: strings.TrimSuffix(valid, "}") + `,"extra":true}`, code: 400},
			{name: "multiple", body: valid + `{}`, code: 400},
			{name: "trailing garbage", body: valid + `x`, code: 400},
			{name: "empty", body: "", code: 400},
			{name: "exact limit", body: valid + strings.Repeat(" ", 4096-len(valid)), code: 200},
			{name: "over limit", body: valid + strings.Repeat(" ", 4097-len(valid)), code: 413},
			{name: "query", body: valid, query: "?arg=x", code: 400},
			{name: "empty query", body: valid, query: "?", code: 400},
			{name: "wrong media", body: valid, media: "text/plain", code: 415},
			{name: "missing media", body: valid, media: "none", code: 415},
			{name: "malformed media", body: valid, media: "application/json; charset", code: 415},
			{name: "GET", body: valid, method: "GET", code: 405},
			{name: "PUT", body: valid, method: "PUT", code: 405},
			{name: "missing origin", body: valid, origin: "none", code: 403},
			{name: "foreign origin", body: valid, origin: "https://evil.example", code: 403},
			{name: "origin trailing slash", body: valid, origin: base, code: 403},
			{name: "origin different port", body: valid, origin: strings.TrimSuffix(base, "/") + "0", code: 403},
			{name: "foreign host", body: valid, host: "evil.example", code: 403},
			{name: "host different port", body: valid, host: strings.TrimPrefix(strings.TrimSuffix(base, "/"), "http://") + "0", code: 403},
		}
		for _, body := range invalid {
			cases = append(cases, struct {
				name, body, query, media, method, origin, host string
				code                                           int
			}{name: body, body: body, code: 400})
		}
		for _, tc := range cases {
			t.Run(op+"/"+tc.name, func(t *testing.T) {
				before := calls
				method, media, origin := tc.method, tc.media, tc.origin
				if method == "" {
					method = http.MethodPost
				}
				if media == "" {
					media = "application/json"
				}
				if origin == "" {
					origin = strings.TrimSuffix(base, "/")
				}
				req, _ := http.NewRequest(method, base+"api/"+op+tc.query, strings.NewReader(tc.body))
				if media != "none" {
					req.Header.Set("Content-Type", media)
				}
				if origin != "none" {
					req.Header.Set("Origin", origin)
				}
				if tc.host != "" {
					req.Host = tc.host
				}
				res, err := client.Do(req)
				if err != nil {
					t.Fatal(err)
				}
				body, _ := io.ReadAll(res.Body)
				res.Body.Close()
				if res.StatusCode != tc.code {
					t.Fatalf("status=%d want=%d body=%s", res.StatusCode, tc.code, body)
				}
				wantCalls := before
				if tc.code == 200 {
					wantCalls++
				}
				if calls != wantCalls {
					t.Fatalf("calls=%d want=%d", calls, wantCalls)
				}
			})
		}
	}
}

func TestLogoutContextResultAndBusy(t *testing.T) {
	old := logoutLocal
	t.Cleanup(func() { logoutLocal = old })
	type contextKey struct{}
	ctx := context.WithValue(context.Background(), contextKey{}, "passed")
	logoutLocal = func(got context.Context, expectedServer string) (*tailscale.Registration, error) {
		if got != ctx || got.Value(contextKey{}) != "passed" || expectedServer != "https://control.example:8443" {
			t.Fatalf("logout context/server mismatch")
		}
		return &tailscale.Registration{Backend: "NeedsLogin"}, nil
	}
	req, _ := http.NewRequestWithContext(ctx, "POST", "http://local/api/logout", strings.NewReader(`{"confirm":true,"expectedServer":"https://control.example:8443"}`))
	req.Header.Set("Content-Type", "application/json")
	if got := handleAPI("logout", req); !got.OK || got.Registration == nil || got.Registration.Backend != "NeedsLogin" {
		t.Fatalf("%+v", got)
	}
	for _, failure := range []error{tailscale.ErrRegistrationBusy, errors.New("mock logout failure")} {
		logoutLocal = func(context.Context, string) (*tailscale.Registration, error) { return nil, failure }
		req, _ := http.NewRequest("POST", "http://local/api/logout", strings.NewReader(`{"confirm":true,"expectedServer":""}`))
		req.Header.Set("Content-Type", "application/json")
		got := handleAPI("logout", req)
		if got.OK || got.Error != failure.Error() || got.Registration != nil || (errors.Is(failure, tailscale.ErrRegistrationBusy) && got.httpStatus != 409) {
			t.Fatalf("failure not preserved: %+v", got)
		}
	}
}

func TestRegistrationAndLogoutMutualBusyAndCancellation(t *testing.T) {
	for _, active := range []string{"register", "logout"} {
		t.Run(active, func(t *testing.T) {
			oldRegister, oldLogout := registerLocal, logoutLocal
			t.Cleanup(func() { registerLocal, logoutLocal = oldRegister, oldLogout })
			started, canceled := make(chan struct{}), make(chan struct{})
			calls := 0
			run := func(ctx context.Context) (*tailscale.Registration, error) {
				calls++
				if calls == 1 {
					close(started)
					<-ctx.Done()
					close(canceled)
					return nil, ctx.Err()
				}
				return &tailscale.Registration{}, nil
			}
			registerLocal = func(ctx context.Context, _, _ string) (*tailscale.Registration, error) { return run(ctx) }
			logoutLocal = func(ctx context.Context, _ string) (*tailscale.Registration, error) { return run(ctx) }
			base, stop := startPanelServer("mock")
			defer stop()
			client := &http.Client{Timeout: 2 * time.Second}
			post := func(ctx context.Context, op string) (*http.Response, error) {
				body := `{"key":"","server":"https://control.example"}`
				if op == "logout" {
					body = `{"confirm":true,"expectedServer":"https://control.example"}`
				}
				req, _ := http.NewRequestWithContext(ctx, "POST", base+"api/"+op, strings.NewReader(body))
				req.Header.Set("Origin", strings.TrimSuffix(base, "/"))
				req.Header.Set("Content-Type", "application/json")
				return client.Do(req)
			}
			ctx, cancel := context.WithCancel(context.Background())
			defer cancel()
			done := make(chan struct{})
			go func() {
				defer close(done)
				res, _ := post(ctx, active)
				if res != nil {
					res.Body.Close()
				}
			}()
			select {
			case <-started:
			case <-time.After(time.Second):
				t.Fatal("mutation did not start")
			}
			for _, blocked := range []string{"register", "logout"} {
				res, err := post(context.Background(), blocked)
				if err != nil {
					t.Fatal(err)
				}
				var body apiResp
				err = json.NewDecoder(res.Body).Decode(&body)
				res.Body.Close()
				if err != nil || res.StatusCode != 409 || body.OK || body.Error != tailscale.ErrRegistrationBusy.Error() {
					t.Fatalf("%s while %s: status=%d body=%+v err=%v", blocked, active, res.StatusCode, body, err)
				}
			}
			cancel()
			select {
			case <-canceled:
			case <-time.After(time.Second):
				t.Fatal("cancellation not propagated")
			}
			<-done
			deadline := time.Now().Add(time.Second)
			for {
				res, err := post(context.Background(), "logout")
				if err != nil {
					t.Fatal(err)
				}
				res.Body.Close()
				if res.StatusCode == 200 {
					break
				}
				if res.StatusCode != 409 || time.Now().After(deadline) {
					t.Fatalf("lock not released: %d", res.StatusCode)
				}
				time.Sleep(time.Millisecond)
			}
			if calls != 2 {
				t.Fatalf("rejected requests replayed: calls=%d", calls)
			}
		})
	}
}

func TestRegistrationAndLogoutBusyDuringOtherMutation(t *testing.T) {
	oldRegister, oldLogout, oldSet := registerLocal, logoutLocal, setAutostartLocal
	t.Cleanup(func() { registerLocal, logoutLocal, setAutostartLocal = oldRegister, oldLogout, oldSet })
	registerLocal = func(context.Context, string, string) (*tailscale.Registration, error) {
		t.Error("busy register invoked backend")
		return &tailscale.Registration{}, nil
	}
	logoutLocal = func(context.Context, string) (*tailscale.Registration, error) {
		t.Error("busy logout invoked backend")
		return &tailscale.Registration{}, nil
	}
	entered, release := make(chan struct{}), make(chan struct{})
	setAutostartLocal = func(bool) (AutostartState, error) {
		close(entered)
		<-release
		return AutostartState{}, nil
	}
	base, stop := startPanelServer("mock")
	defer stop()
	client := &http.Client{Timeout: 3 * time.Second}
	post := func(path, body string) (*http.Response, error) {
		req, _ := http.NewRequest("POST", base+"api/"+path, strings.NewReader(body))
		req.Header.Set("Origin", strings.TrimSuffix(base, "/"))
		req.Header.Set("Content-Type", "application/json")
		return client.Do(req)
	}
	done := make(chan struct{})
	go func() {
		defer close(done)
		res, _ := post("autostartset?arg=1", "")
		if res != nil {
			res.Body.Close()
		}
	}()
	defer func() { close(release); <-done }()
	select {
	case <-entered:
	case <-time.After(time.Second):
		t.Fatal("other mutation did not start")
	}
	for _, op := range []string{"register", "logout"} {
		body := `{"key":"","server":"https://control.example"}`
		if op == "logout" {
			body = `{"confirm":true,"expectedServer":"https://control.example"}`
		}
		res, err := post(op, body)
		if err != nil {
			t.Fatal(err)
		}
		res.Body.Close()
		if res.StatusCode != 409 {
			t.Fatalf("%s queued/bypassed lock: %d", op, res.StatusCode)
		}
	}
}

func TestPartialRegistrationBodyTimesOutAndReleasesMutation(t *testing.T) {
	for _, op := range []string{"register", "logout"} {
		t.Run(op, func(t *testing.T) {
			oldRegister, oldLogout, oldTimeout := registerLocal, logoutLocal, panelReadTimeout
			t.Cleanup(func() { registerLocal, logoutLocal, panelReadTimeout = oldRegister, oldLogout, oldTimeout })
			panelReadTimeout = 500 * time.Millisecond
			registerLocal = func(context.Context, string, string) (*tailscale.Registration, error) {
				return &tailscale.Registration{}, nil
			}
			logoutLocal = func(context.Context, string) (*tailscale.Registration, error) {
				return &tailscale.Registration{}, nil
			}
			base, stop := startPanelServer("mock")
			defer stop()
			host := strings.TrimPrefix(strings.TrimSuffix(base, "/"), "http://")
			conn, err := net.DialTimeout("tcp", host, time.Second)
			if err != nil {
				t.Fatal(err)
			}
			defer conn.Close()
			if err := conn.SetDeadline(time.Now().Add(2 * time.Second)); err != nil {
				t.Fatal(err)
			}
			_, err = fmt.Fprintf(conn, "POST /api/%s HTTP/1.1\r\nHost: %s\r\nOrigin: %s\r\nContent-Type: application/json\r\nContent-Length: 100\r\n\r\n{", op, host, strings.TrimSuffix(base, "/"))
			if err != nil {
				t.Fatal(err)
			}
			client := &http.Client{Timeout: time.Second}
			post := func() int {
				req, _ := http.NewRequest("POST", base+"api/register", strings.NewReader(`{"key":"","server":"https://control.example"}`))
				req.Header.Set("Origin", strings.TrimSuffix(base, "/"))
				req.Header.Set("Content-Type", "application/json")
				res, err := client.Do(req)
				if err != nil {
					t.Fatal(err)
				}
				defer res.Body.Close()
				return res.StatusCode
			}
			deadline := time.Now().Add(300 * time.Millisecond)
			for post() != http.StatusConflict {
				if time.Now().After(deadline) {
					t.Fatal("partial body never held mutation lock")
				}
				time.Sleep(time.Millisecond)
			}
			res, err := http.ReadResponse(bufio.NewReader(conn), nil)
			if err != nil {
				t.Fatalf("partial body was not rejected within read timeout: %v", err)
			}
			res.Body.Close()
			if res.StatusCode < 400 {
				t.Fatalf("partial body accepted: %d", res.StatusCode)
			}
			if code := post(); code != http.StatusOK {
				t.Fatalf("mutation lock not released: %d", code)
			}
		})
	}
}

func TestCanceledQueuedAutostartDoesNotRun(t *testing.T) {
	oldRegister, oldSet := registerLocal, setAutostartLocal
	t.Cleanup(func() { registerLocal, setAutostartLocal = oldRegister, oldSet })
	entered, release := make(chan struct{}), make(chan struct{})
	registerLocal = func(context.Context, string, string) (*tailscale.Registration, error) {
		close(entered)
		<-release
		return &tailscale.Registration{}, nil
	}
	calls := make(chan struct{}, 1)
	setAutostartLocal = func(bool) (AutostartState, error) { calls <- struct{}{}; return AutostartState{}, nil }
	base, stop := startPanelServer("mock")
	defer stop()
	client := &http.Client{Timeout: 3 * time.Second}
	post := func(ctx context.Context, path, body string) (*http.Response, error) {
		req, _ := http.NewRequestWithContext(ctx, "POST", base+"api/"+path, strings.NewReader(body))
		req.Header.Set("Origin", strings.TrimSuffix(base, "/"))
		req.Header.Set("Content-Type", "application/json")
		return client.Do(req)
	}
	doneRegister := make(chan struct{})
	go func() {
		defer close(doneRegister)
		res, _ := post(context.Background(), "register", `{"key":"","server":"https://control.example"}`)
		if res != nil {
			res.Body.Close()
		}
	}()
	released := false
	defer func() {
		if !released {
			close(release)
		}
		<-doneRegister
	}()
	select {
	case <-entered:
	case <-time.After(time.Second):
		t.Fatal("register did not acquire lock")
	}
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	written := make(chan struct{})
	ctx = httptrace.WithClientTrace(ctx, &httptrace.ClientTrace{WroteRequest: func(httptrace.WroteRequestInfo) { close(written) }})
	doneSet := make(chan struct{})
	go func() {
		defer close(doneSet)
		res, _ := post(ctx, "autostartset?arg=1", "")
		if res != nil {
			res.Body.Close()
		}
	}()
	select {
	case <-written:
	case <-time.After(time.Second):
		t.Fatal("queued request was not written")
	}
	// 注册仍持锁，给已写出的本地请求时间进入排队。
	time.Sleep(50 * time.Millisecond)
	cancel()
	select {
	case <-doneSet:
	case <-time.After(time.Second):
		t.Fatal("canceled client did not exit")
	}
	time.Sleep(50 * time.Millisecond)
	close(release)
	released = true
	<-doneRegister
	// 后续排队请求返回，确认此前等待的 handler 已有机会获锁退出。
	res, err := post(context.Background(), "autostartset?arg=invalid", "")
	if err != nil {
		t.Fatal(err)
	}
	res.Body.Close()
	if res.StatusCode != http.StatusBadRequest {
		t.Fatalf("queued verification failed: %d", res.StatusCode)
	}
	select {
	case <-calls:
		t.Fatal("canceled queued autostart invoked dependency")
	case <-time.After(50 * time.Millisecond):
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
