package main

import (
	"bytes"
	"encoding/binary"
	"errors"
	"strings"
	"testing"
	"unicode/utf16"

	"golang.org/x/sys/windows/registry"
)

type runValue struct {
	data []byte
	kind uint32
}
type mockRunKey struct {
	values                       map[string]runValue
	readErr, writeErr, deleteErr error
	reads, writes, deletes       int
	beforeRead                   func(int)
}

func runString(s string, kind uint32) runValue {
	units := append(utf16.Encode([]rune(s)), 0)
	data := make([]byte, len(units)*2)
	for i, u := range units {
		binary.LittleEndian.PutUint16(data[i*2:], u)
	}
	return runValue{data, kind}
}
func (m *mockRunKey) GetValue(name string, buf []byte) (int, uint32, error) {
	m.reads++
	if m.beforeRead != nil {
		m.beforeRead(m.reads)
	}
	if m.readErr != nil {
		return 0, 0, m.readErr
	}
	v, ok := m.values[name]
	if !ok {
		return 0, 0, registry.ErrNotExist
	}
	if buf == nil {
		return len(v.data), v.kind, nil
	}
	if len(buf) < len(v.data) {
		return len(v.data), v.kind, registry.ErrShortBuffer
	}
	copy(buf, v.data)
	return len(v.data), v.kind, nil
}
func (m *mockRunKey) SetStringValue(name, value string) error {
	m.writes++
	if m.writeErr != nil {
		return m.writeErr
	}
	m.values[name] = runString(value, registry.SZ)
	return nil
}
func (m *mockRunKey) DeleteValue(name string) error {
	m.deletes++
	if m.deleteErr != nil {
		return m.deleteErr
	}
	delete(m.values, name)
	return nil
}
func (m *mockRunKey) Close() error { return nil }
func mockAutostart(t *testing.T) *mockRunKey {
	t.Helper()
	oldOpen, oldExe, oldCreate := openAutostartKey, autostartExecutable, createAutostartKey
	t.Cleanup(func() { openAutostartKey, autostartExecutable, createAutostartKey = oldOpen, oldExe, oldCreate })
	createAutostartKey = func() (autostartKey, error) { t.Fatal("unexpected registry key creation"); return nil, nil }
	m := &mockRunKey{values: map[string]runValue{}}
	openAutostartKey = func(bool) (autostartKey, error) { return m, nil }
	autostartExecutable = func() (string, error) { return `C:\中文 app\TailscaleZH.exe`, nil }
	return m
}
func TestAutostartLifecycle(t *testing.T) {
	m := mockAutostart(t)
	for _, enabled := range []bool{false, true, true, false, false} {
		st, err := SetAutostart(enabled)
		if err != nil || st.Enabled != enabled {
			t.Fatalf("set(%v): %+v %v", enabled, st, err)
		}
		st, err = GetAutostart()
		if err != nil || st.Enabled != enabled {
			t.Fatalf("get: %+v %v", st, err)
		}
	}
	if m.writes != 1 || m.deletes != 1 {
		t.Fatalf("not idempotent: writes=%d deletes=%d", m.writes, m.deletes)
	}
	_, err := SetAutostart(true)
	if err != nil {
		t.Fatal(err)
	}
	expected := runString(`"C:\中文 app\TailscaleZH.exe"`, registry.SZ)
	got := m.values["TailscaleZH"]
	if got.kind != registry.SZ || !bytes.Equal(got.data, expected.data) {
		t.Fatalf("not exact quoted REG_SZ: %+v", got)
	}
}
func TestAutostartConflictsNeverMutate(t *testing.T) {
	for _, tc := range []struct {
		name, value string
		kind        uint32
	}{
		{"other copy", `"C:\other\TailscaleZH.exe"`, registry.SZ},
		{"case differs", `"c:\中文 app\TailscaleZH.exe"`, registry.SZ},
		{"unquoted", `C:\中文 app\TailscaleZH.exe`, registry.SZ},
		{"arguments", `"C:\中文 app\TailscaleZH.exe" --hidden`, registry.SZ},
		{"expand", `"C:\中文 app\TailscaleZH.exe"`, registry.EXPAND_SZ},
		{"dword", "", registry.DWORD},
		{"embedded nul", "\"C:\\中文 app\\TailscaleZH.exe\"\x00other", registry.SZ},
		{"too long", strings.Repeat("x", 300), registry.SZ},
	} {
		t.Run(tc.name, func(t *testing.T) {
			m := mockAutostart(t)
			m.values["TailscaleZH"] = runString(tc.value, tc.kind)
			if _, err := GetAutostart(); err == nil {
				t.Fatal("conflict read as state")
			}
			for _, on := range []bool{true, false} {
				if _, err := SetAutostart(on); err == nil {
					t.Fatal("conflict accepted")
				}
			}
			if m.writes != 0 || m.deletes != 0 {
				t.Fatal("conflict mutated")
			}
		})
	}
	for _, kind := range []uint32{registry.SZ, registry.DWORD, registry.EXPAND_SZ, registry.BINARY} {
		t.Run("legacy", func(t *testing.T) {
			m := mockAutostart(t)
			m.values["tszh-tray"] = runString("", kind)
			for _, on := range []bool{false, true} {
				if _, err := SetAutostart(on); err == nil {
					t.Fatal("legacy presence ignored")
				}
			}
			if _, err := GetAutostart(); err == nil {
				t.Fatal("legacy read as off")
			}
			if m.writes+m.deletes != 0 {
				t.Fatal("legacy touched")
			}
		})
	}
}
func TestAutostartFailures(t *testing.T) {
	denied := errors.New("mock denied")
	t.Run("missing key", func(t *testing.T) {
		m := mockAutostart(t)
		creates := 0
		openAutostartKey = func(bool) (autostartKey, error) { return nil, registry.ErrNotExist }
		createAutostartKey = func() (autostartKey, error) { creates++; return m, nil }
		if st, err := GetAutostart(); err != nil || st.Enabled {
			t.Fatalf("missing: %+v %v", st, err)
		}
		if _, err := SetAutostart(false); err != nil {
			t.Fatal(err)
		}
		if creates != 0 {
			t.Fatal("off created key")
		}
		if _, err := SetAutostart(true); err != nil || creates != 1 {
			t.Fatalf("enable missing: %v creates=%d", err, creates)
		}
	})
	t.Run("open", func(t *testing.T) {
		mockAutostart(t)
		openAutostartKey = func(bool) (autostartKey, error) { return nil, denied }
		if _, err := GetAutostart(); !errors.Is(err, denied) {
			t.Fatalf("%v", err)
		}
		if _, err := SetAutostart(false); !errors.Is(err, denied) {
			t.Fatalf("%v", err)
		}
	})
	t.Run("read", func(t *testing.T) {
		m := mockAutostart(t)
		m.readErr = denied
		if _, err := GetAutostart(); !errors.Is(err, denied) {
			t.Fatalf("%v", err)
		}
		if _, err := SetAutostart(true); !errors.Is(err, denied) {
			t.Fatalf("%v", err)
		}
		if m.writes+m.deletes != 0 {
			t.Fatal("read failure mutated")
		}
	})
	t.Run("write", func(t *testing.T) {
		m := mockAutostart(t)
		m.writeErr = denied
		if _, err := SetAutostart(true); !errors.Is(err, denied) {
			t.Fatalf("%v", err)
		}
	})
	t.Run("delete", func(t *testing.T) {
		m := mockAutostart(t)
		m.values["TailscaleZH"] = runString(`"C:\中文 app\TailscaleZH.exe"`, registry.SZ)
		m.deleteErr = denied
		if _, err := SetAutostart(false); !errors.Is(err, denied) {
			t.Fatalf("%v", err)
		}
	})
	t.Run("executable", func(t *testing.T) {
		m := mockAutostart(t)
		autostartExecutable = func() (string, error) { return "", denied }
		if _, err := GetAutostart(); !errors.Is(err, denied) {
			t.Fatalf("%v", err)
		}
		if m.reads != 0 {
			t.Fatal("invalid executable accessed registry")
		}
	})
}
func TestAutostartRereadsBeforeMutation(t *testing.T) {
	for _, on := range []bool{true, false} {
		t.Run(map[bool]string{true: "enable", false: "disable"}[on], func(t *testing.T) {
			m := mockAutostart(t)
			if !on {
				m.values["TailscaleZH"] = runString(`"C:\中文 app\TailscaleZH.exe"`, registry.SZ)
			}
			opens := 0
			openAutostartKey = func(bool) (autostartKey, error) {
				opens++
				if opens == 2 {
					m.values["TailscaleZH"] = runString(`"C:\other\TailscaleZH.exe"`, registry.SZ)
				}
				return m, nil
			}
			if _, err := SetAutostart(on); err == nil {
				t.Fatal("changed ownership accepted")
			}
			if m.writes+m.deletes != 0 {
				t.Fatal("changed ownership mutated")
			}
		})
	}
	t.Run("legacy appeared", func(t *testing.T) {
		m := mockAutostart(t)
		opens := 0
		openAutostartKey = func(bool) (autostartKey, error) {
			opens++
			if opens == 2 {
				m.values["tszh-tray"] = runString("", registry.BINARY)
			}
			return m, nil
		}
		if _, err := SetAutostart(true); err == nil || m.writes != 0 {
			t.Fatalf("legacy race: %v writes=%d", err, m.writes)
		}
	})
}
func TestAutostartCommandValidation(t *testing.T) {
	for _, path := range []string{"", `relative.exe`, `C:relative.exe`, `\rooted.exe`, `\\host\share\app.exe`, `\\?\C:\app.exe`, `C:\app.txt`, `C:\bad"name.exe`, "C:\\bad\rname.exe", "C:\\bad\nname.exe", "C:\\bad\x00name.exe", `C:\app.exe:stream.exe`} {
		t.Run(path, func(t *testing.T) {
			m := mockAutostart(t)
			autostartExecutable = func() (string, error) { return path, nil }
			if _, err := SetAutostart(true); err == nil {
				t.Fatalf("accepted %q", path)
			}
			if m.reads+m.writes+m.deletes != 0 {
				t.Fatal("invalid path accessed registry")
			}
		})
	}
	// Quotation marks count; astral characters count as two UTF-16 code units.
	for _, tc := range []struct {
		path  string
		valid bool
	}{
		{`C:\` + strings.Repeat("a", 251) + `.exe`, true},
		{`C:\` + strings.Repeat("a", 252) + `.exe`, false},
		{`C:\` + strings.Repeat("😀", 125) + `a.exe`, true},
		{`C:\` + strings.Repeat("😀", 126) + `.exe`, false},
	} {
		m := mockAutostart(t)
		autostartExecutable = func() (string, error) { return tc.path, nil }
		_, err := SetAutostart(true)
		if (err == nil) != tc.valid {
			t.Fatalf("length accepted=%v want=%v: %v", err == nil, tc.valid, err)
		}
		_ = m
	}
}
