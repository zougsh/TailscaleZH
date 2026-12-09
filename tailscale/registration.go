package tailscale

import (
	"bytes"
	"context"
	"crypto/rand"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/netip"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
)

// Registration 只公开结构化结果，绝不公开 CLI 输出、接入码或临时文件路径。
type Registration struct {
	Backend string `json:"backend"`
	Server  string `json:"server"`
	AuthURL string `json:"authURL,omitempty"`
	Message string `json:"message,omitempty"`
}

var ErrRegistrationBusy = errors.New("注册正在进行，请勿重复提交")
var registrationLock sync.Mutex
var registrationCommand = executeRegistrationCommand
var registrationKeyFile = createRegistrationKeyFile

// Config 是官方 Persist 的 JSON 名称；仅明确的空配置可视为首次使用。
type loginPrefs struct {
	ControlURL  string
	Config      json.RawMessage
	LoggedOut   bool
	WantRunning bool
	ForceDaemon bool
	fingerprint [32]byte
}

func readLoginPrefs(raw string) (*loginPrefs, error) {
	var fields map[string]json.RawMessage
	var p loginPrefs
	if json.Unmarshal([]byte(raw), &fields) != nil || fields == nil || json.Unmarshal([]byte(raw), &p) != nil {
		return nil, errors.New("本机网络偏好无效")
	}
	if _, ok := fields["ControlURL"]; !ok || bytes.Equal(bytes.TrimSpace(fields["ControlURL"]), []byte("null")) {
		return nil, errors.New("本机网络偏好缺少控制服务器")
	}
	// JSON 规范化以免缩进和字段顺序导致授权误失效，且只保留散列不保留秘密。
	var canonical any
	dec := json.NewDecoder(strings.NewReader(raw))
	dec.UseNumber()
	if dec.Decode(&canonical) != nil {
		return nil, errors.New("本机网络偏好无效")
	}
	encoded, _ := json.Marshal(canonical)
	p.fingerprint = sha256.Sum256(encoded)
	return &p, nil
}

func (p *loginPrefs) initial() bool {
	logoutAuthorization.Lock()
	seen := logoutAuthorization.seenNetwork
	logoutAuthorization.Unlock()
	return !seen && p.ControlURL == "" && bytes.Equal(bytes.TrimSpace(p.Config), []byte("null")) && !p.LoggedOut && !p.WantRunning
}

func (p *loginPrefs) actualServer() (string, error) {
	if p.ControlURL == "" {
		return "", errors.New("尚无法核实实际控制服务器")
	}
	server, err := parseLoginServer(p.ControlURL)
	if err != nil {
		return "", errors.New("实际控制服务器无效")
	}
	return server, nil
}

// 此授权不持久化，只关联本进程核实退出后的 prefs/profile 和稳定状态身份。
var logoutAuthorization struct {
	sync.Mutex
	server      string
	args        []string
	seenNetwork bool
	prefs       [32]byte
	state       [32]byte
	epoch       uint64
}

func consumeLogoutAuthorization(server string, prefs, state [32]byte, epoch uint64) ([]string, bool) {
	logoutAuthorization.Lock()
	defer logoutAuthorization.Unlock()
	if logoutAuthorization.epoch != epoch || logoutAuthorization.server != server || logoutAuthorization.prefs != prefs || logoutAuthorization.state != state {
		return nil, false
	}
	args := append([]string(nil), logoutAuthorization.args...)
	logoutAuthorization.server, logoutAuthorization.args = "", nil
	logoutAuthorization.epoch++
	return args, true
}

func invalidateLogoutAuthorization() {
	logoutAuthorization.Lock()
	logoutAuthorization.server = ""
	logoutAuthorization.args = nil
	logoutAuthorization.epoch++
	logoutAuthorization.Unlock()
}

func stateFingerprint(st *statusRaw) [32]byte {
	data, _ := json.Marshal(struct {
		Backend string
		Self    PeerRaw
	}{st.BackendState, st.Self})
	return sha256.Sum256(data)
}

func observeLoginPrefs(p *loginPrefs) {
	logoutAuthorization.Lock()
	defer logoutAuthorization.Unlock()
	if p.ControlURL != "" || p.LoggedOut || len(p.Config) > 0 && !bytes.Equal(bytes.TrimSpace(p.Config), []byte("null")) {
		logoutAuthorization.seenNetwork = true
	}
	if logoutAuthorization.server != "" && logoutAuthorization.prefs != p.fingerprint {
		logoutAuthorization.server = ""
	}
	logoutAuthorization.epoch++
}

func observeLoginState(st *statusRaw) {
	logoutAuthorization.Lock()
	defer logoutAuthorization.Unlock()
	if logoutAuthorization.server != "" && logoutAuthorization.state != stateFingerprint(st) {
		logoutAuthorization.server = ""
	}
	logoutAuthorization.epoch++
}

func registrationPrefs(ctx context.Context) (string, *loginPrefs, error) {
	raw, err := registrationCommand(ctx, Bin, "debug", "prefs")
	if ctx.Err() != nil {
		return "", nil, ctx.Err()
	}
	if err != nil {
		invalidateLogoutAuthorization()
		return "", nil, errors.New("无法读取本机网络偏好，未执行操作")
	}
	p, err := readLoginPrefs(raw)
	if err != nil {
		invalidateLogoutAuthorization()
		return "", nil, err
	}
	observeLoginPrefs(p)
	return raw, p, nil
}

// LoginRequiredError 保持 Connect 的接口不变，让调用方可引导到注册页。
type LoginRequiredError struct{ Status *Status }

func (*LoginRequiredError) Error() string {
	return "本机尚未登录，请前往注册页面完成登录"
}

func executeRegistrationCommand(ctx context.Context, bin string, args ...string) (string, error) {
	cmd := exec.CommandContext(ctx, bin, args...)
	hideWindow(cmd)
	cmd.WaitDelay = time.Second
	out, err := cmd.CombinedOutput()
	if ctx.Err() != nil {
		return "", ctx.Err()
	}
	return string(out), err
}

func registrationStatus(ctx context.Context) (*statusRaw, error) {
	out, err := registrationCommand(ctx, Bin, "status", "--json")
	if ctx.Err() != nil {
		invalidateLogoutAuthorization()
		return nil, ctx.Err()
	}
	if err != nil {
		invalidateLogoutAuthorization()
		return nil, errors.New("无法读取本机注册状态，请确认后台服务可用")
	}
	var raw statusRaw
	if json.Unmarshal([]byte(out), &raw) != nil || raw.BackendState == "" {
		invalidateLogoutAuthorization()
		return nil, errors.New("本机注册状态无效")
	}
	observeLoginState(&raw)
	return &raw, nil
}

// Register 仅操作本机，最多等待 12 秒。TryLock 使重复请求立即失败，而非排队重跑。
func Register(parent context.Context, key, server string) (result *Registration, err error) {
	if !registrationLock.TryLock() {
		return nil, ErrRegistrationBusy
	}
	defer registrationLock.Unlock()
	defer func() {
		if err != nil {
			invalidateLogoutAuthorization()
		}
	}()
	ctx, cancel := context.WithTimeout(parent, 12*time.Second)
	defer cancel()
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	if !validRegistrationKey(key) {
		return nil, errors.New("接入码格式无效，请输入实际接入码而不是文件路径或链接")
	}
	if server != "" {
		server, err = parseLoginServer(server)
		if err != nil {
			return nil, errors.New("控制服务器地址无效")
		}
	}
	svc := ServiceStatus()
	if !svc.Running {
		return nil, errors.New("请先启动本机 Tailscale 后台服务，再进行注册")
	}
	st, err := registrationStatus(ctx)
	if err != nil {
		return nil, err
	}
	prefsJSON, prefs, err := registrationPrefs(ctx)
	if err != nil {
		return nil, err
	}
	actual, actualErr := prefs.actualServer()
	logoutAuthorization.Lock()
	authorized := logoutAuthorization.server != "" && logoutAuthorization.prefs == prefs.fingerprint && logoutAuthorization.state == stateFingerprint(st)
	oldServer := logoutAuthorization.server
	authEpoch := logoutAuthorization.epoch
	logoutAuthorization.Unlock()
	if server == "" {
		switch {
		case authorized:
			server = oldServer
		case prefs.initial():
			if loginServerError != nil {
				return nil, errors.New("控制服务器配置无效，请检查配置后重试")
			}
			server, err = parseLoginServer(LoginServer)
			if err != nil {
				return nil, errors.New("控制服务器配置无效")
			}
		case actualErr == nil:
			server = actual
		default:
			return nil, actualErr
		}
	}
	if !authorized && !prefs.initial() && (actualErr != nil || server != actual) {
		return nil, errors.New("切换控制服务器前，必须由本程序核实退出当前网络")
	}
	switch st.BackendState {
	case "Running", "Stopped":
		if actualErr != nil || server != actual {
			return nil, errors.New("无法核实当前网络，未执行注册")
		}
		return &Registration{Backend: st.BackendState, Server: actual, Message: "本机已注册，无需重新注册"}, nil
	case "NeedsMachineAuth":
		if actualErr != nil || server != actual {
			return nil, errors.New("无法核实当前网络，未执行注册")
		}
		return &Registration{Backend: st.BackendState, Server: actual, Message: "设备已提交注册，请等待管理员审批"}, nil
	case "NeedsLogin":
	default:
		return nil, errors.New("后台尚未就绪，请稍后重试注册")
	}
	args, err := registrationArgs(prefsJSON, server)
	if err != nil {
		return nil, err
	}
	if authorized {
		var valid bool
		args, valid = consumeLogoutAuthorization(oldServer, prefs.fingerprint, stateFingerprint(st), authEpoch)
		if !valid {
			return nil, errors.New("退出授权已失效，请重新确认当前网络")
		}
		for i, arg := range args {
			if strings.HasPrefix(arg, "--login-server=") {
				args[i] = "--login-server=" + server
			}
		}
	} else {
		invalidateLogoutAuthorization()
	}
	if key != "" {
		path, cleanup, fileErr := registrationKeyFile(key)
		if fileErr != nil {
			return nil, fileErr
		}
		defer func() {
			if cleanupErr := cleanup(); cleanupErr != nil {
				result = nil
				err = errors.Join(err, errors.New("接入码临时文件清理失败，请关闭程序并检查临时目录中的 tailscalezh-auth 文件"))
			}
		}()
		args = append(args, "--auth-key=file:"+path)
	}
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	out, upErr := registrationCommand(ctx, Bin, args...)
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	parsed, outputError := decodeRegistrationOutput(out)
	// 无论 CLI 是否因有限等待退出，都读最终状态确认，不能把旧 AuthURL 当成接入码成功。
	final, statusErr := registrationStatus(ctx)
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	if statusErr != nil {
		return nil, statusErr
	}
	_, finalPrefs, prefsErr := registrationPrefs(ctx)
	if prefsErr != nil {
		return nil, prefsErr
	}
	verifiedServer, verifyErr := finalPrefs.actualServer()
	if verifyErr != nil || verifiedServer != server {
		return nil, errors.New("注册后的控制服务器未获核实，请刷新本机状态")
	}
	result = &Registration{Backend: final.BackendState, Server: verifiedServer}
	switch result.Backend {
	case "Running", "Stopped":
		result.Message = "本机已注册"
		return result, nil
	case "NeedsMachineAuth":
		result.Message = "设备已提交注册，请等待管理员审批"
		return result, nil
	case "NeedsLogin":
		if key == "" && !outputError {
			if parsed.BackendState == "NeedsLogin" {
				result.AuthURL = safeAuthURL(parsed.AuthURL, verifiedServer)
			}
			if result.AuthURL == "" {
				result.AuthURL = safeAuthURL(final.AuthURL, verifiedServer)
			}
			if result.AuthURL != "" {
				result.Message = "请打开登录链接完成本机注册"
				return result, nil
			}
		}
	}
	_ = upErr // CLI 错误可能包含接入码或 URL，只返回固定安全消息。
	return nil, errors.New("注册尚未完成，请检查接入码、服务器配置或稍后重试；已有网络偏好未重置")
}

// Logout 只退出调用方确认的网络；单次 logout 后只读核实，绝不自动注册。
func Logout(parent context.Context, expectedServer string) (result *Registration, err error) {
	if !registrationLock.TryLock() {
		return nil, ErrRegistrationBusy
	}
	defer registrationLock.Unlock()
	invalidateLogoutAuthorization()
	defer func() {
		if err != nil {
			invalidateLogoutAuthorization()
		}
	}()
	ctx, cancel := context.WithTimeout(parent, 12*time.Second)
	defer cancel()
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	expected, parseErr := parseLoginServer(expectedServer)
	if parseErr != nil {
		return nil, errors.New("请确认要退出的实际控制服务器")
	}
	if !ServiceStatus().Running {
		return nil, errors.New("请先启动本机后台服务")
	}
	before, err := registrationStatus(ctx)
	if err != nil {
		return nil, err
	}
	switch before.BackendState {
	case "Running", "Stopped", "NeedsLogin", "NeedsMachineAuth":
	default:
		return nil, errors.New("后台尚未就绪，未执行退出")
	}
	beforeRaw, prefs, err := registrationPrefs(ctx)
	if err != nil {
		return nil, err
	}
	actual, verifyErr := prefs.actualServer()
	if verifyErr != nil || actual != expected {
		return nil, errors.New("当前网络与确认的服务器不同，未执行退出")
	}
	savedArgs, saveErr := registrationArgs(beforeRaw, actual)
	if saveErr != nil {
		return nil, saveErr
	}
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	_, logoutErr := registrationCommand(ctx, Bin, "logout")
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	if logoutErr != nil {
		return nil, errors.New("退出未完成，请刷新本机状态后重试")
	}
	logoutAuthorization.Lock()
	validationEpoch := logoutAuthorization.epoch
	logoutAuthorization.Unlock()
	final, err := registrationStatus(ctx)
	if err != nil {
		return nil, err
	}
	_, after, err := registrationPrefs(ctx)
	if err != nil {
		return nil, err
	}
	if final.BackendState != "NeedsLogin" {
		return nil, errors.New("尚未核实退出完成，请刷新本机状态")
	}
	if !bytes.Equal(bytes.TrimSpace(after.Config), []byte("null")) && !bytes.Equal(bytes.TrimSpace(after.Config), bytes.TrimSpace(prefs.Config)) {
		return nil, errors.New("退出期间身份发生变化，请重新确认")
	}
	if after.ControlURL != "" {
		server, err := after.actualServer()
		if err != nil || server != actual {
			return nil, errors.New("退出期间网络发生变化，请重新确认")
		}
	}
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	logoutAuthorization.Lock()
	if logoutAuthorization.epoch != validationEpoch+2 {
		logoutAuthorization.Unlock()
		return nil, errors.New("退出核实期间状态已被重新观测，请刷新后重新确认")
	}
	logoutAuthorization.server, logoutAuthorization.prefs, logoutAuthorization.state = actual, after.fingerprint, stateFingerprint(final)
	logoutAuthorization.args = savedArgs
	logoutAuthorization.Unlock()
	return &Registration{Backend: final.BackendState, Server: actual, Message: "已退出当前网络，可选择服务器重新注册"}, nil
}

func validRegistrationKey(key string) bool {
	if key == "" {
		return true
	}
	if len(key) > 2048 || strings.HasPrefix(key, "-") {
		return false
	}
	for _, r := range key {
		if !(r >= 'a' && r <= 'z' || r >= 'A' && r <= 'Z' || r >= '0' && r <= '9' || r == '-' || r == '_') {
			return false
		}
	}
	return true
}

func safeAuthURL(raw, server string) string {
	u, err := url.Parse(raw)
	if err != nil || u.Scheme != "https" || u.Hostname() == "" || u.User != nil || u.Opaque != "" || strings.HasSuffix(u.Host, ":") {
		return ""
	}
	verified, err := parseLoginServer(server)
	if err != nil {
		return ""
	}
	base, _ := url.Parse(verified)
	port := func(u *url.URL) string {
		if u.Port() == "" {
			return "443"
		}
		return u.Port()
	}
	if !strings.EqualFold(u.Hostname(), base.Hostname()) || port(u) != port(base) {
		if verified != DefaultLoginServer && verified != "https://login.tailscale.com" {
			return ""
		}
		if !strings.EqualFold(u.Hostname(), "login.tailscale.com") || port(u) != "443" {
			return ""
		}
	}
	return raw
}

func decodeRegistrationOutput(out string) (last statusRaw, failed bool) {
	dec := json.NewDecoder(strings.NewReader(out))
	for {
		var block struct {
			BackendState string
			AuthURL      string
			Error        string
		}
		if err := dec.Decode(&block); err != nil {
			break
		}
		if block.Error != "" {
			failed = true
		}
		if block.BackendState != "" {
			last.BackendState = block.BackendState
			last.AuthURL = block.AuthURL
		} else if block.AuthURL != "" {
			last.AuthURL = block.AuthURL
		}
	}
	return
}

// up 的偏好参数依据官方冻结的 Windows flag 映射逐个复述；禁止 reset、logout 或 force-reauth。
// 未识别的新版本偏好由官方 CLI 的 accidental-setting-revert 检查拒绝，不解析并重跑其建议命令。
func registrationArgs(raw, server string) ([]string, error) {
	var p struct {
		ControlURL             string
		Config                 json.RawMessage
		CorpDNS                *bool
		RouteAll               bool
		ExitNodeIP             string
		ExitNodeID             string
		ExitNodeAllowLANAccess bool
		ForceDaemon            bool
		Hostname               string
		AdvertiseRoutes        []string
		AdvertiseTags          []string
		ShieldsUp              bool
		RunSSH                 bool
		PostureChecking        bool
		AppConnector           struct{ Advertise bool }
	}
	if json.Unmarshal([]byte(raw), &p) != nil {
		return nil, errors.New("本机网络偏好无效，未执行注册")
	}
	prefs, err := readLoginPrefs(raw)
	if err != nil {
		return nil, err
	}
	initial := prefs.initial()
	server, err = parseLoginServer(server)
	if err != nil {
		return nil, errors.New("当前控制服务器无效，未执行注册")
	}
	args := []string{"up", "--json", "--timeout=3s", "--login-server=" + server}
	boolArg := func(name string, value bool) { args = append(args, fmt.Sprintf("--%s=%t", name, value)) }
	dns := true
	if p.CorpDNS != nil {
		dns = *p.CorpDNS
	}
	boolArg("accept-dns", dns)
	boolArg("accept-routes", p.RouteAll)
	boolArg("exit-node-allow-lan-access", p.ExitNodeAllowLANAccess)
	boolArg("unattended", initial || p.ForceDaemon)
	boolArg("shields-up", p.ShieldsUp)
	if p.RunSSH {
		boolArg("ssh", true)
	}
	if p.PostureChecking {
		boolArg("report-posture", true)
	}
	if p.AppConnector.Advertise {
		boolArg("advertise-connector", true)
	}
	if p.ExitNodeID != "" && (p.ExitNodeIP == "" || p.ExitNodeIP == "invalid IP") {
		return nil, errors.New("无法安全保留现有出口节点，未执行注册")
	}
	if p.ExitNodeIP != "" && p.ExitNodeIP != "invalid IP" {
		if _, err := netip.ParseAddr(p.ExitNodeIP); err != nil {
			return nil, errors.New("现有出口节点地址无效，未执行注册")
		}
		args = append(args, "--exit-node="+p.ExitNodeIP)
	}
	if p.Hostname != "" {
		args = append(args, "--hostname="+p.Hostname)
	}
	if len(p.AdvertiseTags) > 0 {
		args = append(args, "--advertise-tags="+strings.Join(p.AdvertiseTags, ","))
	}
	var routes []string
	exitRoute := false
	for _, route := range p.AdvertiseRoutes {
		prefix, err := netip.ParsePrefix(route)
		if err != nil {
			return nil, errors.New("现有路由偏好无效，未执行注册")
		}
		if prefix.Bits() == 0 {
			exitRoute = true
		} else {
			routes = append(routes, route)
		}
	}
	if len(routes) > 0 {
		args = append(args, "--advertise-routes="+strings.Join(routes, ","))
	}
	if exitRoute {
		boolArg("advertise-exit-node", true)
	}
	return args, nil
}

// CreateFile(CREATE_NEW) 在创建的同一原子操作中指定受保护 DACL，避免先写秘密再改 ACL 的窗口。
func createRegistrationKeyFile(key string) (string, func() error, error) {
	fail := errors.New("无法安全创建接入码临时文件，未执行注册")
	user, err := windows.GetCurrentProcessToken().GetTokenUser()
	if err != nil {
		return "", nil, fail
	}
	sd, err := windows.SecurityDescriptorFromString("D:P(A;;FA;;;SY)(A;;FA;;;" + user.User.Sid.String() + ")")
	if err != nil {
		return "", nil, fail
	}
	var nonce [16]byte
	if _, err = rand.Read(nonce[:]); err != nil {
		return "", nil, fail
	}
	path := filepath.Join(os.TempDir(), "tailscalezh-auth-"+hex.EncodeToString(nonce[:])+".tmp")
	name, err := windows.UTF16PtrFromString(path)
	if err != nil {
		return "", nil, fail
	}
	sa := windows.SecurityAttributes{Length: uint32(unsafe.Sizeof(windows.SecurityAttributes{})), SecurityDescriptor: sd}
	handle, err := windows.CreateFile(name, windows.GENERIC_WRITE, windows.FILE_SHARE_READ, &sa, windows.CREATE_NEW, windows.FILE_ATTRIBUTE_TEMPORARY, 0)
	if err != nil {
		return "", nil, fail
	}
	file := os.NewFile(uintptr(handle), path)
	cleanup := func() error { return os.Remove(path) }
	_, writeErr := io.WriteString(file, key)
	closeErr := file.Close()
	if writeErr != nil || closeErr != nil {
		if cleanup() != nil {
			return "", nil, errors.New("接入码临时文件写入失败且清理失败，请检查临时目录中的 tailscalezh-auth 文件")
		}
		return "", nil, fail
	}
	return path, cleanup, nil
}
