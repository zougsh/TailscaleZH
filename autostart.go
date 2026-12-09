package main

import (
	"bytes"
	"encoding/binary"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"unicode/utf16"
	"unicode/utf8"

	"golang.org/x/sys/windows/registry"
)

const autostartRunPath = `Software\Microsoft\Windows\CurrentVersion\Run`

type AutostartState struct {
	Enabled bool `json:"enabled"`
}

type autostartKey interface {
	GetValue(string, []byte) (int, uint32, error)
	SetStringValue(string, string) error
	DeleteValue(string) error
	Close() error
}

var autostartExecutable = os.Executable
var openAutostartKey = func(write bool) (autostartKey, error) {
	access := uint32(registry.QUERY_VALUE)
	if write {
		access |= registry.SET_VALUE
	}
	return registry.OpenKey(registry.CURRENT_USER, autostartRunPath, access)
}
var createAutostartKey = func() (autostartKey, error) {
	key, _, err := registry.CreateKey(registry.CURRENT_USER, autostartRunPath, registry.QUERY_VALUE|registry.SET_VALUE)
	return key, err
}
var autostartMu sync.Mutex

func autostartCommand() (string, error) {
	path, err := autostartExecutable()
	if err != nil {
		return "", fmt.Errorf("读取当前程序路径：%w", err)
	}
	if !utf8.ValidString(path) || !filepath.IsAbs(path) || len(path) < 3 || path[1] != ':' || (path[2] != '\\' && path[2] != '/') ||
		!((path[0] >= 'A' && path[0] <= 'Z') || (path[0] >= 'a' && path[0] <= 'z')) ||
		strings.ContainsAny(path, "\"\r\n\x00") || strings.Contains(path[2:], ":") || !strings.EqualFold(filepath.Ext(path), ".exe") {
		return "", errors.New("自启动仅接受当前程序的本机绝对 exe 路径，不能含引号或换行")
	}
	command := `"` + path + `"`
	if len(utf16.Encode([]rune(command))) > 260 {
		return "", errors.New("自启动命令超过 260 个 UTF-16 单元")
	}
	return command, nil
}

// Compare raw REG_SZ bytes: an embedded NUL or trailing data must not claim ownership.
func readAutostart(key autostartKey, command string) (AutostartState, error) {
	_, _, err := key.GetValue("tszh-tray", nil)
	if err == nil {
		return AutostartState{}, errors.New("自启动冲突：存在旧 tszh-tray 项，请先手动检查")
	}
	if !errors.Is(err, registry.ErrNotExist) {
		return AutostartState{}, fmt.Errorf("读取旧自启动项：%w", err)
	}
	n, kind, err := key.GetValue("TailscaleZH", nil)
	if errors.Is(err, registry.ErrNotExist) {
		return AutostartState{}, nil
	}
	if err != nil {
		return AutostartState{}, fmt.Errorf("读取自启动项：%w", err)
	}
	units := append(utf16.Encode([]rune(command)), 0)
	expected := make([]byte, len(units)*2)
	for i, u := range units {
		binary.LittleEndian.PutUint16(expected[i*2:], u)
	}
	if kind != registry.SZ || n != len(expected) {
		return AutostartState{}, errors.New("自启动冲突：同名项不是当前程序的精确 REG_SZ 命令")
	}
	data := make([]byte, n)
	n, kind, err = key.GetValue("TailscaleZH", data)
	if err != nil {
		return AutostartState{}, fmt.Errorf("复读自启动项：%w", err)
	}
	if kind != registry.SZ || n != len(expected) || !bytes.Equal(data, expected) {
		return AutostartState{}, errors.New("自启动冲突：同名项属于其他路径或命令")
	}
	return AutostartState{Enabled: true}, nil
}
func readCurrentAutostart(command string) (AutostartState, error) {
	key, err := openAutostartKey(false)
	if errors.Is(err, registry.ErrNotExist) {
		return AutostartState{}, nil
	}
	if err != nil {
		return AutostartState{}, fmt.Errorf("打开自启动项：%w", err)
	}
	defer key.Close()
	return readAutostart(key, command)
}
func GetAutostart() (AutostartState, error) {
	autostartMu.Lock()
	defer autostartMu.Unlock()
	command, err := autostartCommand()
	if err != nil {
		return AutostartState{}, err
	}
	return readCurrentAutostart(command)
}
func SetAutostart(enabled bool) (AutostartState, error) {
	autostartMu.Lock()
	defer autostartMu.Unlock()
	command, err := autostartCommand()
	if err != nil {
		return AutostartState{}, err
	}
	// Never adopt a foreign value, even if it changes again before the write handle opens.
	if _, err = readCurrentAutostart(command); err != nil {
		return AutostartState{}, err
	}
	key, err := openAutostartKey(true)
	if errors.Is(err, registry.ErrNotExist) {
		if !enabled {
			return AutostartState{}, nil
		}
		key, err = createAutostartKey()
	}
	if err != nil {
		return AutostartState{}, fmt.Errorf("打开自启动写入项：%w", err)
	}
	defer key.Close()
	current, err := readAutostart(key, command)
	if err != nil {
		return AutostartState{}, err
	}
	if current.Enabled == enabled {
		return current, nil
	}
	if enabled {
		err = key.SetStringValue("TailscaleZH", command)
	} else {
		err = key.DeleteValue("TailscaleZH")
	}
	if err != nil {
		return AutostartState{}, fmt.Errorf("更新自启动项：%w", err)
	}
	return readAutostart(key, command)
}
