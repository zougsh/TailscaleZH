package tailscale

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"time"
)

// Bin 是 tailscale 可执行文件路径。
// 查找顺序：① 本程序同目录（便携版自带，脱离官方客户端）② 官方默认安装路径 ③ PATH。
var Bin = resolveBin()

const DefaultLoginServer = "https://controlplane.tailscale.com"

// LoginServer 在启动时加载，调用方应只读。优先级：环境变量、EXE 同目录、APPDATA、官方默认值。
var LoginServer, loginServerExplicit, loginServerError = loadLoginServer(os.Getenv, os.Executable, os.ReadFile)

func loadLoginServer(getenv func(string) string, executable func() (string, error), readFile func(string) ([]byte, error)) (string, bool, error) {
	if value := strings.TrimSpace(getenv("TAILSCALEZH_LOGIN_SERVER")); value != "" {
		server, err := parseLoginServer(value)
		return server, true, err
	}
	var paths []string
	if exe, err := executable(); err == nil && exe != "" {
		paths = append(paths, filepath.Join(filepath.Dir(exe), "config.json"))
	}
	if appdata := getenv("APPDATA"); appdata != "" {
		paths = append(paths, filepath.Join(appdata, "TailscaleZH", "config.json"))
	}
	for _, path := range paths {
		data, err := readFile(path)
		if os.IsNotExist(err) {
			continue
		}
		if err != nil {
			return DefaultLoginServer, false, fmt.Errorf("读取控制服务器配置失败: %w", err)
		}
		var config struct {
			LoginServer string `json:"loginServer"`
		}
		if err := json.Unmarshal(data, &config); err != nil {
			return DefaultLoginServer, false, fmt.Errorf("解析控制服务器配置失败: %w", err)
		}
		if value := strings.TrimSpace(config.LoginServer); value != "" {
			server, err := parseLoginServer(value)
			return server, true, err
		}
		// 首个存在的配置文件生效；缺少字段不表示要求迁移到官方网络。
		return DefaultLoginServer, false, nil
	}
	return DefaultLoginServer, false, nil
}

func parseLoginServer(value string) (string, error) {
	u, err := url.Parse(value)
	if err != nil || u.Scheme != "https" || u.Hostname() == "" || u.User != nil || u.Opaque != "" || u.RawQuery != "" || u.ForceQuery || u.Fragment != "" || strings.HasSuffix(u.Host, ":") {
		return DefaultLoginServer, fmt.Errorf("控制服务器必须是无用户信息、查询参数或片段的有效 HTTPS 地址")
	}
	if port := u.Port(); port != "" {
		n, err := strconv.Atoi(port)
		if err != nil || n < 1 || n > 65535 {
			return DefaultLoginServer, fmt.Errorf("控制服务器端口无效")
		}
	}
	return strings.TrimRight(value, "/"), nil
}

// CurrentLoginServer 返回实际使用的服务器；未显式配置时读取后台已有偏好，不改变网络。
func CurrentLoginServer() (string, error) {
	if loginServerError != nil {
		return "", loginServerError
	}
	if loginServerExplicit {
		return LoginServer, nil
	}
	out, err := run("debug", "prefs")
	if err != nil {
		return "", fmt.Errorf("读取控制服务器失败: %w", err)
	}
	var prefs struct{ ControlURL string }
	if err := json.Unmarshal([]byte(out), &prefs); err != nil {
		return "", fmt.Errorf("解析控制服务器失败: %w", err)
	}
	if prefs.ControlURL == "" {
		return LoginServer, nil
	}
	return parseLoginServer(prefs.ControlURL)
}

func resolveBin() string {
	exe, _ := os.Executable()
	return resolveBinAt(exe, os.Stat)
}

func resolveBinAt(exe string, stat func(string) (os.FileInfo, error)) string {
	candidates := []string{}
	if exe != "" {
		candidates = append(candidates, filepath.Join(filepath.Dir(exe), "tailscale.exe"))
	}
	candidates = append(candidates, `C:\Program Files\Tailscale\tailscale.exe`, `C:\Program Files (x86)\Tailscale\tailscale.exe`)
	for _, p := range candidates {
		if info, err := stat(p); err == nil && info.Mode().IsRegular() {
			return p
		}
	}
	return "tailscale"
}

func run(args ...string) (string, error) { return runTimeout(20*time.Second, args...) }

var commandOutput = executeCommand

func runTimeout(d time.Duration, args ...string) (string, error) {
	return commandOutput(d, Bin, args...)
}

func executeCommand(d time.Duration, bin string, args ...string) (string, error) {
	ctx, cancel := context.WithTimeout(context.Background(), d)
	defer cancel()
	cmd := exec.CommandContext(ctx, bin, args...)
	hideWindow(cmd)
	out, err := cmd.CombinedOutput()
	if ctx.Err() == context.DeadlineExceeded {
		return string(out), fmt.Errorf("命令超时（%v）", d)
	}
	return strings.TrimSpace(string(out)), err
}

// Peer 一个节点（含本机 Self）。
type Peer struct {
	HostName       string `json:"host"`
	OS             string `json:"os"`
	IP             string `json:"ip"`
	Online         bool   `json:"online"`
	Conn           string `json:"conn"`    // 直连 / 经中继(xxx) / 未知
	ExitNode       bool   `json:"exit"`    // 正在用作出口
	ExitNodeOption bool   `json:"exitOpt"` // 可作为出口
}

// Status 全网状态（给前端 JSON）。
type Status struct {
	Backend string `json:"backend"`
	Version string `json:"version"`
	Self    Peer   `json:"self"`
	Peers   []Peer `json:"peers"`
	Relay   string `json:"relay"` // 本机当前接入的中继（DERP 区域名），空=未接入
}

func toPeer(p PeerRaw) Peer {
	ip := ""
	for _, i := range p.TailscaleIPs {
		if !strings.Contains(i, ":") {
			ip = i
			break
		}
	}
	if ip == "" && len(p.TailscaleIPs) > 0 {
		ip = p.TailscaleIPs[0]
	}
	conn := ""
	switch {
	case p.CurAddr != "":
		// 当前有活跃的直连路径（CurAddr 是对端真实地址）
		conn = "直连"
	case p.Online && p.Relay != "":
		// Relay 只是归属 DERP，无法据此断言直连或实际中继。
		conn = "待检测"
	case !p.Online:
		conn = "" // 离线，由前端按 Online 显示
	}
	return Peer{
		HostName: p.HostName, OS: p.OS, IP: ip, Online: p.Online,
		Conn: conn, ExitNode: p.ExitNode, ExitNodeOption: p.ExitNodeOption,
	}
}

type PeerRaw struct {
	HostName       string   `json:"HostName"`
	OS             string   `json:"OS"`
	TailscaleIPs   []string `json:"TailscaleIPs"`
	Relay          string   `json:"Relay"`
	CurAddr        string   `json:"CurAddr"`
	Online         bool     `json:"Online"`
	ExitNode       bool     `json:"ExitNode"`
	ExitNodeOption bool     `json:"ExitNodeOption"`
}

type statusRaw struct {
	Version      string             `json:"Version"`
	BackendState string             `json:"BackendState"`
	Self         PeerRaw            `json:"Self"`
	Peers        map[string]PeerRaw `json:"Peer"`
}

// GetStatus 取全网状态。
func GetStatus() (*Status, error) {
	out, err := run("status", "--json")
	if err != nil {
		return nil, fmt.Errorf("status 失败: %w\n%s", err, out)
	}
	var raw statusRaw
	if err := json.Unmarshal([]byte(out), &raw); err != nil {
		return nil, fmt.Errorf("解析失败: %w", err)
	}
	st := &Status{Backend: raw.BackendState, Version: raw.Version, Self: toPeer(raw.Self), Relay: raw.Self.Relay}
	st.Self.Conn = "本机"
	keys := make([]string, 0, len(raw.Peers))
	for k := range raw.Peers {
		keys = append(keys, k)
	}
	sort.Slice(keys, func(i, j int) bool { return raw.Peers[keys[i]].HostName < raw.Peers[keys[j]].HostName })
	for _, k := range keys {
		st.Peers = append(st.Peers, toPeer(raw.Peers[k]))
	}
	return st, nil
}

func Netcheck() (string, error) { return runTimeout(30*time.Second, "netcheck") }
func Ping(target string) (string, error) {
	return runTimeout(15*time.Second, "ping", "-c", "2", "--timeout", "5s", target)
}
func ExitNodeList() (string, error) { return run("exit-node", "list") }

// Up 使用无人值守模式，让后台不依赖官方 GUI 用户会话。
// set 仅修改指定偏好；不使用 up --reset 重置 DNS、出口等配置。
func Up(key string) (string, error) {
	if loginServerError != nil {
		return "", loginServerError
	}
	out, err := run("debug", "prefs")
	if err != nil {
		return out, fmt.Errorf("读取连接配置失败: %w", err)
	}
	var prefs struct {
		ControlURL  string
		Config      json.RawMessage
		WantRunning bool
		ForceDaemon bool
	}
	if err := json.Unmarshal([]byte(out), &prefs); err != nil {
		return "", fmt.Errorf("解析连接配置失败: %w", err)
	}
	initial := prefs.ControlURL == "" || ((prefs.ControlURL == DefaultLoginServer || prefs.ControlURL == "https://login.tailscale.com") && bytes.Equal(bytes.TrimSpace(prefs.Config), []byte("null")))
	if loginServerExplicit && !initial && strings.TrimRight(prefs.ControlURL, "/") != LoginServer {
		return "", fmt.Errorf("当前已配置其他控制服务器，请明确切换网络后再连接")
	}
	args := []string{"up"}
	if initial {
		args = append(args, "--login-server="+LoginServer, "--unattended=true")
	} else {
		if !prefs.ForceDaemon {
			if out, err = run("set", "--unattended=true"); err != nil {
				return out, fmt.Errorf("启用独立后台模式失败: %w", err)
			}
		}
		// 无人值守保留原用户配置；WantRunning=true 时等待其自动恢复。
		// 已 Running 的配置不要重复裸 up，CLI 会触发服务器变更检查。
		if prefs.WantRunning && key == "" {
			return "", waitForBackend("Running")
		}
	}
	if key != "" {
		args = append(args, "--authkey="+key)
	}
	out, err = runTimeout(60*time.Second, args...)
	if err != nil {
		return out, err
	}
	return out, waitForBackend("Running")
}

var backendSleep = time.Sleep

func waitForBackend(want string) error {
	last := "未知"
	for i := 0; i < 60; i++ {
		st, err := GetStatus()
		if err != nil {
			return err
		}
		last = st.Backend
		if last == want {
			return nil
		}
		if last == "NeedsLogin" || last == "NeedsMachineAuth" {
			return fmt.Errorf("后台尚未连接：%s，请完成登录或设备审批", last)
		}
		backendSleep(500 * time.Millisecond)
	}
	return fmt.Errorf("等待后台进入 %s 超时（当前 %s）", want, last)
}

func Down() (string, error) {
	out, err := run("down")
	if err != nil {
		return out, err
	}
	return out, waitForBackend("Stopped")
}

// Pref 本机 Tailscale 网络偏好（给前端 toggle 用）。
type Pref struct {
	AcceptDNS      bool `json:"acceptDns"`      // 接受控制服务器下发的 DNS 配置
	AllowLANAccess bool `json:"allowLanAccess"` // 出口节点时允许直连本地网络
}

// PGet 通过本地后台读取偏好，DNS 对应官方内部字段 CorpDNS。
func PGet() (*Pref, error) {
	out, err := run("debug", "prefs")
	if err != nil {
		return nil, fmt.Errorf("读偏好失败: %w\n%s", err, out)
	}
	var m map[string]interface{}
	if err := json.Unmarshal([]byte(out), &m); err != nil {
		return nil, fmt.Errorf("解析偏好失败: %w", err)
	}
	p := &Pref{}
	if v, ok := m["CorpDNS"].(bool); ok {
		p.AcceptDNS = v
	} else {
		return nil, fmt.Errorf("偏好中缺少有效 CorpDNS 字段")
	}
	if v, ok := m["ExitNodeAllowLANAccess"].(bool); ok {
		p.AllowLANAccess = v
	}
	return p, nil
}

// PSet 改单个偏好。which: "dns" 或 "lan"；on 为 true/false。
// 走 `tailscale set`（需已 up 的后端；失败返回原始输出供前端提示）。
func PSet(which string, on bool) (string, error) {
	b := fmt.Sprintf("%t", on)
	switch which {
	case "dns":
		return run("set", "--accept-dns="+b)
	case "lan":
		return run("set", "--exit-node-allow-lan-access="+b)
	}
	return "", fmt.Errorf("未知偏好: %s", which)
}
func ExitNodeSet(target string) (string, error) {
	if target == "" {
		return run("set", "--exit-node=")
	}
	return run("set", "--exit-node="+target)
}
