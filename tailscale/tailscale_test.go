package tailscale

import (
	"errors"
	"os"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
	"time"

	"golang.org/x/sys/windows"
)

func mockCommands(t *testing.T, f func(time.Duration, string, ...string) (string, error)) {
	t.Helper()
	old := commandOutput
	commandOutput = f
	t.Cleanup(func() { commandOutput = old })
}

func mockLoginServer(t *testing.T, server string, explicit bool, err error) {
	t.Helper()
	logoutAuthorization.Lock()
	oldAuthServer, oldSeen, oldPrefs, oldState := logoutAuthorization.server, logoutAuthorization.seenNetwork, logoutAuthorization.prefs, logoutAuthorization.state
	logoutAuthorization.server, logoutAuthorization.seenNetwork = "", false
	logoutAuthorization.Unlock()
	t.Cleanup(func() {
		logoutAuthorization.Lock()
		logoutAuthorization.server, logoutAuthorization.seenNetwork, logoutAuthorization.prefs, logoutAuthorization.state = oldAuthServer, oldSeen, oldPrefs, oldState
		logoutAuthorization.Unlock()
	})
	oldServer, oldExplicit, oldError := LoginServer, loginServerExplicit, loginServerError
	LoginServer, loginServerExplicit, loginServerError = server, explicit, err
	t.Cleanup(func() { LoginServer, loginServerExplicit, loginServerError = oldServer, oldExplicit, oldError })
}

func TestUpPreservesPreferences(t *testing.T) {
	mockLoginServer(t, DefaultLoginServer, false, nil)
	for _, tc := range []struct {
		name, prefs string
		calls       [][]string
		fail        bool
	}{
		{"existing stopped", `{"ControlURL":"` + LoginServer + `","CorpDNS":false,"ExitNodeID":"abc","ExitNodeAllowLANAccess":true,"WantRunning":false}`, [][]string{{"set", "--unattended=true"}, {"up"}, {"status", "--json"}}, false},
		{"existing no GUI", `{"ControlURL":"` + LoginServer + `","WantRunning":true}`, [][]string{{"set", "--unattended=true"}, {"status", "--json"}}, false},
		{"already unattended running", `{"ControlURL":"` + LoginServer + `","WantRunning":true,"ForceDaemon":true}`, [][]string{{"status", "--json"}}, false},
		{"already unattended stopped", `{"ControlURL":"` + LoginServer + `","WantRunning":false,"ForceDaemon":true}`, [][]string{{"up"}, {"status", "--json"}}, false},
		{"initial", `{"ControlURL":"","Config":null}`, [][]string{{"up", "--login-server=" + LoginServer, "--unattended=true"}, {"status", "--json"}}, false},
		{"default initial", `{"ControlURL":"https://controlplane.tailscale.com","Config":null}`, [][]string{{"set", "--unattended=true"}, {"up"}, {"status", "--json"}}, false},
		{"official logged in", `{"ControlURL":"https://controlplane.tailscale.com","Config":{}}`, [][]string{{"set", "--unattended=true"}, {"up"}, {"status", "--json"}}, false},
		{"missing identity", `{"ControlURL":"https://controlplane.tailscale.com"}`, [][]string{{"set", "--unattended=true"}, {"up"}, {"status", "--json"}}, false},
		{"existing headscale", `{"ControlURL":"https://headscale.example.com","Config":null}`, [][]string{{"set", "--unattended=true"}, {"up"}, {"status", "--json"}}, false},
		{"existing headscale running", `{"ControlURL":"https://headscale.example.com","WantRunning":true}`, [][]string{{"set", "--unattended=true"}, {"status", "--json"}}, false},
		{"malformed", `not json`, nil, true},
	} {
		t.Run(tc.name, func(t *testing.T) {
			mockLoginServer(t, DefaultLoginServer, false, nil)
			var calls [][]string
			mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
				calls = append(calls, args)
				if len(calls) == 1 {
					return tc.prefs, nil
				}
				if args[0] == "status" {
					return `{"BackendState":"Running"}`, nil
				}
				return "", nil
			})
			out, err := Up("")
			if err == nil && out != "" {
				t.Fatalf("successful connect leaked prefs as command output: %q", out)
			}
			if (err != nil) != tc.fail {
				t.Fatalf("error=%v", err)
			}
			if !tc.fail {
				tc.calls = append(tc.calls, []string{"debug", "prefs"})
			}
			if !reflect.DeepEqual(calls[1:], tc.calls) && !(len(calls) == 1 && tc.fail) {
				t.Fatalf("calls=%v want=%v", calls[1:], tc.calls)
			}
		})
	}
}

func TestLoadLoginServer(t *testing.T) {
	exe := filepath.Join("bundle", "TailscaleZH.exe")
	portable := filepath.Join("bundle", "config.json")
	user := filepath.Join("appdata", "TailscaleZH", "config.json")
	for _, tc := range []struct {
		name, env, portable, user, want string
		explicit, fail                  bool
	}{
		{"default", "", "", "", DefaultLoginServer, false, false},
		{"environment wins", "https://headscale.example.com:8443/", "not json", "not json", "https://headscale.example.com:8443", true, false},
		{"portable wins", "", `{"loginServer":"https://headscale.example.com"}`, `{"loginServer":"https://ignored.example.com"}`, "https://headscale.example.com", true, false},
		{"appdata", "", "", `{"loginServer":"https://headscale.example.com"}`, "https://headscale.example.com", true, false},
		{"empty file field shadows appdata", "", `{}`, `{"loginServer":"https://headscale.example.com"}`, DefaultLoginServer, false, false},
		{"empty field", "", `{"loginServer":"  "}`, "", DefaultLoginServer, false, false},
		{"malformed", "", `{`, "", DefaultLoginServer, false, true},
		{"wrong field type", "", `{"loginServer":123}`, "", DefaultLoginServer, false, true},
		{"invalid environment", "http://headscale.example.com", "", "", DefaultLoginServer, true, true},
		{"invalid file url", "", `{"loginServer":"https://user@headscale.example.com"}`, "", DefaultLoginServer, true, true},
	} {
		t.Run(tc.name, func(t *testing.T) {
			files := map[string]string{portable: tc.portable, user: tc.user}
			var reads int
			got, explicit, err := loadLoginServer(func(key string) string {
				if key == "APPDATA" {
					return "appdata"
				}
				return tc.env
			}, func() (string, error) { return exe, nil }, func(path string) ([]byte, error) {
				reads++
				if value := files[path]; value != "" {
					return []byte(value), nil
				}
				return nil, os.ErrNotExist
			})
			if got != tc.want || explicit != tc.explicit || (err != nil) != tc.fail {
				t.Fatalf("got=%q explicit=%v err=%v", got, explicit, err)
			}
			if tc.env != "" && reads != 0 {
				t.Fatal("environment override read config files")
			}
		})
	}
	_, _, err := loadLoginServer(func(string) string { return "" }, func() (string, error) { return exe, nil }, func(string) ([]byte, error) { return nil, os.ErrPermission })
	if err == nil {
		t.Fatal("unreadable configuration silently ignored")
	}
}

func TestParseLoginServer(t *testing.T) {
	for _, raw := range []string{"http://headscale.example.com", "https:///path", "https://user:password@headscale.example.com", "https://headscale.example.com?x=1", "https://headscale.example.com?", "https://headscale.example.com#x", "https://headscale.example.com:", "https://headscale.example.com:0", "https://headscale.example.com:65536", "https://headscale.example.com:abc"} {
		if _, err := parseLoginServer(raw); err == nil {
			t.Errorf("accepted %q", raw)
		}
	}
}

func TestUpExplicitServer(t *testing.T) {
	for _, tc := range []struct {
		name, server, prefs string
		calls               [][]string
		fail                bool
	}{
		{"initial headscale", "https://headscale.example.com", `{"ControlURL":"","Config":null}`, [][]string{{"up", "--login-server=https://headscale.example.com", "--unattended=true"}, {"status", "--json"}}, false},
		{"default not initial", "https://headscale.example.com", `{"ControlURL":"https://controlplane.tailscale.com","Config":null}`, [][]string{{"set", "--unattended=true"}, {"up"}, {"status", "--json"}}, false},
		{"legacy default not initial", "https://headscale.example.com", `{"ControlURL":"https://login.tailscale.com","Config":null}`, [][]string{{"set", "--unattended=true"}, {"up"}, {"status", "--json"}}, false},
		{"same network trailing slash", "https://headscale.example.com", `{"ControlURL":"https://headscale.example.com/","WantRunning":true,"ForceDaemon":true}`, [][]string{{"status", "--json"}}, false},
		{"official logged in", "https://headscale.example.com", `{"ControlURL":"https://controlplane.tailscale.com","Config":{}}`, [][]string{{"set", "--unattended=true"}, {"up"}, {"status", "--json"}}, false},
		{"official identity unknown", "https://headscale.example.com", `{"ControlURL":"https://controlplane.tailscale.com"}`, [][]string{{"set", "--unattended=true"}, {"up"}, {"status", "--json"}}, false},
		{"headscale to official", DefaultLoginServer, `{"ControlURL":"https://headscale.example.com","Config":null}`, [][]string{{"set", "--unattended=true"}, {"up"}, {"status", "--json"}}, false},
		{"port mismatch", "https://headscale.example.com:8443", `{"ControlURL":"https://headscale.example.com","Config":{}}`, [][]string{{"set", "--unattended=true"}, {"up"}, {"status", "--json"}}, false},
	} {
		t.Run(tc.name, func(t *testing.T) {
			mockLoginServer(t, tc.server, true, nil)
			var calls [][]string
			mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
				if args[0] == "debug" {
					return tc.prefs, nil
				}
				calls = append(calls, args)
				return `{"BackendState":"Running"}`, nil
			})
			if _, err := Up(""); (err != nil) != tc.fail {
				t.Fatalf("err=%v", err)
			}
			if !reflect.DeepEqual(calls, tc.calls) {
				t.Fatalf("calls=%v want=%v", calls, tc.calls)
			}
		})
	}
}

func TestCurrentLoginServer(t *testing.T) {
	for _, tc := range []struct {
		prefs, want string
		fail        bool
	}{
		{`{"ControlURL":"https://actual.example:8443/","Config":{}}`, "https://actual.example:8443", false},
		{`{"ControlURL":"","Config":null}`, "https://configured.example", false},
		{`{"ControlURL":""}`, "", true},
		{`{"ControlURL":"","Config":{}}`, "", true},
		{`{"ControlURL":"","Config":null,"LoggedOut":true}`, "", true},
		{`{"ControlURL":"https://controlplane.tailscale.com","Config":null}`, DefaultLoginServer, false},
		{`not json`, "", true},
		{`null`, "", true},
	} {
		t.Run(tc.prefs, func(t *testing.T) {
			mockLoginServer(t, "https://configured.example", true, nil)
			mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
				if !reflect.DeepEqual(args, []string{"debug", "prefs"}) {
					t.Fatal(args)
				}
				return tc.prefs, nil
			})
			got, err := CurrentLoginServer()
			if got != tc.want || (err != nil) != tc.fail {
				t.Fatalf("got=%q err=%v", got, err)
			}
		})
	}
	mockLoginServer(t, "https://configured.example", true, errors.New("bad config"))
	mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
		return `{"ControlURL":"https://actual.example","Config":{}}`, nil
	})
	if got, err := CurrentLoginServer(); err != nil || got != "https://actual.example" {
		t.Fatalf("%s %v", got, err)
	}
	mockCommands(t, func(time.Duration, string, ...string) (string, error) { return "secret", errors.New("secret") })
	if got, err := ActualLoginServer(); err == nil || got != "" || strings.Contains(err.Error(), "secret") {
		t.Fatalf("%s %v", got, err)
	}
}

func TestUnattendedFailureNeverRunsUp(t *testing.T) {
	mockLoginServer(t, DefaultLoginServer, false, nil)
	var calls int
	mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
		calls++
		switch calls {
		case 1:
			return `{"ControlURL":"` + LoginServer + `","WantRunning":false}`, nil
		case 2:
			if !reflect.DeepEqual(args, []string{"set", "--unattended=true"}) {
				t.Fatalf("args=%v", args)
			}
			return "access denied", errors.New("exit 5")
		default:
			t.Fatal("up/status must not run after unattended setup fails")
			return "", nil
		}
	})
	if out, err := Up(""); err == nil || out != "access denied" {
		t.Fatalf("out=%q err=%v", out, err)
	}
}

func TestBackendConfirmation(t *testing.T) {
	old := backendSleep
	backendSleep = func(time.Duration) {}
	t.Cleanup(func() { backendSleep = old })
	for _, tc := range []struct {
		state, want string
		fail        bool
	}{
		{"Running", "Running", false},
		{"Stopped", "Stopped", false},
		{"NoState", "Running", true},
		{"NoState", "Stopped", true},
		{"NeedsLogin", "Running", true},
		{"NeedsMachineAuth", "Running", true},
	} {
		t.Run(tc.state+"/"+tc.want, func(t *testing.T) {
			mockCommands(t, func(time.Duration, string, ...string) (string, error) {
				return `{"BackendState":"` + tc.state + `"}`, nil
			})
			if err := waitForBackend(tc.want); (err != nil) != tc.fail {
				t.Fatalf("err=%v", err)
			}
		})
	}
}

func TestDownConfirmsStopped(t *testing.T) {
	var calls [][]string
	mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
		calls = append(calls, args)
		if args[0] == "status" {
			return `{"BackendState":"Stopped"}`, nil
		}
		return "", nil
	})
	if _, err := Down(); err != nil {
		t.Fatal(err)
	}
	if !reflect.DeepEqual(calls, [][]string{{"down"}, {"status", "--json"}, {"debug", "prefs"}}) {
		t.Fatalf("calls=%v", calls)
	}
}
func TestPGetCorpDNS(t *testing.T) {
	for _, payload := range []string{`{"CorpDNS":true,"ExitNodeAllowLANAccess":true}`, `{"CorpDNS":false}`} {
		mockCommands(t, func(time.Duration, string, ...string) (string, error) { return payload, nil })
		p, err := PGet()
		if err != nil {
			t.Fatal(err)
		}
		if p.AcceptDNS != strings.Contains(payload, `"CorpDNS":true`) {
			t.Fatalf("prefs=%+v", p)
		}
	}
	mockCommands(t, func(time.Duration, string, ...string) (string, error) { return `{"AcceptDNS":true}`, nil })
	if _, err := PGet(); err == nil {
		t.Fatal("missing field accepted")
	}
}
func TestResolveBinSameDirectoryFirst(t *testing.T) {
	exe := `C:\bundle\TailscaleZH.exe`
	same := filepath.Join(filepath.Dir(exe), "tailscale.exe")
	info, err := os.Stat(os.Args[0])
	if err != nil {
		t.Fatal(err)
	}
	var tried []string
	got := resolveBinAt(exe, func(p string) (os.FileInfo, error) { tried = append(tried, p); return info, nil })
	if got != same || len(tried) != 1 {
		t.Fatalf("got=%s tried=%v", got, tried)
	}
	got = resolveBinAt(exe, func(string) (os.FileInfo, error) { return nil, os.ErrNotExist })
	if got != "tailscale" {
		t.Fatal(got)
	}
}
func TestConnectionStateDoesNotInventDirectPath(t *testing.T) {
	if got := toPeer(PeerRaw{Online: true, Relay: "tok"}).Conn; got != "待检测" {
		t.Fatal(got)
	}
	if got := toPeer(PeerRaw{Online: true, CurAddr: "1.2.3.4:123"}).Conn; got != "直连" {
		t.Fatal(got)
	}
}
func TestServiceStates(t *testing.T) {
	for state, want := range map[uint32]string{windows.SERVICE_RUNNING: "running", windows.SERVICE_STOPPED: "stopped", windows.SERVICE_START_PENDING: "starting", windows.SERVICE_STOP_PENDING: "stopping", 99: "unknown"} {
		got := serviceState(state, 321)
		if got.State != want || got.PID != "321" || got.Running != (want == "running") {
			t.Fatalf("%+v", got)
		}
	}
}
func mockService(t *testing.T, query func() ServiceState) {
	t.Helper()
	old, sleep := queryService, serviceSleep
	queryService = query
	serviceSleep = func(time.Duration) {}
	t.Cleanup(func() { queryService = old; serviceSleep = sleep })
}
func TestConnectStopsOnMissingOrUnknownService(t *testing.T) {
	for _, state := range []ServiceState{{State: "notinstalled"}, {Installed: true, State: "unknown"}} {
		mockService(t, func() ServiceState { return state })
		mockCommands(t, func(time.Duration, string, ...string) (string, error) { t.Fatal("command ran"); return "", nil })
		if _, err := Connect(""); err == nil {
			t.Fatal("expected error")
		}
	}
}
func TestStartFailureNeverRunsUp(t *testing.T) {
	mockService(t, func() ServiceState { return ServiceState{Installed: true, State: "stopped"} })
	var calls int
	mockCommands(t, func(_ time.Duration, bin string, args ...string) (string, error) {
		calls++
		if !strings.HasSuffix(bin, "powershell.exe") {
			t.Fatal(bin)
		}
		script := args[len(args)-1]
		if !strings.Contains(script, "-PassThru") || !strings.Contains(script, "exit $p.ExitCode") {
			t.Fatal(script)
		}
		return "failed", errors.New("exit 5")
	})
	if _, err := Connect(""); err == nil || calls != 1 {
		t.Fatalf("err=%v calls=%d", err, calls)
	}
}
func TestWaitTimeoutAndStopPending(t *testing.T) {
	mockService(t, func() ServiceState { return ServiceState{Installed: true, State: "stopping"} })
	if err := waitForState("stopped"); err == nil {
		t.Fatal("stop_pending accepted as stopped")
	}
	if err := WaitForService(); err == nil {
		t.Fatal("missing timeout")
	}
}
func TestRestartWaitsForStop(t *testing.T) {
	state := "running"
	mockService(t, func() ServiceState { return ServiceState{Installed: true, Running: state == "running", State: state} })
	var actions []string
	mockCommands(t, func(_ time.Duration, _ string, args ...string) (string, error) {
		script := args[len(args)-1]
		if strings.Contains(script, "'stop'") {
			actions = append(actions, "stop")
			state = "stopped"
		} else {
			actions = append(actions, "start")
			state = "running"
		}
		return "", nil
	})
	if _, err := ServiceRestart(); err != nil {
		t.Fatal(err)
	}
	if !reflect.DeepEqual(actions, []string{"stop", "start"}) {
		t.Fatal(actions)
	}
}
