// TailscaleZH：Tailscale 中文托盘管理工具。
// 托盘用 systray；面板用 WebView2 渲染真正的 HTML 图形界面（标签页/表格/按钮/下拉）。
// 数据来自官方 tailscale CLI；面板走本地 HTTP 服务取数据。不改 Tailscale 二进制。
// 单实例：二次启动时呼出已运行实例的面板并置前，不重复开进程。
package main

import (
	_ "embed"
	"errors"
	"fmt"
	"log"
	"os"
	"path/filepath"
	"runtime"
	"runtime/debug"
	"sync/atomic"
	"time"

	"TailscaleZH/tailscale"

	"github.com/energye/systray"
	webview "github.com/jchv/go-webview2"
	"golang.org/x/sys/windows"
)

//go:embed icon.ico
var iconBytes []byte

const mutexName = `Local\tszh-tray-single-instance`

// 面板是否开着（1=开）。用于二次启动/托盘点击时「呼出已开面板」而不是重复开。
var panelOpen int32

func main() {
	defer func() {
		if r := recover(); r != nil {
			os.WriteFile("crash.log", []byte(fmt.Sprintf(
				"time: %s\npanic: %v\n\nstack:\n%s",
				time.Now().Format(time.RFC3339), r, debug.Stack())), 0644)
		}
	}()

	// 先创建事件，避免第二次启动早于托盘初始化而丢失呼出请求。
	launchEvent, err := createLaunchEvent(eventName)
	if err != nil {
		messageBox(panelTitle, "无法初始化启动信号："+err.Error())
		return
	}
	defer windows.CloseHandle(launchEvent)
	mutex, err := windows.CreateMutex(nil, false, mustUTF16(mutexName))
	if err == windows.ERROR_ALREADY_EXISTS {
		if mutex != 0 {
			defer windows.CloseHandle(mutex)
		}
		signalExisting()
		return
	}
	if err != nil {
		messageBox(panelTitle, "无法初始化单实例："+err.Error())
		return
	}
	defer windows.CloseHandle(mutex)
	go watchSecondLaunch(launchEvent)
	systray.Run(onReady, nil)
}

func onReady() {
	if dir, err := os.UserConfigDir(); err == nil {
		dir = filepath.Join(dir, appNameEN)
		if os.MkdirAll(dir, 0755) == nil {
			if f, err := os.OpenFile(filepath.Join(dir, "app.log"), os.O_CREATE|os.O_APPEND|os.O_WRONLY, 0644); err == nil {
				log.SetOutput(f)
			}
		}
	}
	if err := setupToast(); err != nil {
		log.Printf("通知注册失败: %v", err)
	}
	systray.SetIcon(iconBytes)
	systray.SetTooltip(panelTitle)

	// 测试/便捷：设 TSZH_AUTOOPEN=1 时启动即打开面板
	if os.Getenv("TSZH_AUTOOPEN") == "1" {
		go openPanel()
	}

	// 托盘图标点击：左键 / 双击 呼出面板（energye/systray 原生支持，getlantern 不支持）
	systray.SetOnClick(func(menu systray.IMenu) { summonPanel() })
	systray.SetOnDClick(func(menu systray.IMenu) { summonPanel() })
	systray.SetOnRClick(func(menu systray.IMenu) { menu.ShowMenu() })

	// 菜单项（energye 用 item.Click 回调，非 channel）
	mToggle := systray.AddMenuItem("🔌 连接 / 断开", "切换连接")
	mAbout := systray.AddMenuItem("❓ 关于", "关于")
	mQuit := systray.AddMenuItem("🚪 退出", "退出")

	mToggle.Click(func() {
		go func() {
			var err error
			if st, statusErr := tailscale.GetStatus(); statusErr == nil && st.Backend == "NeedsLogin" {
				summonPanel()
				return
			} else if statusErr == nil && st.Backend == "Running" {
				_, err = tailscale.Down()
			} else {
				_, err = tailscale.Connect("")
			}
			var login *tailscale.LoginRequiredError
			if errors.As(err, &login) {
				summonPanel()
				updateTooltip()
				return
			}
			if err != nil {
				messageBox(panelTitle, "操作失败："+err.Error())
			}
			updateTooltip()
		}()
	})
	mAbout.Click(func() {
		messageBox("关于 "+appNameEN,
			appName+" / "+appNameEN+" v"+appVersion+"\n\n"+
				"第三方中文管理工具，使用官方 CLI 与后台服务。\n"+
				"连接时启用无人值守，无需官方托盘界面。\n\n"+
				appCopyright)
	})
	mQuit.Click(func() {
		systray.Quit()
	})

	updateTooltip()
}

// summonPanel 呼出面板：已开则置前，否则新开。
func summonPanel() {
	if !showPanelWin() {
		go openPanel()
	}
}

func updateTooltip() {
	if st, err := tailscale.GetStatus(); err == nil {
		switch st.Backend {
		case "Running":
			systray.SetTooltip(fmt.Sprintf("已连接：%s · %s", st.Self.HostName, st.Self.IP))
			return
		case "NeedsLogin":
			systray.SetTooltip("未登录（需连接）")
			return
		}
		systray.SetTooltip("状态：" + st.Backend)
	} else {
		systray.SetTooltip(appNameEN + "（读取失败）")
	}
}

// openPanel 在独立 OS 线程开一个 WebView2 窗口（自带消息循环，不与 systray 抢主线程）。
// 数据走本地 HTTP 服务；窗口关闭时停止服务并清掉「面板已开」标记。
func openPanel() {
	if !atomic.CompareAndSwapInt32(&panelOpen, 0, 1) {
		// 已有面板 -> 呼出置前即可
		showPanelWin()
		return
	}
	runtime.LockOSThread()
	defer func() {
		panelHWND.Store(0)
		atomic.StoreInt32(&panelOpen, 0)
		runtime.UnlockOSThread()
	}()

	loginServer, err := tailscale.CurrentLoginServer()
	if err != nil {
		loginServer = tailscale.LoginServer
		log.Printf("控制服务器读取失败: %v", err)
	}
	base, closeServer := startPanelServer(renderPanel(loginServer))
	if base == "" {
		return
	}
	defer closeServer()
	w := webview.NewWithOptions(webview.WebViewOptions{
		WindowOptions: webview.WindowOptions{
			Title:  panelTitle,
			Width:  880,
			Height: 640,
			Center: true,
			IconId: 1, // 资源里的 icon.ico（与托盘同一图标），统一标题栏/任务栏/托盘
		},
	})
	if w == nil {
		messageBox(panelTitle, "无法打开面板，请安装 Microsoft Edge WebView2 Runtime。")
		return
	}
	defer w.Destroy()
	_ = w.Bind("openExternal", openExternal)
	_ = w.Bind("hidePanel", func() string {
		hidePanelToTray(w)
		return ""
	})
	// HintFixed 保留标题栏和最小化按钮，禁止最大化与拖动缩放。
	w.SetSize(880, 640, webview.HintFixed)
	w.Navigate(base)
	// 关闭(X)=隐藏到托盘并弹系统原生气泡（禁缩放已由上面的 SetSize 处理）
	setupPanelWindow(uintptr(w.Window()))
	w.Run()
}

// 隐藏不销毁，保留面板实例和本地服务。
func hidePanelToTray(w webview.WebView) {
	w.Dispatch(func() {
		if hwnd := panelHWND.Load(); hwnd != 0 {
			procShowWindow.Call(hwnd, _swHide)
		}
	})
}
