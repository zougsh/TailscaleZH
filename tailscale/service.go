package tailscale

import (
	"errors"
	"fmt"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
)

const ServiceName = "Tailscale"

type ServiceState struct {
	Installed bool   `json:"installed"`
	Running   bool   `json:"running"`
	State     string `json:"state"`
	PID       string `json:"pid,omitempty"`
}

func hideWindow(cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: 0x08000000}
}

var queryService = queryWindowsService
var serviceSleep = time.Sleep

func ServiceStatus() ServiceState { return queryService() }

// 使用数值状态，避免依赖 sc.exe 的本地化输出。
func queryWindowsService() ServiceState {
	unknown := ServiceState{Installed: true, State: "unknown"}
	manager, err := windows.OpenSCManager(nil, nil, windows.SC_MANAGER_CONNECT)
	if err != nil {
		return unknown
	}
	defer windows.CloseServiceHandle(manager)
	name, _ := windows.UTF16PtrFromString(ServiceName)
	service, err := windows.OpenService(manager, name, windows.SERVICE_QUERY_STATUS)
	if errors.Is(err, windows.ERROR_SERVICE_DOES_NOT_EXIST) {
		return ServiceState{State: "notinstalled"}
	}
	if err != nil {
		return unknown
	}
	defer windows.CloseServiceHandle(service)
	var status windows.SERVICE_STATUS_PROCESS
	var needed uint32
	if err := windows.QueryServiceStatusEx(service, windows.SC_STATUS_PROCESS_INFO, (*byte)(unsafe.Pointer(&status)), uint32(unsafe.Sizeof(status)), &needed); err != nil {
		return unknown
	}
	return serviceState(status.CurrentState, status.ProcessId)
}

func serviceState(state, pid uint32) ServiceState {
	st := ServiceState{Installed: true, State: "unknown"}
	switch state {
	case windows.SERVICE_RUNNING:
		st.Running, st.State = true, "running"
	case windows.SERVICE_STOPPED:
		st.State = "stopped"
	case windows.SERVICE_START_PENDING:
		st.State = "starting"
	case windows.SERVICE_STOP_PENDING:
		st.State = "stopping"
	}
	if pid != 0 {
		st.PID = strconv.FormatUint(uint64(pid), 10)
	}
	return st
}

func serviceAction(scArg string) (string, error) {
	if scArg != "start" && scArg != "stop" {
		return "", fmt.Errorf("未知服务操作")
	}
	system, err := windows.GetSystemDirectory()
	if err != nil {
		return "", err
	}
	// 路径作为 PowerShell 单引号字面量传递；系统目录不从 PATH 或当前目录解析。
	quote := func(s string) string { return "'" + replacePSQuote(s) + "'" }
	ps := "$ErrorActionPreference='Stop'; try { $p=Start-Process -FilePath " + quote(filepath.Join(system, "sc.exe")) + " -ArgumentList '" + scArg + "','" + ServiceName + "' -Verb RunAs -WindowStyle Hidden -Wait -PassThru; exit $p.ExitCode } catch { Write-Error $_; exit 1 }"
	return commandOutput(60*time.Second, filepath.Join(system, `WindowsPowerShell\v1.0\powershell.exe`), "-NoProfile", "-NonInteractive", "-Command", ps)
}

func replacePSQuote(s string) string { return strings.ReplaceAll(s, "'", "''") }

func waitForState(want string) error {
	for i := 0; i < 20; i++ {
		st := ServiceStatus()
		if st.State == want {
			return nil
		}
		if !st.Installed || st.State == "unknown" {
			return fmt.Errorf("无法确认 Tailscale 服务状态：%s", st.State)
		}
		serviceSleep(500 * time.Millisecond)
	}
	return fmt.Errorf("等待 Tailscale 服务进入 %s 超时", want)
}

func ServiceStart() (string, error) {
	st := ServiceStatus()
	if st.Running {
		return "", nil
	}
	if !st.Installed || st.State == "unknown" {
		return "", fmt.Errorf("无法启动 Tailscale 服务：%s", st.State)
	}
	if st.State == "starting" {
		return "", WaitForService()
	}
	if st.State == "stopping" {
		if err := waitForState("stopped"); err != nil {
			return "", err
		}
	}
	out, err := serviceAction("start")
	if err == nil {
		err = WaitForService()
	}
	return out, err
}

func WaitForService() error { return waitForState("running") }

func ServiceStop() (string, error) {
	if ServiceStatus().State == "stopped" {
		return "", nil
	}
	out, err := serviceAction("stop")
	if err == nil {
		err = waitForState("stopped")
	}
	return out, err
}

func ServiceRestart() (string, error) {
	if out, err := ServiceStop(); err != nil {
		return out, err
	}
	return ServiceStart()
}

// Connect 是面板与托盘共用入口；服务失败时绝不继续执行 up。
func Connect(key string) (string, error) {
	st := ServiceStatus()
	if !st.Installed {
		return "", fmt.Errorf("未检测到 Tailscale 后台服务，请先安装 Tailscale")
	}
	if st.State == "unknown" {
		return "", fmt.Errorf("无法读取 Tailscale 后台服务状态")
	}
	if !st.Running {
		if st.State == "starting" {
			if err := WaitForService(); err != nil {
				return "", err
			}
		} else if out, err := ServiceStart(); err != nil {
			return out, err
		}
	}
	if key == "" {
		status, err := GetStatus()
		if err != nil {
			return "", errors.New("无法读取本机连接状态")
		}
		if status.Backend == "NeedsLogin" {
			return "", &LoginRequiredError{Status: status}
		}
		if status.Backend == "NeedsMachineAuth" {
			return "", errors.New("设备等待管理员审批，请勿重新注册")
		}
	}
	out, err := Up(key)
	if err != nil && key == "" {
		if status, statusErr := GetStatus(); statusErr == nil && status.Backend == "NeedsLogin" {
			return "", &LoginRequiredError{Status: status}
		}
		return "", errors.New("连接未完成，请检查本机状态或前往注册页面登录")
	}
	return out, err
}
