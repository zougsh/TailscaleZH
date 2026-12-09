package main

import (
	"bytes"
	"crypto/sha256"
	_ "embed"
	"fmt"
	"os"
	"path/filepath"

	"github.com/go-toast/toast"
	"golang.org/x/sys/windows/registry"
)

//go:embed assets/logo256.png
var logo256PNG []byte

// logoPath 把来源图标保存在稳定目录，退出后通知中心仍能读取。
// 文件名包含内容摘要，升级换图时换 URI，避免复用旧图标缓存。
func logoPath() (string, error) {
	dir, err := os.UserConfigDir()
	if err != nil {
		return "", fmt.Errorf("locate toast assets: %w", err)
	}
	return writeToastLogo(filepath.Join(dir, appNameEN), logo256PNG)
}

func writeToastLogo(dir string, data []byte) (string, error) {
	sum := sha256.Sum256(data)
	path := filepath.Join(dir, fmt.Sprintf("logo-%x.png", sum))
	current, err := os.ReadFile(path)
	if err == nil && bytes.Equal(current, data) {
		return path, nil
	}
	if err != nil && !os.IsNotExist(err) {
		return "", fmt.Errorf("read toast icon: %w", err)
	}
	if err := os.MkdirAll(dir, 0755); err != nil {
		return "", fmt.Errorf("create toast assets: %w", err)
	}
	if err := os.WriteFile(path, data, 0644); err != nil {
		return "", fmt.Errorf("write toast icon: %w", err)
	}
	return path, nil
}

type toastIdentityWriter interface {
	SetExpandStringValue(name, value string) error
}

func registerToastIdentity(key toastIdentityWriter, displayName, iconPath string) error {
	if err := key.SetExpandStringValue("DisplayName", displayName); err != nil {
		return fmt.Errorf("register toast display name: %w", err)
	}
	if err := key.SetExpandStringValue("IconUri", iconPath); err != nil {
		return fmt.Errorf("register toast source icon: %w", err)
	}
	return nil
}

// setupToast 注册由 Shell 控制的来源名/小图标，而不是正文 appLogoOverride。
// 注册字段参照 WindowsAppSDK AppNotificationUtility.cpp 的 RegisterAssets。
func setupToast() error {
	logo, err := logoPath()
	if err != nil {
		return err
	}
	key, _, err := registry.CreateKey(registry.CURRENT_USER,
		`Software\Classes\AppUserModelId\`+appAUMID, registry.SET_VALUE)
	if err != nil {
		return fmt.Errorf("open toast identity: %w", err)
	}
	defer key.Close()
	return registerToastIdentity(key, panelTitle, logo)
}

func toastEnabled() bool {
	key, err := registry.OpenKey(registry.CURRENT_USER,
		`Software\Microsoft\Windows\CurrentVersion\PushNotifications`, registry.QUERY_VALUE)
	if err != nil {
		return true
	}
	defer key.Close()
	v, _, err := key.GetIntegerValue("ToastEnabled")
	if err != nil {
		return true
	}
	return v != 0
}

func showPanelToast(title, msg string) error {
	if err := setupToast(); err != nil {
		return err
	}
	if !toastEnabled() {
		if err := showTrayBalloon(title, msg); err != nil {
			return fmt.Errorf("show balloon: %w", err)
		}
		return nil
	}
	n := toast.Notification{
		AppID:   appAUMID,
		Title:   title,
		Message: msg,
	}
	if err := n.Push(); err != nil {
		// Toast 失败，降级到 Shell_NotifyIcon 气泡
		if balloonErr := showTrayBalloon(title, msg); balloonErr != nil {
			return fmt.Errorf("show toast: %w (balloon fallback: %w)", err, balloonErr)
		}
		return nil
	}
	return nil
}
