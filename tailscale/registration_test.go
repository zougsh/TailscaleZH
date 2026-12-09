package tailscale

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"reflect"
	"strings"
	"testing"
	"time"

	"golang.org/x/sys/windows"
)

func mockRegistration(t *testing.T, fn func(context.Context, string, ...string) (string, error)) {
	t.Helper()
	old := registrationCommand
	registrationCommand = fn
	t.Cleanup(func() { registrationCommand = old })
	mockService(t, func() ServiceState { return ServiceState{Installed: true, Running: true, State: "running"} })
	mockLoginServer(t, DefaultLoginServer, false, nil)
}

func TestRegisterReadOnlyStates(t *testing.T) {
	for _, state := range []string{"Running", "Stopped", "NeedsMachineAuth"} {
		t.Run(state, func(t *testing.T) {
			mockRegistration(t, func(_ context.Context, _ string, args ...string) (string, error) {
				if args[0] == "debug" {
					return `{"ControlURL":"https://control.example","Config":{}}`, nil
				}
				if !reflect.DeepEqual(args, []string{"status", "--json"}) {
					t.Fatalf("unexpected mutation: %v", args)
				}
				return `{"BackendState":"` + state + `","AuthURL":"https://control.example/a/stale"}`, nil
			})
			r, err := Register(context.Background(), "secret-key", "")
			if err != nil || r.Backend != state || r.AuthURL != "" {
				t.Fatalf("result=%+v err=%v", r, err)
			}
		})
	}
}

func TestRegisterBrowserJSONAndPrefs(t *testing.T) {
	for _, output := range []string{
		`{"BackendState":"NeedsLogin","AuthURL":"https://control.example/a/new"}`,
		`{"BackendState":"NeedsLogin","AuthURL":"https://control.example/a/old"}` + "\n" + `{"BackendState":"Running"}`,
		"not JSON https://control.example/a/must-not-extract",
	} {
		t.Run(output, func(t *testing.T) {
			statuses := 0
			mockRegistration(t, func(ctx context.Context, _ string, args ...string) (string, error) {
				if _, ok := ctx.Deadline(); !ok {
					t.Fatal("missing deadline")
				}
				switch args[0] {
				case "status":
					statuses++
					if statuses == 1 {
						return `{"BackendState":"NeedsLogin"}`, nil
					}
					if strings.Contains(output, `"Running"`) {
						return `{"BackendState":"Running"}`, nil
					}
					return `{"BackendState":"NeedsLogin","AuthURL":"https://control.example/a/fallback"}`, nil
				case "debug":
					return `{"ControlURL":"https://control.example","CorpDNS":false,"RouteAll":true,"ExitNodeID":"node123","ExitNodeIP":"100.64.0.2","ExitNodeAllowLANAccess":true,"ForceDaemon":true,"Hostname":"kept","AdvertiseRoutes":["10.0.0.0/24"],"AdvertiseTags":["tag:kept"],"ShieldsUp":true}`, nil
				case "up":
					joined := strings.Join(args, " ")
					for _, want := range []string{"--json", "--timeout=3s", "--login-server=https://control.example", "--accept-dns=false", "--accept-routes=true", "--exit-node=100.64.0.2", "--exit-node-allow-lan-access=true", "--unattended=true", "--hostname=kept", "--advertise-routes=10.0.0.0/24", "--advertise-tags=tag:kept", "--shields-up=true"} {
						if !strings.Contains(joined, want) {
							t.Errorf("missing %s in %v", want, args)
						}
					}
					for _, bad := range []string{"--reset", "--force-reauth", "--authkey"} {
						if strings.Contains(joined, bad) {
							t.Fatal(joined)
						}
					}
					return output, errors.New("CLI timeout with secret raw output")
				}
				t.Fatalf("unexpected command %v", args)
				return "", nil
			})
			r, err := Register(context.Background(), "", "")
			if err != nil {
				t.Fatal(err)
			}
			if strings.Contains(output, `"Running"`) {
				if r.Backend != "Running" || r.AuthURL != "" {
					t.Fatalf("%+v", r)
				}
				return
			}
			want := "https://control.example/a/new"
			if strings.HasPrefix(output, "not JSON") {
				want = "https://control.example/a/fallback"
			}
			if r.Backend != "NeedsLogin" || r.AuthURL != want {
				t.Fatalf("%+v", r)
			}
			data, _ := json.Marshal(r)
			if !strings.Contains(string(data), `"authURL"`) || strings.Contains(string(data), "secret") {
				t.Fatal(string(data))
			}
		})
	}
}

func TestRegisterRejectsImplicitMigrationAndInputs(t *testing.T) {
	for _, key := range []string{"file:C:\\secret", "FILE:/tmp/secret", "C:\\secret", "/tmp/secret", "https://example/secret", "arn:aws:ssm:secret", "key\nother", " key ", "--auth-key=secret"} {
		t.Run(key, func(t *testing.T) {
			mockRegistration(t, func(context.Context, string, ...string) (string, error) {
				t.Fatal("invalid key invoked CLI")
				return "", nil
			})
			if _, err := Register(context.Background(), key, ""); err == nil || strings.Contains(err.Error(), key) {
				t.Fatalf("err=%v", err)
			}
		})
	}
	mockRegistration(t, func(_ context.Context, _ string, args ...string) (string, error) {
		if args[0] == "status" {
			return `{"BackendState":"NeedsLogin"}`, nil
		}
		if args[0] == "debug" {
			return `{"ControlURL":"https://existing.example","Config":null}`, nil
		}
		t.Fatal("migration command", args)
		return "", nil
	})
	mockLoginServer(t, "https://configured.example", true, nil)
	if _, err := Register(context.Background(), "", "https://configured.example"); err == nil {
		t.Fatal("implicit migration accepted")
	}
}

func TestRegisterKeyFileAndCleanup(t *testing.T) {
	key := "tskey-auth-test-secret"
	var path string
	count := 0
	mockRegistration(t, func(_ context.Context, _ string, args ...string) (string, error) {
		switch args[0] {
		case "status":
			count++
			if count == 1 {
				return `{"BackendState":"NeedsLogin"}`, nil
			}
			return `{"BackendState":"Running"}`, nil
		case "debug":
			return `{"ControlURL":"https://existing.example","CorpDNS":true}`, nil
		case "up":
			for _, arg := range args {
				if strings.Contains(arg, key) {
					t.Fatal("key in argv")
				}
				if strings.HasPrefix(arg, "--auth-key=file:") {
					path = strings.TrimPrefix(arg, "--auth-key=file:")
				}
			}
			if path == "" {
				t.Fatal("missing key file")
			}
			b, err := os.ReadFile(path)
			if err != nil || string(b) != key {
				t.Fatalf("key file err=%v", err)
			}
			sd, err := windows.GetNamedSecurityInfo(path, windows.SE_FILE_OBJECT, windows.DACL_SECURITY_INFORMATION)
			if err != nil {
				t.Fatal(err)
			}
			user, err := windows.GetCurrentProcessToken().GetTokenUser()
			if err != nil {
				t.Fatal(err)
			}
			acl := sd.String()
			if !strings.Contains(acl, "D:P") || !strings.Contains(acl, ";;;SY)") || !strings.Contains(acl, ";;;"+user.User.Sid.String()+")") || strings.Count(acl, "(A;") != 2 {
				t.Fatalf("unsafe ACL: %s", acl)
			}
			return `{"BackendState":"Running"}`, nil
		}
		t.Fatal(args)
		return "", nil
	})
	r, err := Register(context.Background(), key, "")
	if err != nil || r.Backend != "Running" {
		t.Fatalf("%+v %v", r, err)
	}
	if _, err := os.Stat(path); !os.IsNotExist(err) {
		t.Fatalf("key file remains: %v", err)
	}
}

func TestRegisterBusyAndCancellation(t *testing.T) {
	started, finished := make(chan struct{}), make(chan struct{})
	mockRegistration(t, func(ctx context.Context, _ string, args ...string) (string, error) {
		close(started)
		<-ctx.Done()
		close(finished)
		return "sensitive", ctx.Err()
	})
	ctx, cancel := context.WithCancel(context.Background())
	done := make(chan error, 1)
	go func() { _, err := Register(ctx, "", ""); done <- err }()
	<-started
	before := time.Now()
	if _, err := Register(context.Background(), "", ""); !errors.Is(err, ErrRegistrationBusy) {
		t.Fatalf("err=%v", err)
	}
	if time.Since(before) > time.Second {
		t.Fatal("duplicate queued")
	}
	cancel()
	if err := <-done; !errors.Is(err, context.Canceled) {
		t.Fatalf("err=%v", err)
	}
	<-finished
}

func TestRegistrationCleanupFailureReported(t *testing.T) {
	old := registrationKeyFile
	registrationKeyFile = func(string) (string, func() error, error) {
		return "mock-key-file", func() error { return errors.New("sensitive removal error") }, nil
	}
	t.Cleanup(func() { registrationKeyFile = old })
	count := 0
	mockRegistration(t, func(_ context.Context, _ string, args ...string) (string, error) {
		switch args[0] {
		case "status":
			count++
			if count == 1 {
				return `{"BackendState":"NeedsLogin"}`, nil
			}
			return `{"BackendState":"Running"}`, nil
		case "debug":
			return `{"ControlURL":"https://existing.example"}`, nil
		case "up":
			return "", nil
		}
		t.Fatal(args)
		return "", nil
	})
	_, err := Register(context.Background(), "secret-key", "")
	if err == nil || !strings.Contains(err.Error(), "清理") || strings.Contains(err.Error(), "sensitive") {
		t.Fatalf("err=%v", err)
	}
}

func TestRegistrationInitialServerAndPreferenceGuards(t *testing.T) {
	mockLoginServer(t, "https://configured.example", true, nil)
	for _, tc := range []struct {
		prefs         string
		fail, initial bool
	}{
		{`{"ControlURL":"","Config":null}`, false, true},
		{`{"ControlURL":"https://controlplane.tailscale.com","Config":null}`, false, false},
		{`{"ControlURL":"https://other.example","Config":null}`, false, false},
		{`{"ControlURL":"https://configured.example","ForceDaemon":false}`, false, false},
		{`{"ControlURL":"https://configured.example","ExitNodeID":"unresolvable"}`, true, false},
		{`{"ControlURL":"https://configured.example","AdvertiseRoutes":["not a route"]}`, true, false},
	} {
		args, err := registrationArgs(tc.prefs, "https://configured.example")
		if (err != nil) != tc.fail {
			t.Fatalf("prefs=%s err=%v", tc.prefs, err)
		}
		if err == nil && !strings.Contains(strings.Join(args, " "), fmt.Sprintf("--unattended=%t", tc.initial)) {
			t.Fatal(args)
		}
	}
}

func TestRegisterCancellationDuringUpCleansKeyAndUnlocks(t *testing.T) {
	for _, timeout := range []bool{false, true} {
		t.Run(fmt.Sprint(timeout), func(t *testing.T) {
			started := make(chan struct{})
			var path string
			mockRegistration(t, func(ctx context.Context, _ string, args ...string) (string, error) {
				switch args[0] {
				case "status":
					return `{"BackendState":"NeedsLogin"}`, nil
				case "debug":
					return `{"ControlURL":"https://existing.example"}`, nil
				case "up":
					for _, arg := range args {
						if strings.HasPrefix(arg, "--auth-key=file:") {
							path = strings.TrimPrefix(arg, "--auth-key=file:")
						}
					}
					close(started)
					<-ctx.Done()
					return "secret raw response", ctx.Err()
				}
				t.Fatal(args)
				return "", nil
			})
			var ctx context.Context
			var cancel context.CancelFunc
			want := context.Canceled
			if timeout {
				ctx, cancel = context.WithTimeout(context.Background(), 100*time.Millisecond)
				want = context.DeadlineExceeded
			} else {
				ctx, cancel = context.WithCancel(context.Background())
			}
			defer cancel()
			done := make(chan error, 1)
			go func() { _, err := Register(ctx, "test-secret", ""); done <- err }()
			<-started
			if !timeout {
				cancel()
			}
			if err := <-done; !errors.Is(err, want) {
				t.Fatalf("err=%v", err)
			}
			if path == "" {
				t.Fatal("CLI never received key file")
			}
			if _, err := os.Stat(path); !os.IsNotExist(err) {
				t.Fatalf("key file remains: %v", err)
			}
			if !registrationLock.TryLock() {
				t.Fatal("registration lock remains held")
			}
			registrationLock.Unlock()
		})
	}
}

func TestConnectNeedsLoginDoesNotRunUpOrExposeText(t *testing.T) {
	mockService(t, func() ServiceState { return ServiceState{Installed: true, Running: true, State: "running"} })
	mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
		if args[0] == "debug" {
			return `{"ControlURL":"https://control.example","Config":{}}`, nil
		}
		if !reflect.DeepEqual(args, []string{"status", "--json"}) {
			t.Fatal("unexpected mutation", args)
		}
		return `{"BackendState":"NeedsLogin","AuthURL":"https://control.example/a/structured"}`, nil
	})
	out, err := Connect("")
	var login *LoginRequiredError
	if out != "" || !errors.As(err, &login) || login.Status.Backend != "NeedsLogin" || strings.Contains(err.Error(), "https:") {
		t.Fatalf("out=%s err=%v", out, err)
	}
}

func TestGetStatusAuthURL(t *testing.T) {
	mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
		if args[0] == "debug" {
			return `{"ControlURL":"https://control.example","Config":{}}`, nil
		}
		return `{"BackendState":"NeedsLogin","AuthURL":"https://control.example/a/structured"}`, nil
	})
	st, err := GetStatus()
	if err != nil || st.AuthURL != "https://control.example/a/structured" {
		t.Fatalf("%+v %v", st, err)
	}
}

// 所有命令均被替身截获；严禁这些测试操作实际后台。
func TestRegistrationRequiresProcessLogoutForCrossServer(t *testing.T) {
	prefs := `{"ControlURL":"https://old.example","Config":{"UserProfile":{"ID":7}},"CorpDNS":false}`
	state := "NeedsLogin"
	mutations := 0
	mockRegistration(t, func(_ context.Context, _ string, args ...string) (string, error) {
		switch args[0] {
		case "status":
			return `{"BackendState":"` + state + `"}`, nil
		case "debug":
			return prefs, nil
		case "logout":
			mutations++
			prefs = `{"ControlURL":"https://old.example","Config":null,"LoggedOut":true,"CorpDNS":false}`
			return "", nil
		case "up":
			mutations++
			if !strings.Contains(strings.Join(args, " "), "--login-server=https://new.example") {
				t.Fatal(args)
			}
			prefs = `{"ControlURL":"https://new.example","Config":{}}`
			state = "Running"
			return "", nil
		}
		t.Fatal(args)
		return "", nil
	})
	if _, err := Register(context.Background(), "", "https://new.example"); err == nil || mutations != 0 {
		t.Fatalf("unauthorized mutations=%d err=%v", mutations, err)
	}
	if _, err := Logout(context.Background(), "https://wrong.example"); err == nil || mutations != 0 {
		t.Fatalf("wrong server mutations=%d err=%v", mutations, err)
	}
	r, err := Logout(context.Background(), "https://old.example")
	if err != nil || r.Server != "https://old.example" || r.Backend != "NeedsLogin" || mutations != 1 {
		t.Fatalf("logout=%+v mutations=%d err=%v", r, mutations, err)
	}
	r, err = Register(context.Background(), "", "https://new.example")
	if err != nil || r.Server != "https://new.example" || mutations != 2 {
		t.Fatalf("register=%+v mutations=%d err=%v", r, mutations, err)
	}
}

func TestLogoutAuthorizationInvalidated(t *testing.T) {
	for _, change := range []string{"prefs", "profile", "state", "cancel", "failure", "revert"} {
		t.Run(change, func(t *testing.T) {
			state := "Running"
			prefs := `{"ControlURL":"https://old.example","Config":{"ID":"old"}}`
			ups := 0
			mockRegistration(t, func(ctx context.Context, _ string, args ...string) (string, error) {
				switch args[0] {
				case "status":
					return `{"BackendState":"` + state + `"}`, nil
				case "debug":
					return prefs, nil
				case "logout":
					state = "NeedsLogin"
					prefs = `{"ControlURL":"https://old.example","Config":null,"LoggedOut":true}`
					if change == "failure" {
						return "secret raw error", errors.New("secret")
					}
					return "", nil
				case "up":
					ups++
					return "", nil
				}
				t.Fatal(args)
				return "", nil
			})
			_, err := Logout(context.Background(), "https://old.example")
			if (err != nil) != (change == "failure") {
				t.Fatal(err)
			}
			switch change {
			case "prefs":
				prefs = `{"ControlURL":"https://old.example","Config":null,"LoggedOut":true,"CorpDNS":false}`
			case "profile":
				prefs = `{"ControlURL":"https://old.example","Config":{"ID":"other"},"LoggedOut":true}`
			case "state":
				state = "Stopped"
			case "cancel":
				ctx, cancel := context.WithCancel(context.Background())
				cancel()
				if _, err := Register(ctx, "", "https://new.example"); !errors.Is(err, context.Canceled) {
					t.Fatal(err)
				}
			case "revert":
				state = "Running"
				mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
					if args[0] == "debug" {
						return prefs, nil
					}
					return `{"BackendState":"Running"}`, nil
				})
				_, _ = GetStatus()
				state = "NeedsLogin"
			}
			if _, err := Register(context.Background(), "", "https://new.example"); err == nil || ups != 0 {
				t.Fatalf("ups=%d err=%v", ups, err)
			}
		})
	}
}

func TestLogoutSingleCommandCancellationAndSharedLock(t *testing.T) {
	started := make(chan struct{})
	count := 0
	mockRegistration(t, func(ctx context.Context, _ string, args ...string) (string, error) {
		switch args[0] {
		case "status":
			return `{"BackendState":"Running"}`, nil
		case "debug":
			return `{"ControlURL":"https://old.example","Config":{}}`, nil
		case "logout":
			count++
			close(started)
			<-ctx.Done()
			return "secret", ctx.Err()
		}
		t.Fatal(args)
		return "", nil
	})
	ctx, cancel := context.WithCancel(context.Background())
	done := make(chan error, 1)
	go func() { _, err := Logout(ctx, "https://old.example"); done <- err }()
	<-started
	if _, err := Register(context.Background(), "", ""); !errors.Is(err, ErrRegistrationBusy) {
		t.Fatal(err)
	}
	if _, err := Logout(context.Background(), "https://old.example"); !errors.Is(err, ErrRegistrationBusy) {
		t.Fatal(err)
	}
	cancel()
	if err := <-done; !errors.Is(err, context.Canceled) || count != 1 {
		t.Fatalf("count=%d err=%v", count, err)
	}
}

func TestSafeAuthURLServerBoundary(t *testing.T) {
	for _, tc := range []struct {
		raw, server string
		ok          bool
	}{
		{"https://actual.example:8443/register/a", "https://actual.example:8443", true},
		{"https://actual.example/register/a", "https://actual.example:8443", false},
		{"https://actual.example:8444/register/a", "https://actual.example:8443", false},
		{"https://evil.example/register/a", "https://actual.example", false},
		{"https://actual.example.evil/register/a", "https://actual.example", false},
		{"https://login.tailscale.com/a/key", DefaultLoginServer, true},
		{"https://login.tailscale.com:8443/a/key", DefaultLoginServer, false},
		{"https://login.tailscale.com/a/key", "https://actual.example", false},
		{"https://actual.example:443/a/key", "https://actual.example", true},
		{"http://actual.example/a/key", "https://actual.example", false},
		{"https://user@actual.example/a/key", "https://actual.example", false},
		{"https://actual.example/a/key", "", false},
	} {
		if got := safeAuthURL(tc.raw, tc.server); (got != "") != tc.ok {
			t.Errorf("raw=%s server=%s got=%s", tc.raw, tc.server, got)
		}
	}
}

func TestLogoutResetPreservesPreferencesAndFailureCannotBecomeInitial(t *testing.T) {
	for _, fail := range []bool{false, true} {
		t.Run(fmt.Sprint(fail), func(t *testing.T) {
			prefs := `{"ControlURL":"https://old.example","Config":{"UserProfile":{"ID":1}},"CorpDNS":false,"RouteAll":true,"ExitNodeIP":"100.64.0.9","Hostname":"kept"}`
			state := "Running"
			ups := 0
			mockRegistration(t, func(_ context.Context, _ string, args ...string) (string, error) {
				switch args[0] {
				case "debug":
					return prefs, nil
				case "status":
					return `{"BackendState":"` + state + `"}`, nil
				case "logout":
					prefs = `{"ControlURL":"","Config":null}`
					state = "NeedsLogin"
					if fail {
						return "secret", errors.New("secret")
					}
					return "", nil
				case "up":
					ups++
					joined := strings.Join(args, " ")
					for _, want := range []string{"--accept-dns=false", "--accept-routes=true", "--exit-node=100.64.0.9", "--hostname=kept", "--login-server=https://new.example"} {
						if !strings.Contains(joined, want) {
							t.Errorf("missing %s in %s", want, joined)
						}
					}
					prefs = `{"ControlURL":"https://new.example","Config":{}}`
					state = "Running"
					return "", nil
				}
				t.Fatal(args)
				return "", nil
			})
			_, err := Logout(context.Background(), "https://old.example")
			if (err != nil) != fail {
				t.Fatal(err)
			}
			_, err = Register(context.Background(), "", "https://new.example")
			if fail && (err == nil || ups != 0) || !fail && (err != nil || ups != 1) {
				t.Fatalf("ups=%d err=%v", ups, err)
			}
		})
	}
}

func TestLogoutDoesNotGrantAfterConcurrentObservation(t *testing.T) {
	for _, failure := range []bool{false, true} {
		t.Run(fmt.Sprint(failure), func(t *testing.T) {
			entered, release := make(chan struct{}), make(chan struct{})
			prefsReads, ups := 0, 0
			mockRegistration(t, func(_ context.Context, _ string, args ...string) (string, error) {
				switch args[0] {
				case "status":
					if prefsReads == 0 {
						return `{"BackendState":"Running"}`, nil
					}
					return `{"BackendState":"NeedsLogin"}`, nil
				case "debug":
					prefsReads++
					if prefsReads == 2 {
						close(entered)
						<-release
					}
					return `{"ControlURL":"https://old.example","Config":null}`, nil
				case "logout":
					return "", nil
				case "up":
					ups++
					return "", nil
				}
				return "", nil
			})
			mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
				if failure {
					return "", errors.New("read failed")
				}
				if args[0] == "status" {
					return `{"BackendState":"Running"}`, nil
				}
				return `{"ControlURL":"https://old.example","Config":null}`, nil
			})
			done := make(chan error, 1)
			go func() { _, err := Logout(context.Background(), "https://old.example"); done <- err }()
			<-entered
			if failure {
				_, _ = ActualLoginServer()
			} else {
				_, _ = GetStatus()
			}
			close(release)
			if err := <-done; err == nil {
				t.Fatal("concurrent observation did not prevent authorization")
			}
			if _, err := Register(context.Background(), "", "https://new.example"); err == nil || ups != 0 {
				t.Fatalf("up=%d err=%v", ups, err)
			}
		})
	}
}

func TestConsumeLogoutAuthorization(t *testing.T) {
	mockLoginServer(t, DefaultLoginServer, false, nil)
	prefs, state := [32]byte{1}, [32]byte{2}
	grant := func() uint64 {
		logoutAuthorization.Lock()
		defer logoutAuthorization.Unlock()
		logoutAuthorization.server, logoutAuthorization.prefs, logoutAuthorization.state = "https://old.example", prefs, state
		logoutAuthorization.args = []string{"up", "--login-server=https://old.example"}
		return logoutAuthorization.epoch
	}
	epoch := grant()
	invalidateLogoutAuthorization()
	grant()
	if _, ok := consumeLogoutAuthorization("https://old.example", prefs, state, epoch); ok {
		t.Fatal("revoked epoch consumed a new grant")
	}
	epoch = grant()
	start, results := make(chan struct{}), make(chan bool, 2)
	for i := 0; i < 2; i++ {
		go func() {
			<-start
			_, ok := consumeLogoutAuthorization("https://old.example", prefs, state, epoch)
			results <- ok
		}()
	}
	close(start)
	a, b := <-results, <-results
	if a == b {
		t.Fatal("authorization must be consumed exactly once")
	}
}

func TestStatusServerReadFailureNeverUsesConfigOrAuthURL(t *testing.T) {
	mockLoginServer(t, "https://configured.example", true, nil)
	for _, prefs := range []string{"", `{}`, `null`, `{"ControlURL":"","Config":null}`, `{"ControlURL":"https://actual.example","Config":{}}`} {
		mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
			if args[0] == "debug" {
				if prefs == "" {
					return "secret", errors.New("secret")
				}
				return prefs, nil
			}
			return `{"BackendState":"NeedsLogin","AuthURL":"https://configured.example/a/secret"}`, nil
		})
		st, err := GetStatus()
		if err != nil {
			t.Fatal(err)
		}
		want := ""
		if strings.Contains(prefs, "actual.example") {
			want = "https://actual.example"
		}
		if st.Server != want || st.AuthURL != "" {
			t.Fatalf("status=%+v", st)
		}
	}
}

func TestRegisterExplicitInitialAndConfigErrorExisting(t *testing.T) {
	for _, initial := range []bool{true, false} {
		t.Run(fmt.Sprint(initial), func(t *testing.T) {
			prefs := `{"ControlURL":"https://actual.example","Config":{"UserProfile":{"ID":7}}}`
			if initial {
				prefs = `{"ControlURL":"","Config":null}`
			}
			state := "NeedsLogin"
			mockRegistration(t, func(_ context.Context, _ string, args ...string) (string, error) {
				switch args[0] {
				case "debug":
					return prefs, nil
				case "status":
					return `{"BackendState":"` + state + `"}`, nil
				case "up":
					if !strings.Contains(strings.Join(args, " "), "--login-server=https://actual.example") {
						t.Fatal(args)
					}
					prefs = `{"ControlURL":"https://actual.example","Config":{}}`
					state = "Running"
					return "", nil
				}
				t.Fatal(args)
				return "", nil
			})
			mockLoginServer(t, "https://broken.example", true, errors.New("bad config"))
			server := ""
			if initial {
				server = "https://actual.example"
			}
			r, err := Register(context.Background(), "", server)
			if err != nil || r.Server != "https://actual.example" {
				t.Fatalf("r=%+v err=%v", r, err)
			}
		})
	}
}
