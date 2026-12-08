package main

import (
	"log"
	"sync/atomic"
	"unsafe"

	"golang.org/x/sys/windows"
)

var (
	user32                  = windows.NewLazySystemDLL("user32.dll")
	procMessageBoxW         = user32.NewProc("MessageBoxW")
	procShowWindow          = user32.NewProc("ShowWindow")
	procSetForegroundWindow = user32.NewProc("SetForegroundWindow")
	procIsIconic            = user32.NewProc("IsIconic")
	procSetWindowLongPtrW   = user32.NewProc("SetWindowLongPtrW")
	procGetWindowLongPtrW   = user32.NewProc("GetWindowLongPtrW")
	procCallWindowProcW     = user32.NewProc("CallWindowProcW")
)

const (
	_mbOK        = 0x00000000
	_mbIconInfo  = 0x00000040
	_mbTopmost   = 0x00040000
	_swHide      = 0
	_swRestore   = 9
	_swShow      = 5
	_gwlpWndProc = -4
	_wmClose     = 0x0010
	panelTitle   = appName + " / " + appNameEN
	eventName    = `Local\tszh-tray-second-launch`
)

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
