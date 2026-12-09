package main

import (
	"fmt"
	"log"
	"sync/atomic"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
)

var (
	user32                  = windows.NewLazySystemDLL("user32.dll")
	kernel32                = windows.NewLazySystemDLL("kernel32.dll")
	procMessageBoxW         = user32.NewProc("MessageBoxW")
	procShowWindow          = user32.NewProc("ShowWindow")
	procSetForegroundWindow = user32.NewProc("SetForegroundWindow")
	procIsIconic            = user32.NewProc("IsIconic")
	procSetWindowLongPtrW   = user32.NewProc("SetWindowLongPtrW")
	procGetWindowLongPtrW   = user32.NewProc("GetWindowLongPtrW")
	procCallWindowProcW     = user32.NewProc("CallWindowProcW")
	procLoadIconW           = user32.NewProc("LoadIconW")
	procGetModuleHandleW    = kernel32.NewProc("GetModuleHandleW")
	shell32                 = windows.NewLazySystemDLL("shell32.dll")
	procShellNotifyIconW    = shell32.NewProc("Shell_NotifyIconW")
)

const (
	_mbOK           = 0x00000000
	_mbIconInfo     = 0x00000040
	_mbTopmost      = 0x00040000
	_swHide         = 0
	_swRestore      = 9
	_swShow         = 5
	_gwlpWndProc    = -4
	_gclpHicon      = -14
	_gclpHiconSm    = -34
	_wmClose        = 0x0010
	panelTitle      = "tailscale中文版"
	eventName       = `Local\tszh-tray-second-launch`
	_idiApplication = 32512
	_trayBalloonID  = 0x545a

	// Shell_NotifyIcon 常量
	_nimAdd     = 0x00000000
	_nimModify  = 0x00000001
	_nimDelete  = 0x00000002
	_nifMessage = 0x00000001
	_nifIcon    = 0x00000002
	_nifTip     = 0x00000004
	_nifInfo    = 0x00000010
	_niifInfo   = 0x00000001
)

// NOTIFYICONDATAW 结构体（简化版，只包含需要的字段）
type notifyIconData struct {
	cbSize           uint32
	hWnd             windows.HWND
	uID              uint32
	uFlags           uint32
	uCallbackMessage uint32
	hIcon            windows.Handle
	szTip            [128]uint16
	dwState          uint32
	dwStateMask      uint32
	szInfo           [256]uint16
	uTimeout         uint32
	szInfoTitle      [64]uint16
	dwInfoFlags      uint32
}

// showTrayBalloon 使用 Shell_NotifyIcon 显示气泡通知（不依赖 Windows 通知开关）。
// 这里添加一个临时通知图标来承载气泡，6 秒后删除，避免残留第二个托盘图标。
func showTrayBalloon(title, msg string) error {
	hwnd := panelHWND.Load()
	if hwnd == 0 {
		return ErrNoPanelWindow
	}

	hIcon := loadAppIcon()
	uFlags := uint32(_nifInfo)
	if hIcon != 0 {
		uFlags |= _nifIcon
	}
	nid := &notifyIconData{
		cbSize:      uint32(unsafe.Sizeof(notifyIconData{})),
		hWnd:        windows.HWND(hwnd),
		uID:         _trayBalloonID,
		uFlags:      uFlags,
		hIcon:       hIcon,
		dwInfoFlags: _niifInfo,
	}
	copyUTF16Fixed(nid.szTip[:], title)
	copyUTF16Fixed(nid.szInfoTitle[:], title)
	copyUTF16Fixed(nid.szInfo[:], msg)

	// 先清掉可能残留的同 ID 临时图标，再添加并显示气泡。
	procShellNotifyIconW.Call(_nimDelete, uintptr(unsafe.Pointer(nid)))
	ret, _, err := procShellNotifyIconW.Call(_nimAdd, uintptr(unsafe.Pointer(nid)))
	if ret == 0 {
		return err
	}
	time.AfterFunc(6*time.Second, func() {
		var del notifyIconData
		del.cbSize = uint32(unsafe.Sizeof(notifyIconData{}))
		del.hWnd = windows.HWND(hwnd)
		del.uID = _trayBalloonID
		procShellNotifyIconW.Call(_nimDelete, uintptr(unsafe.Pointer(&del)))
	})
	return nil
}

func loadAppIcon() windows.Handle {
	if hinst, _, _ := procGetModuleHandleW.Call(0); hinst != 0 {
		if h, _, _ := procLoadIconW.Call(hinst, 1); h != 0 {
			return windows.Handle(h)
		}
	}
	if h, _, _ := procLoadIconW.Call(0, _idiApplication); h != 0 {
		return windows.Handle(h)
	}
	return 0
}

func copyUTF16Fixed(dst []uint16, s string) {
	src := windows.StringToUTF16(s)
	if len(src) > len(dst) {
		src = src[:len(dst)]
		if len(dst) > 0 {
			src[len(dst)-1] = 0
		}
	}
	copy(dst, src)
}

// ErrNoPanelWindow 表示面板窗口未创建
var ErrNoPanelWindow = fmt.Errorf("panel window not created")

var panelHWND atomic.Uintptr
var oldPanelProc uintptr
var panelProcCallback = windows.NewCallback(panelSubclassProc)

func messageBox(title, text string) {
	procMessageBoxW.Call(0, uintptr(unsafe.Pointer(mustUTF16(text))),
		uintptr(unsafe.Pointer(mustUTF16(title))), _mbOK|_mbIconInfo|_mbTopmost)
}

func mustUTF16(s string) *uint16 {
	p, _ := windows.UTF16PtrFromString(s)
	return p
}

// 使用本进程保存的 HWND，不按标题查找其他应用的窗口。
func showPanelWin() bool {
	hwnd := panelHWND.Load()
	if hwnd == 0 {
		return false
	}
	if iconic, _, _ := procIsIconic.Call(hwnd); iconic != 0 {
		procShowWindow.Call(hwnd, _swRestore)
	}
	procShowWindow.Call(hwnd, _swShow)
	procSetForegroundWindow.Call(hwnd)
	return true
}

// 固定尺寸由 WebView2 的 HintFixed 处理；这里只拦截关闭。
func setupPanelWindow(hwnd uintptr) {
	if old, _, _ := procGetWindowLongPtrW.Call(hwnd, nidx(_gwlpWndProc)); old != 0 {
		oldPanelProc = old
		procSetWindowLongPtrW.Call(hwnd, nidx(_gwlpWndProc), panelProcCallback)
	}
	panelHWND.Store(hwnd)
}

func panelSubclassProc(hwnd, msg, wp, lp uintptr) uintptr {
	if msg == _wmClose {
		procShowWindow.Call(hwnd, _swHide)
		// 隐藏不是销毁：panelOpen 保持为 1，防止另建窗口和 HTTP 服务。
		go func() {
			if err := showPanelToast(panelTitle, "已收起到托盘，点击托盘图标可打开。"); err != nil {
				log.Printf("通知发送失败: %v", err)
			}
		}()
		return 0
	}
	r, _, _ := procCallWindowProcW.Call(oldPanelProc, hwnd, msg, wp, lp)
	return r
}

func nidx(n int) uintptr { return uintptr(n) }

// 自动复位事件：一次启动只消费一次，不会持续把已隐藏的窗口重新拉起。
func createLaunchEvent(name string) (windows.Handle, error) {
	h, err := windows.CreateEvent(nil, 0, 0, mustUTF16(name))
	if err == windows.ERROR_ALREADY_EXISTS && h != 0 {
		err = nil
	}
	return h, err
}

func watchSecondLaunch(h windows.Handle) {
	for {
		r, err := windows.WaitForSingleObject(h, windows.INFINITE)
		if err != nil || r != windows.WAIT_OBJECT_0 {
			return
		}
		summonPanel()
	}
}

func signalExisting() bool {
	h, err := windows.OpenEvent(windows.EVENT_MODIFY_STATE, false, mustUTF16(eventName))
	if err != nil {
		return false
	}
	defer windows.CloseHandle(h)
	return windows.SetEvent(h) == nil
}
